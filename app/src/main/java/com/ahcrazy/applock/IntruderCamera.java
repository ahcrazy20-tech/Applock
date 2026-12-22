package com.ahcrazy.applock;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.ImageFormat;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;
import android.util.Size;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Collections;

/**
 * Takes one front-camera photo after repeated wrong PINs. Off unless the owner turned it on; the
 * photo stays in app-private storage and Android shows its camera indicator as usual.
 */
final class IntruderCamera {

    private static final String TAG = "IntruderCamera";
    private static final int TARGET_WIDTH = 1280;
    private static final long TIMEOUT_MS = 6_000L;
    /** Frames to skip while exposure settles. */
    private static final int WARM_UP_FRAMES = 8;

    private final Context context;
    private final long attemptMs;
    private final HandlerThread thread = new HandlerThread("IntruderCamera");
    private Handler handler;
    private CameraDevice device;
    private ImageReader reader;
    private int frames;
    private boolean closed;

    private IntruderCamera(Context context, long attemptMs) {
        this.context = context.getApplicationContext();
        this.attemptMs = attemptMs;
    }

    static boolean isAvailable(Context context) {
        return context.getPackageManager().hasSystemFeature(PackageManager.FEATURE_CAMERA_FRONT);
    }

    static boolean hasPermission(Context context) {
        return ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED;
    }

    static void capture(Context context, long attemptMs) {
        if (hasPermission(context) && isAvailable(context)) {
            new IntruderCamera(context, attemptMs).start();
        }
    }

    @SuppressLint("MissingPermission") // Checked in capture().
    private void start() {
        thread.start();
        handler = new Handler(thread.getLooper());
        handler.postDelayed(this::close, TIMEOUT_MS);
        CameraManager manager = context.getSystemService(CameraManager.class);
        try {
            String id = frontCamera(manager);
            if (id == null) {
                close();
                return;
            }
            CameraCharacteristics info = manager.getCameraCharacteristics(id);
            Size size = chooseSize(info);
            Integer orientation = info.get(CameraCharacteristics.SENSOR_ORIENTATION);
            reader = ImageReader.newInstance(size.getWidth(), size.getHeight(), ImageFormat.JPEG, 2);
            reader.setOnImageAvailableListener(this::onImage, handler);
            manager.openCamera(id, new CameraDevice.StateCallback() {
                @Override
                public void onOpened(@NonNull CameraDevice camera) {
                    device = camera;
                    if (closed) {
                        camera.close();
                    } else {
                        startSession(orientation == null ? 0 : orientation);
                    }
                }

                @Override
                public void onDisconnected(@NonNull CameraDevice camera) {
                    device = camera;
                    close();
                }

                @Override
                public void onError(@NonNull CameraDevice camera, int error) {
                    device = camera;
                    close();
                }
            }, handler);
        } catch (CameraAccessException | RuntimeException e) {
            Log.w(TAG, "Camera unavailable", e);
            close();
        }
    }

    private static String frontCamera(CameraManager manager) throws CameraAccessException {
        for (String id : manager.getCameraIdList()) {
            Integer facing = manager.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING);
            if (facing != null && facing == CameraCharacteristics.LENS_FACING_FRONT) {
                return id;
            }
        }
        return null;
    }

    private static Size chooseSize(CameraCharacteristics info) {
        StreamConfigurationMap map = info.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
        Size[] sizes = map == null ? null : map.getOutputSizes(ImageFormat.JPEG);
        Size best = new Size(640, 480);
        if (sizes != null && sizes.length > 0) {
            best = sizes[0];
            for (Size size : sizes) {
                if (Math.abs(size.getWidth() - TARGET_WIDTH) < Math.abs(best.getWidth() - TARGET_WIDTH)) {
                    best = size;
                }
            }
        }
        return best;
    }

    @SuppressWarnings("deprecation") // The replacement needs API 28.
    private void startSession(int orientation) {
        try {
            device.createCaptureSession(Collections.singletonList(reader.getSurface()),
                    new CameraCaptureSession.StateCallback() {
                        @Override
                        public void onConfigured(@NonNull CameraCaptureSession session) {
                            try {
                                CaptureRequest.Builder request =
                                        device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
                                request.addTarget(reader.getSurface());
                                request.set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO);
                                request.set(CaptureRequest.JPEG_ORIENTATION, orientation);
                                session.setRepeatingRequest(request.build(), null, handler);
                            } catch (CameraAccessException | RuntimeException e) {
                                Log.w(TAG, "Capture failed", e);
                                close();
                            }
                        }

                        @Override
                        public void onConfigureFailed(@NonNull CameraCaptureSession session) {
                            close();
                        }
                    }, handler);
        } catch (CameraAccessException | RuntimeException e) {
            Log.w(TAG, "Session failed", e);
            close();
        }
    }

    private void onImage(ImageReader source) {
        try (Image image = source.acquireLatestImage()) {
            if (image == null || closed || ++frames < WARM_UP_FRAMES) {
                return;
            }
            ByteBuffer buffer = image.getPlanes()[0].getBuffer();
            byte[] jpeg = new byte[buffer.remaining()];
            buffer.get(jpeg);
            save(jpeg);
        } catch (IOException | RuntimeException e) {
            Log.w(TAG, "Could not save the photo", e);
        }
        if (frames >= WARM_UP_FRAMES) {
            close();
        }
    }

    private void save(byte[] jpeg) throws IOException {
        File directory = AttemptLog.photoDirectory(context);
        if (!directory.isDirectory() && !directory.mkdirs()) {
            throw new IOException("No photo directory");
        }
        String name = attemptMs + ".jpg";
        try (FileOutputStream out = new FileOutputStream(new File(directory, name))) {
            out.write(jpeg);
        }
        AttemptLog.attachPhoto(context, attemptMs, name);
    }

    private void close() {
        if (closed) {
            return;
        }
        closed = true;
        if (device != null) {
            device.close();
        }
        if (reader != null) {
            reader.close();
        }
        handler.removeCallbacksAndMessages(null);
        thread.quitSafely();
    }
}
