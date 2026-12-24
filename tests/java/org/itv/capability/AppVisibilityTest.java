package org.itv.capability;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Map;

import org.junit.Test;

public class AppVisibilityTest {
    @Test
    public void engineeringModulesNeverOnHomeShelvesOrAppGrid() {
        for (String p : new String[]{"org.itv.ota", "org.itv.diag", "org.itv.maintainer", "org.itv.setup",
                "com.android.settings", "com.android.provision", "com.android.sdksetup",
                "com.android.calculator2", "com.android.calendar", "com.android.email"}) {
            assertFalse("must be hidden from shelves: " + p, AppVisibility.isShelfApp(p));
            assertFalse("must be hidden from All Apps: " + p, AppVisibility.isVisibleApp(p));
        }
        for (String p : new String[]{"com.android.messaging", "com.android.quicksearchbox",
                "com.android.traceur", "org.chromium.webview_shell", "com.android.documentsui"}) {
            assertFalse("phone/SAF tool must be hidden from home shelf: " + p, AppVisibility.isShelfApp(p));
        }
        assertFalse(AppVisibility.isVisibleApp("com.android.messaging"));
        assertFalse(AppVisibility.isVisibleApp("com.android.traceur"));
        assertTrue(AppVisibility.isManageableApp("com.android.documentsui"));
    }

    @Test
    public void consumerAppsAndThirdPartyVisible() {
        assertTrue(AppVisibility.isShelfApp("org.itv.store"));
        assertTrue(AppVisibility.isShelfApp("org.xbmc.kodi"));
        assertTrue(AppVisibility.isShelfApp("dev.anilbeesetti.nextplayer"));
        assertTrue(AppVisibility.isVisibleApp("org.itv.settings"));
        assertFalse(AppVisibility.isShelfApp("org.itv.settings")); // settings lives on top bar gear
        assertFalse(AppVisibility.isVisibleApp("com.android.providers.contacts")); // provider is not an app icon
        assertFalse(AppVisibility.isShelfApp(null));
        assertFalse(AppVisibility.isVisibleApp(""));
        assertTrue(AppVisibility.isManageableApp("org.itv.ota")); // removable/diagnosable via system settings or adb only
        assertFalse(AppVisibility.isManageableApp("com.android.provision"));
    }

    @Test
    public void keymapNoneDisablesAndInvalidActionsIgnored() {
        assertEquals(Keymap.ACTION_NONE, Keymap.actionFor(Keymap.effective(Keymap.parseRemaps("178=none")), 178));
        Map<Integer, String> m = Keymap.effective(Keymap.parseRemaps("178=none;82=evil;abc=apps;0=apps"));
        assertEquals(Keymap.ACTION_NONE, m.get(178));
        assertEquals(Keymap.ACTION_APPS, m.get(82)); // invalid action ignored -> default preserved
        assertFalse(m.containsKey(Integer.valueOf(0)));

        Map<Integer, String> xml = Keymap.parseKeymapXml("<keys><keyboard code=\"99\" action=\"apps\"/>"
                + "<key code=\"178\" action=\"source\"/><key code=\"KEYCODE_GUIDE\" action=\"none\"/>"
                + "<key code=\"178\" action=\"badaction\"/></keys>");
        assertEquals(Keymap.ACTION_SOURCE, xml.get(178));
        assertEquals(Keymap.ACTION_NONE, xml.get(172));
        assertFalse(xml.containsKey(Integer.valueOf(99)));
    }
}
