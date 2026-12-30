/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.*;
import android.app.Activity;
import android.preference.Preference;
import android.preference.PreferenceCategory;
import android.preference.PreferenceGroup;
import android.preference.SwitchPreference;
import java.util.Collections;
import java.util.EnumSet;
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
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.PauseForTests;

/** Right-to-left text in chats: a switch under Messages right after Right-to-left text in chats, off to start. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
@SuppressWarnings("deprecation")
public class ChatTextDirectionSettingsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private HushgramPreferenceFragment page;

    @Before public void prepare() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
        Settings.CHAT_TEXT_DIRECTION.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
    }
    @After public void close() throws Exception {
        if (controller != null) controller.close();
        Utils.awaitBackgroundTasksForTests();
        PatchFamily.inBuildForTests = null;
        Settings.CHAT_TEXT_DIRECTION.resetToDefault();
        HushgramPreferenceFragment.riskNoticeOffForTests = false;
    }
    private void open(EnumSet<PatchFamily> installed) throws Exception {
        PatchFamily.inBuildForTests = installed;
        controller = Robolectric.buildActivity(Activity.class).setup();
        page = new HushgramPreferenceFragment();
        controller.get().getFragmentManager().beginTransaction().add(android.R.id.content, page).commitNow();
        Utils.awaitBackgroundTasksForTests();
    }
    @Test public void missingPatchHasNoRow() throws Exception {
        open(EnumSet.noneOf(PatchFamily.class));
        assertNull(page.getPreferenceScreen().findPreference(Settings.CHAT_TEXT_DIRECTION.key));
    }
    @Test public void theSwitchSitsUnderMessagesOffToStart() throws Exception {
        open(EnumSet.of(PatchFamily.CHAT_TEXT_DIRECTION));
        SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.CHAT_TEXT_DIRECTION.key);
        assertNotNull("the patch alone brings the Messages page", row);
        assertEquals("Right-to-left text in chats", row.getTitle().toString());
        PreferenceCategory section = categoryHolding(page.getPreferenceScreen(), row);
        assertNotNull(section);
        assertEquals("Messages", section.getTitle().toString());
        assertFalse(row.isChecked());
        assertFalse(Settings.CHAT_TEXT_DIRECTION.get());
        assertFalse("a change shows on the next frame", Settings.CHAT_TEXT_DIRECTION.rebootApp);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.CHAT_TEXT_DIRECTION.key));
        row.setChecked(true);
        assertTrue(Settings.CHAT_TEXT_DIRECTION.get());
        assertEquals(Collections.singletonList(Settings.CHAT_TEXT_DIRECTION), PatchFamily.CHAT_TEXT_DIRECTION.switches);
    }
    @Test public void theSwitchFollowsCenterNames() throws Exception {
        open(EnumSet.of(PatchFamily.CENTER_CHAT_NAME, PatchFamily.CHAT_TEXT_DIRECTION));
        Preference row = page.getPreferenceScreen().findPreference(Settings.CHAT_TEXT_DIRECTION.key);
        PreferenceCategory messages = categoryHolding(page.getPreferenceScreen(), row);
        assertNotNull(messages);
        int at = -1;
        for (int i = 0; i < messages.getPreferenceCount(); i++) {
            if (messages.getPreference(i) == row) at = i;
        }
        assertEquals(Settings.CENTER_CHAT_NAME.key, messages.getPreference(at - 1).getKey());
    }
    private static PreferenceCategory categoryHolding(PreferenceGroup group, Preference row) {
        for (int i = 0; i < group.getPreferenceCount(); i++) {
            Preference child = group.getPreference(i);
            if (child instanceof PreferenceCategory) {
                PreferenceCategory category = (PreferenceCategory) child;
                for (int j = 0; j < category.getPreferenceCount(); j++) {
                    if (category.getPreference(j) == row) return category;
                }
            }
            if (child instanceof PreferenceGroup) {
                PreferenceCategory found = categoryHolding((PreferenceGroup) child, row);
                if (found != null) return found;
            }
        }
        return null;
    }
}
