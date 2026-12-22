package com.ahcrazy.applock;

import android.graphics.Rect;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Finds the previews of locked apps in the open-apps screen. Launchers differ, so a preview is any
 * large box that carries the name of an app; view ids only decide whether this is that screen.
 */
final class RecentsScanner {

    /** One preview. */
    static final class Card {
        final AccessibilityNodeInfo node;
        /** The locked app, or null when the launcher does not say which app this is. */
        final String packageName;
        /** Where it was at {@link #sampledAtMs}. */
        Rect bounds;
        long sampledAtMs;
        boolean visible;
        /** Cards with a higher number are drawn over it, or -1 when that cannot be told. */
        int order = -1;
        /** A view id inside it says that this is a preview. */
        private boolean known;

        Card(AccessibilityNodeInfo node, String packageName, Rect bounds) {
            this.node = node;
            this.packageName = packageName;
            this.bounds = bounds;
        }
    }

    static final class Result {
        /** The open-apps screen is showing. */
        boolean recents;
        /** At least one preview could be told apart, so the cards not listed are known to be fine. */
        boolean readable;
        final List<Card> locked = new ArrayList<>();
        /** Previews that stay visible; they may lie on top of a locked one. */
        final List<Card> others = new ArrayList<>();
    }

    private static final int MAX_NODES = 600;
    private static final Pattern CONTAINER = Pattern.compile("overview_panel|.*recents?_(view|container|panel).*");
    private static final Pattern TASK = Pattern.compile("task|task_?view.*|recents?_task.*|snapshot|task_?thumbnail.*");
    /** Invisible direction marks that launchers add around names. */
    private static final Pattern MARKS = Pattern.compile("[\\u200e\\u200f\\u202a-\\u202e\\u2066-\\u2069]");

    private final Rect screen;
    private final Map<String, String> lockedLabels;
    private final Result result = new Result();
    private final boolean fresh;
    private int visited;

    private RecentsScanner(Rect screen, Map<String, String> lockedLabels, boolean knownRecents, boolean fresh) {
        this.fresh = fresh;
        this.screen = screen;
        this.lockedLabels = lockedLabels;
        result.recents = knownRecents;
    }

    /**
     * @param lockedLabels normalized app name to package name, see {@link #normalize}
     * @param knownRecents the window already identified itself as the open-apps screen
     */
    static Result scan(AccessibilityNodeInfo root, Rect screen, Map<String, String> lockedLabels,
                       boolean knownRecents) {
        return scan(root, screen, lockedLabels, knownRecents, false);
    }

    /**
     * @param fresh asks the launcher about every view instead of using what Android remembers. That
     *              memory can miss changes, but asking is slower.
     */
    static Result scan(AccessibilityNodeInfo root, Rect screen, Map<String, String> lockedLabels,
                       boolean knownRecents, boolean fresh) {
        RecentsScanner scanner = new RecentsScanner(screen, lockedLabels, knownRecents, fresh);
        scanner.visit(root, null, false, false);
        if (!scanner.result.recents) {
            // Home screen folders and widgets carry app names too.
            scanner.result.locked.clear();
        }
        return scanner.result;
    }

    /** @return true when this node or something inside it has text */
    private boolean visit(AccessibilityNodeInfo node, Card parentCard, boolean inContainer,
                          boolean parentIsContainer) {
        if (node == null || ++visited > MAX_NODES || (fresh && !node.refresh())) {
            return false;
        }
        boolean visible = node.isVisibleToUser();
        if (!visible && !inContainer) {
            return false;
        }
        String id = idName(node);
        boolean container = CONTAINER.matcher(id).matches();
        boolean task = !container && TASK.matcher(id).matches();
        Rect bounds = new Rect();
        node.getBoundsInScreen(bounds);
        Card card = parentCard;
        if (card == null && !container && !node.isScrollable()
                // Cards still off screen are found early, so they are covered when they slide in.
                && (isCardSized(bounds) || (!visible && parentIsContainer && node.getChildCount() > 0))) {
            card = new Card(node, null, bounds);
            card.visible = visible;
            card.order = parentIsContainer ? node.getDrawingOrder() : -1;
        }
        if (task && card != null) {
            card.known = true;
        }
        if (visible && (container || (task && card != null))) {
            result.recents = true;
        }

        boolean hasText = false;
        for (CharSequence text : new CharSequence[]{node.getContentDescription(), node.getText()}) {
            if (text == null || text.length() == 0) {
                continue;
            }
            hasText = true;
            if (card != null) {
                result.readable = true;
                String owner = lockedApp(text);
                if (owner != null) {
                    cover(card, owner);
                }
            }
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            hasText |= visit(node.getChild(i), card, inContainer || container, container);
        }
        if (card != null && card.node == node && card.known && !hasText) {
            // The name is still loading: covered until it is known.
            cover(card, null);
        }
        if (card != null && card.node == node && card.order >= 0 && !isCovered(card)) {
            result.others.add(card);
        }
        return hasText;
    }

    private void cover(Card card, String packageName) {
        if (isCovered(card)) {
            return;
        }
        Card locked = new Card(card.node, packageName, card.bounds);
        locked.visible = card.visible;
        locked.order = card.order;
        result.locked.add(locked);
    }

    private boolean isCovered(Card card) {
        for (Card known : result.locked) {
            if (known.node == card.node) {
                return true;
            }
        }
        return false;
    }

    /** Large enough to show content, but not the whole screen. */
    private boolean isCardSized(Rect bounds) {
        // A card at the edge is only partly visible, so its width alone says little.
        return bounds.height() >= screen.height() * 0.2f && bounds.width() > 0
                && (long) bounds.width() * bounds.height() < screen.width() * (long) screen.height() * 0.85f;
    }

    private String lockedApp(CharSequence text) {
        String shown = normalize(text);
        for (Map.Entry<String, String> entry : lockedLabels.entrySet()) {
            if (containsName(shown, entry.getKey())) {
                return entry.getValue();
            }
        }
        return null;
    }

    static String normalize(CharSequence text) {
        return MARKS.matcher(text).replaceAll("").trim().toLowerCase(Locale.ROOT);
    }

    /** Whole words only: launchers add things like "WhatsApp, 5 minutes left today". */
    static boolean containsName(String shown, String name) {
        if (name.isEmpty()) {
            return false;
        }
        for (int at = shown.indexOf(name); at >= 0; at = shown.indexOf(name, at + 1)) {
            int end = at + name.length();
            if ((at == 0 || !Character.isLetterOrDigit(shown.charAt(at - 1)))
                    && (end == shown.length() || !Character.isLetterOrDigit(shown.charAt(end)))) {
                return true;
            }
        }
        return false;
    }

    private static String idName(AccessibilityNodeInfo node) {
        String id = node.getViewIdResourceName();
        return id == null ? "" : id.substring(id.indexOf('/') + 1).toLowerCase(Locale.ROOT);
    }
}
