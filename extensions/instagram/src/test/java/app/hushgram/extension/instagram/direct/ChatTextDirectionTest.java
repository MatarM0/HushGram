/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.direct;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.pm.ApplicationInfo;
import android.os.Looper;
import android.text.Layout;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import java.util.HashMap;
import java.util.Map;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.PauseForTests;

/** Right-to-left text in chats: a message starting in Arabic is laid out from the right, the rest stay. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class ChatTextDirectionTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private static final String MIXED = "هلو hello هذا المفروض supposed يصير كذا";

    private ActivityController<Activity> controller;
    private Activity activity;
    private TextView message;
    private TextView elsewhere;
    private EditText box;
    private FrameLayout list;
    private FrameLayout composed;

    @Before
    public void prepare() {
        // As Instagram's manifest says. Without it Android ignores every text direction a view asks for.
        RuntimeEnvironment.getApplication().getApplicationInfo().flags |= ApplicationInfo.FLAG_SUPPORTS_RTL;
        controller = Robolectric.buildActivity(Activity.class).setup().visible();
        activity = controller.get();
        ChatTextDirection.resetForTests();
        Map<String, Integer> ids = new HashMap<>();
        for (String name : new String[]{GlassChat.CHAT, GlassChat.MESSAGE_LIST, ChatTextDirection.MESSAGE_BOX,
                ChatTextDirection.COMPOSED_MESSAGES}) {
            ids.put(name, View.generateViewId());
        }
        GlassChat.idsForTests = ids;

        LinearLayout chat = new LinearLayout(activity);
        chat.setOrientation(LinearLayout.VERTICAL);
        chat.setId(ids.get(GlassChat.CHAT));
        FrameLayout list = new FrameLayout(activity);
        list.setId(ids.get(GlassChat.MESSAGE_LIST));
        FrameLayout row = new FrameLayout(activity);
        message = leftToRight(new TextView(activity));
        row.addView(message);
        list.addView(row);
        box = leftToRight(new EditText(activity));
        box.setId(ids.get(ChatTextDirection.MESSAGE_BOX));
        elsewhere = leftToRight(new TextView(activity));
        elsewhere.setText(MIXED);
        chat.addView(list);
        composed = new FrameLayout(activity);
        composed.setId(ids.get(ChatTextDirection.COMPOSED_MESSAGES));
        composed.setVisibility(View.GONE);
        chat.addView(composed);
        this.list = list;
        chat.addView(box);
        chat.addView(elsewhere);
        activity.setContentView(chat);
        shadowOf(Looper.getMainLooper()).idle();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        Settings.CHAT_TEXT_DIRECTION.save(true);
    }

    @After
    public void restore() {
        ChatTextDirection.resetForTests();
        GlassChat.idsForTests = null;
        Settings.CHAT_TEXT_DIRECTION.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        controller.pause().stop().destroy();
    }

    private static <T extends TextView> T leftToRight(T view) {
        view.setTextDirection(View.TEXT_DIRECTION_LTR);
        return view;
    }

    private static int paragraph(TextView view) {
        view.measure(View.MeasureSpec.makeMeasureSpec(2000, View.MeasureSpec.AT_MOST), View.MeasureSpec.UNSPECIFIED);
        return view.getLayout().getParagraphDirection(0);
    }

    /** The message in the report: from the left to begin with, from the right once looked at. */
    @Test
    public void aMessageStartingInArabicReadsFromTheRight() {
        message.setText(MIXED);
        assertEquals(Layout.DIR_LEFT_TO_RIGHT, paragraph(message));
        assertTrue(ChatTextDirection.check(activity));
        assertEquals(Layout.DIR_RIGHT_TO_LEFT, paragraph(message));
        assertFalse("nothing left to change", ChatTextDirection.check(activity));
        assertEquals("text outside the messages stays", View.TEXT_DIRECTION_LTR, elsewhere.getTextDirection());
    }

    /** Instagram 459's text views ask for the language's direction when the phone was in Arabic as they were first made. */
    @Test
    public void theLanguagesDirectionGivesWayToo() {
        message.setTextDirection(View.TEXT_DIRECTION_LOCALE);
        message.setText(MIXED);
        assertEquals("the app is in English", Layout.DIR_LEFT_TO_RIGHT, paragraph(message));
        assertTrue(ChatTextDirection.check(activity));
        assertEquals(Layout.DIR_RIGHT_TO_LEFT, paragraph(message));
    }

    @Test
    public void aMessageStartingInEnglishStillReadsFromTheLeft() {
        message.setText("hello هلو there");
        ChatTextDirection.check(activity);
        assertEquals(Layout.DIR_LEFT_TO_RIGHT, paragraph(message));
    }

    /** A row used again for a message with no right-to-left letters gets Instagram's own direction back. */
    @Test
    public void aRowUsedAgainGoesBack() {
        message.setText(MIXED);
        ChatTextDirection.check(activity);
        message.setText("hello");
        assertTrue(ChatTextDirection.check(activity));
        assertEquals(View.TEXT_DIRECTION_LTR, message.getTextDirection());
    }

    /** A left-to-right mark put before the message doesn't hide its first letter. */
    @Test
    public void aMarkBeforeTheMessageIsLookedPast() {
        message.setText("\u200E" + MIXED);
        ChatTextDirection.check(activity);
        assertEquals(Layout.DIR_RIGHT_TO_LEFT, paragraph(message));
    }

    @Test
    public void theMessageBoxFollowsWhatIsTyped() {
        box.setText(MIXED);
        assertTrue(ChatTextDirection.check(activity));
        assertEquals(Layout.DIR_RIGHT_TO_LEFT, paragraph(box));
    }

    @Test
    public void offOrPausedGivesInstagramsDirectionBack() {
        message.setText(MIXED);
        ChatTextDirection.check(activity);
        Settings.CHAT_TEXT_DIRECTION.save(false);
        assertTrue(ChatTextDirection.check(activity));
        assertEquals(View.TEXT_DIRECTION_LTR, message.getTextDirection());
        assertFalse(ChatTextDirection.check(activity));
        assertEquals(Boolean.FALSE, Settings.CHAT_TEXT_DIRECTION.defaultValue);
    }

    /** The second chat screen hides the usual list and keeps rows made of views in a view of its own. */
    @Test
    public void rowsOnTheSecondChatScreenAreRead() {
        list.setVisibility(View.GONE);
        composed.setVisibility(View.VISIBLE);
        TextView row = new TextView(activity);
        row.setText(MIXED);
        composed.addView(row);
        leftToRight(row);
        assertTrue(ChatTextDirection.check(activity));
        assertEquals(Layout.DIR_RIGHT_TO_LEFT, paragraph(row));
    }

    /** What Compose settled on gives way only for a text with a right-to-left letter it would lay out from the left. */
    @Test
    public void composeReadsFromTheFirstLetter() {
        int left = ChatTextDirection.COMPOSE_LTR;
        assertEquals(ChatTextDirection.COMPOSE_FIRST_LETTER, ChatTextDirection.composed(left, MIXED));
        assertEquals(ChatTextDirection.COMPOSE_RTL, ChatTextDirection.composed(left, "\u200E" + MIXED));
        assertEquals(left, ChatTextDirection.composed(left, "hello"));
        assertEquals(left, ChatTextDirection.composed(left, null));
        for (int other : new int[]{0, 2, 3, 4, 5}) assertEquals(other, ChatTextDirection.composed(other, MIXED));
        Settings.CHAT_TEXT_DIRECTION.save(false);
        assertEquals("off", left, ChatTextDirection.composed(left, MIXED));
    }
}
