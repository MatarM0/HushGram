/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.direct;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Map;
import java.util.WeakHashMap;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.instagram.settings.SettingsStatus;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.ViewWatcher;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Right-to-left text in chats: a message that starts in Arabic, Hebrew or another right-to-left
 * language is laid out from the right, so words of another language mixed into it stay in order.
 *
 * <p>Laid out from the left, such a message has its first word at the far left and its last at the
 * far right, each run in the wrong place. Android picks the direction from the first letter by
 * itself unless a view asks for something else. On 459 a message is a TightTextView, whose
 * IgTextView asks for the language's direction when the phone's language was right to left as the
 * first one was made. With Instagram itself in English that's left to right, whatever a message says.
 * So this gives the texts in a chat's list of messages, and the message box, Android's choice back.
 * Only a text holding a right-to-left letter is touched, and only when its view asks for something
 * else. Each paragraph keeps a direction of its own. The chat is found by the ids {@link GlassChat}
 * and {@link ChatBackground} find it by, before a frame that follows a layout or a scroll.
 *
 * <p>459 also has a second chat screen, which some accounts get: Compose draws its messages, with
 * the usual list hidden beside it. There a message has no view to change, and Compose lays a text
 * that asks for nothing from the side the app's own language starts at. The patch hands the direction
 * Compose settled on to {@link #composed}, which has it read from the first letter instead. Compose
 * doesn't say which screen a text is for, so that reaches the rest of Instagram's Compose text too.
 *
 * <p>With the switch off, HushGram paused or anything thrown, each view gets Instagram's own
 * direction back, and Compose keeps the one it had.
 */
public final class ChatTextDirection {
    static final String HOOK = "chat text direction";
    static final String COUNT_MESSAGES = "chat texts read from their first letter";
    static final String COUNT_BOX = "message boxes read from their first letter";
    static final String COUNT_COMPOSED = "Compose texts read from their first letter";
    /** The view the second chat screen's messages are drawn in. */
    static final String COMPOSED_MESSAGES = "direct_thread_lazy_column_host";
    /** Compose's own numbers for a text's direction. */
    static final int COMPOSE_LTR = 1;
    static final int COMPOSE_RTL = 2;
    static final int COMPOSE_FIRST_LETTER = 4;
    /** The chat's message box. */
    static final String MESSAGE_BOX = "row_thread_composer_edittext";
    /** How long the search for a chat waits between tries while there's none, so a feed isn't searched every frame. */
    static final long SEARCH_EVERY_MS = GlassChat.SEARCH_EVERY_MS;

    private static boolean registered;
    private static WeakReference<View> list = new WeakReference<>(null);
    private static WeakReference<TextView> box = new WeakReference<>(null);
    /** Each text changed, with the direction it had. Main thread. */
    private static final Map<TextView, Integer> changed = new WeakHashMap<>();
    private static long searchedAt = -SEARCH_EVERY_MS;
    private static boolean lookAgain;

    private static final ViewWatcher.Member MEMBER = new ViewWatcher.Member() {
        @Override public boolean wanted() {
            return true;
        }

        @Override public boolean preDraw(Activity owner, boolean laidOut) {
            return laidOut && check(owner);
        }

        @Override public boolean followsScrolls() {
            return true;
        }
    };

    private ChatTextDirection() {
    }

    /** Called as the application starts. Does nothing in a build without the patch. */
    public static void install(Context context) {
        try {
            if (registered || !(context instanceof Application) || !SettingsStatus.chatTextDirection()) return;
            registered = true;
            ViewWatcher.onResumeAndPause((Application) context, ChatTextDirection::resumed, ChatTextDirection::paused);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.CHAT_TEXT_DIRECTION, HOOK + " start", failure);
        }
    }

    static void resumed(Activity activity) {
        try {
            if (on()) ViewWatcher.join(activity, MEMBER);
            else restore();
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.CHAT_TEXT_DIRECTION, HOOK, failure);
        }
    }

    static void paused(Activity activity) {
        try {
            ViewWatcher.leave(activity, MEMBER);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.CHAT_TEXT_DIRECTION, HOOK, failure);
        }
    }

    /** Whether the switch is on, HushGram isn't paused and the settings are read. */
    static boolean on() {
        return Utils.settingsReady() && Settings.CHAT_TEXT_DIRECTION.get();
    }

    /** Looks at the chat [activity] shows, and answers whether a text changed, so the frame is laid out again. Never throws. */
    static boolean check(Activity activity) {
        try {
            if (!on()) return restore();
            View messages = messages(activity);
            if (messages == null) return false;
            boolean any = read(messages);
            TextView field = box(activity);
            if (field != null && read(field, COUNT_BOX)) any = true;
            return any;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.CHAT_TEXT_DIRECTION, HOOK, failure);
            try {
                restore();
            } catch (Throwable ignored) {
                // Already reporting the first failure.
            }
            return false;
        }
    }

    /** The list of messages on screen, looked for at most every {@link #SEARCH_EVERY_MS} while there's none. */
    @Nullable
    private static View messages(Activity activity) {
        View known = list.get();
        if (known != null && known.isAttachedToWindow() && known.isShown()
                && known.getRootView() == activity.getWindow().getDecorView()) {
            return known;
        }
        long now = SystemClock.uptimeMillis();
        long waited = now - searchedAt;
        if (waited < SEARCH_EVERY_MS) {
            lookAgainLater(activity, SEARCH_EVERY_MS - waited);
            return null;
        }
        searchedAt = now;
        View found = ChatBackground.find(activity);
        if (found == null) found = composedMessages(activity);
        list = new WeakReference<>(found);
        if (found != null) HookStatus.invoked(FamilyNames.CHAT_TEXT_DIRECTION);
        return found;
    }

    /** The second chat screen's messages, which can still hold rows made of views. */
    @Nullable
    private static View composedMessages(Activity activity) {
        int id = GlassChat.id(activity, COMPOSED_MESSAGES);
        View found = id == 0 ? null : activity.findViewById(id);
        return found != null && found.isShown() ? found : null;
    }

    /**
     * Called by the patch as Compose gets [text] ready to lay out, with the direction it settled on.
     * Answers the direction to use: from the first letter for a text holding a right-to-left one that
     * would be laid out from the left, else the same. Any thread. Never throws.
     */
    public static int composed(int direction, String text) {
        try {
            if (direction != COMPOSE_LTR || text == null || !on()) return direction;
            int wanted = wanted(text);
            if (wanted == View.TEXT_DIRECTION_INHERIT) return direction;
            HookStatus.counted(FamilyNames.CHAT_TEXT_DIRECTION, COUNT_COMPOSED);
            return wanted == View.TEXT_DIRECTION_RTL ? COMPOSE_RTL : COMPOSE_FIRST_LETTER;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.CHAT_TEXT_DIRECTION, HOOK + " in Compose", failure);
            return direction;
        }
    }

    /** A chat opened between two searches may draw no more frames by itself, so one look is asked for. */
    private static void lookAgainLater(Activity activity, long wait) {
        if (lookAgain) return;
        lookAgain = true;
        View decor = activity.getWindow().getDecorView();
        decor.postDelayed(() -> {
            lookAgain = false;
            if (ViewWatcher.joined(activity, MEMBER) && check(activity)) decor.invalidate();
        }, wait);
    }

    @Nullable
    private static TextView box(Activity activity) {
        TextView known = box.get();
        if (known != null && known.isAttachedToWindow()
                && known.getRootView() == activity.getWindow().getDecorView()) {
            return known;
        }
        int id = GlassChat.id(activity, MESSAGE_BOX);
        View found = id == 0 ? null : activity.findViewById(id);
        if (!(found instanceof TextView)) return null;
        box = new WeakReference<>((TextView) found);
        return (TextView) found;
    }

    /** Every text under [view]. */
    private static boolean read(View view) {
        if (view.getVisibility() != View.VISIBLE) return false;
        if (view instanceof TextView) return read((TextView) view, COUNT_MESSAGES);
        if (!(view instanceof ViewGroup)) return false;
        ViewGroup group = (ViewGroup) view;
        boolean any = false;
        for (int i = 0, n = group.getChildCount(); i < n; i++) any |= read(group.getChildAt(i));
        return any;
    }

    /** Gives [view] the direction its text wants, or its own back. Answers whether it changed. */
    private static boolean read(TextView view, String counted) {
        int wanted = wanted(view.getText());
        if (wanted == View.TEXT_DIRECTION_INHERIT) return giveBack(view);
        int now = view.getTextDirection();
        if (now == wanted) return false;
        if (!changed.containsKey(view)) changed.put(view, now);
        view.setTextDirection(wanted);
        HookStatus.counted(FamilyNames.CHAT_TEXT_DIRECTION, counted);
        return true;
    }

    /**
     * The direction for [text]: from its first letter when it holds a right-to-left one, right to left
     * outright when a left-to-right mark put before such a first letter would hide it from Android's
     * own look, and {@link View#TEXT_DIRECTION_INHERIT} when there's nothing to change.
     */
    static int wanted(@Nullable CharSequence text) {
        if (text == null) return View.TEXT_DIRECTION_INHERIT;
        boolean marked = false;
        boolean started = false;
        for (int at = 0, length = text.length(); at < length; ) {
            int letter = Character.codePointAt(text, at);
            at += Character.charCount(letter);
            if (letter == LEFT_TO_RIGHT_MARK) {
                marked |= !started;
                continue;
            }
            if (letter == RIGHT_TO_LEFT_MARK) continue;
            byte kind = Character.getDirectionality(letter);
            if (kind == Character.DIRECTIONALITY_RIGHT_TO_LEFT || kind == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC) {
                return marked && !started ? View.TEXT_DIRECTION_RTL : View.TEXT_DIRECTION_FIRST_STRONG;
            }
            if (kind == Character.DIRECTIONALITY_LEFT_TO_RIGHT) started = true;
        }
        return View.TEXT_DIRECTION_INHERIT;
    }

    private static final int LEFT_TO_RIGHT_MARK = 0x200E;
    private static final int RIGHT_TO_LEFT_MARK = 0x200F;

    private static boolean giveBack(TextView view) {
        Integer before = changed.remove(view);
        if (before == null || view.getTextDirection() == before) return false;
        view.setTextDirection(before);
        return true;
    }

    /** Gives every text changed Instagram's own direction back. */
    static boolean restore() {
        if (changed.isEmpty()) return false;
        boolean any = false;
        for (TextView view : new ArrayList<>(changed.keySet())) any |= giveBack(view);
        return any;
    }

    static void resetForTests() {
        changed.clear();
        list = new WeakReference<>(null);
        box = new WeakReference<>(null);
        searchedAt = -SEARCH_EVERY_MS;
        lookAgain = false;
        registered = false;
    }
}
