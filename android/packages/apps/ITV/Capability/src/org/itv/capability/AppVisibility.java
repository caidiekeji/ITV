package org.itv.capability;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * Which packages belong on a consumer TV launcher (pure Java, host-testable).
 * Preinstalled APK != user-facing desktop icon: OTA, diagnostic export, self-heal maintenance
 * and first-boot wizard stay installed as system packages and are reached from Settings (or
 * launched once at first boot), never as icons in the TV home grid or shelves.
 */
public final class AppVisibility {
    private static final Set<String> INTERNAL_SYSTEM = new HashSet<String>(Arrays.asList(
            "org.itv.ota", "org.itv.diag", "org.itv.maintainer", "org.itv.setup",
            "com.android.provision", "com.android.sdksetup", "com.android.managedprovisioning",
            // phone Settings stays installed only for App Details / permissions screens; ITVSettings is our settings UI
            "com.android.settings"
    ));

    /** Phone-only AOSP apps that must never pollute a TV home launcher even if base image kept them. */
    private static final Set<String> PHONE_BLOAT = new HashSet<String>(Arrays.asList(
            "com.android.calculator", "com.android.calculator2", "com.android.calendar",
            "com.android.email", "com.android.browser", "com.android.camera", "com.android.camera2",
            "com.android.gallery", "com.android.gallery3d", "com.android.music", "com.android.soundrecorder",
            "com.android.deskclock", "com.android.contacts", "com.android.dialer", "com.android.printspooler",
            "com.android.messaging", "com.android.quicksearchbox", "com.android.traceur",
            "org.chromium.webview_shell"
    ));

    private AppVisibility() {
    }

    /** Visible on the Home app shelves (Settings itself lives in the top-bar gear and All Apps). */
    public static boolean isShelfApp(String pkg) {
        // DocumentsUI is kept installed for SAF ACTION_OPEN_DOCUMENT (OTA/Store USB import), not a home icon.
        return pkg != null && !"org.itv.launcher".equals(pkg)
                && !"org.itv.settings".equals(pkg) && !"com.android.documentsui".equals(pkg)
                && isVisibleApp(pkg);
    }

    /** Visible in All Apps (Settings included; internal engineering modules excluded). */
    public static boolean isVisibleApp(String pkg) {
        if (pkg == null || pkg.length() == 0) {
            return false;
        }
        return !INTERNAL_SYSTEM.contains(pkg) && !PHONE_BLOAT.contains(pkg)
                && !pkg.startsWith("com.android.providers.");
    }

    /** Settings -> Apps list: everything a user can inspect/uninstall, minus provision wizard stubs. */
    public static boolean isManageableApp(String pkg) {
        return pkg != null && !"com.android.provision".equals(pkg)
                && !"com.android.sdksetup".equals(pkg) && !"com.android.managedprovisioning".equals(pkg);
    }
}
