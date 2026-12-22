package com.ahcrazy.applock;

import android.graphics.Rect;
import android.view.accessibility.AccessibilityNodeInfo;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

import java.util.Collections;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class RecentsScannerTest {

    private static final Rect SCREEN = new Rect(0, 0, 1080, 2400);
    private static final String CHAT = "com.example.chat";
    private static final Map<String, String> LOCKED = Collections.singletonMap("chat", CHAT);

    private static AccessibilityNodeInfo node(String id, String description, Rect bounds,
                                              AccessibilityNodeInfo... children) {
        AccessibilityNodeInfo node = AccessibilityNodeInfo.obtain();
        node.setViewIdResourceName(id == null ? null : "com.example.launcher:id/" + id);
        node.setContentDescription(description);
        node.setBoundsInScreen(bounds);
        node.setVisibleToUser(true);
        for (AccessibilityNodeInfo child : children) {
            Shadows.shadowOf(node).addChild(child);
        }
        return node;
    }

    private static final Rect LEFT = new Rect(0, 500, 200, 1900);
    private static final Rect MIDDLE = new Rect(240, 500, 840, 1900);

    private static RecentsScanner.Result scan(AccessibilityNodeInfo root) {
        return RecentsScanner.scan(root, SCREEN, LOCKED, false);
    }

    @Test
    public void onlyTheLockedCardIsCovered() {
        RecentsScanner.Result result = scan(node(null, null, SCREEN, node("overview_panel", null, SCREEN,
                node("task", "Chat, 5 minutes left today", LEFT), node("task", "Browser", MIDDLE))));
        assertTrue(result.recents);
        assertTrue(result.readable);
        assertEquals(1, result.locked.size());
        assertEquals(LEFT, result.locked.get(0).bounds);
        assertEquals(CHAT, result.locked.get(0).packageName);
    }

    @Test
    public void aNameInsideTheCardCoversTheWholeCard() {
        RecentsScanner.Result result = scan(node("recents_view", null, SCREEN,
                node(null, null, MIDDLE, node("title", "Chat", new Rect(240, 500, 500, 560)))));
        assertEquals(MIDDLE, result.locked.get(0).bounds);
    }

    @Test
    public void aCardWithoutANameIsCovered() {
        RecentsScanner.Result result = scan(node("overview_panel", null, SCREEN,
                node(null, null, LEFT, node("snapshot", null, LEFT)), node("task", "Browser", MIDDLE)));
        assertEquals(1, result.locked.size());
        assertNull(result.locked.get(0).packageName);
    }

    @Test
    public void suggestedAppsBelowTheCardsAreLeftAlone() {
        RecentsScanner.Result result = scan(node("overview_panel", null, SCREEN,
                node("task", "Browser", MIDDLE),
                node(null, null, new Rect(0, 2100, 1080, 2300),
                        node("icon", "Chat", new Rect(100, 2120, 250, 2280)))));
        assertTrue(result.locked.isEmpty());
    }

    @Test
    public void theHomeScreenIsNeverCovered() {
        RecentsScanner.Result result = scan(node("workspace", null, SCREEN,
                node("widget", "Chat", MIDDLE)));
        assertFalse(result.recents);
        assertTrue(result.locked.isEmpty());
    }

    @Test
    public void namesMatchAsWholeWords() {
        assertTrue(RecentsScanner.containsName("chat and browser", "chat"));
        assertTrue(RecentsScanner.containsName(RecentsScanner.normalize("\u2068واتساب\u2069"), "واتساب"));
        assertFalse(RecentsScanner.containsName("snapchat", "chat"));
        assertFalse(RecentsScanner.containsName("anything", ""));
    }

    @Test
    public void aCardCutOffAtTheEdgeKeepsItsSize() {
        float shape = 700f / 1400f;
        assertEquals(new Rect(-562, 200, 138, 1600), CardFollower.whole(new Rect(0, 200, 138, 1600), 1080, shape));
        assertEquals(new Rect(942, 200, 1642, 1600), CardFollower.whole(new Rect(942, 200, 1080, 1600), 1080, shape));
        // Completely outside, which Android reports with the edges swapped.
        assertEquals(new Rect(-854, 200, -154, 1600), CardFollower.whole(new Rect(0, 200, -154, 1600), 1080, shape));
        assertEquals(new Rect(190, 200, 890, 1600), CardFollower.whole(new Rect(190, 200, 890, 1600), 1080, shape));
        assertEquals("nothing known yet", new Rect(0, 200, 138, 1600), CardFollower.whole(new Rect(0, 200, 138, 1600), 1080, 0f));
    }
}
