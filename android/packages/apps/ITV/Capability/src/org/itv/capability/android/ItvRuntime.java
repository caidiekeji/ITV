package org.itv.capability.android;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.Context;
import android.provider.Settings;
import android.content.SharedPreferences;
import android.os.Build;
import android.view.Display;
import android.view.WindowManager;

import org.itv.capability.AdapterRegistry;
import org.itv.capability.Capability;
import org.itv.capability.Json;
import org.itv.capability.Probe;
import org.itv.capability.Result;
import org.itv.capability.VendorHooks;

import java.io.File;
import java.lang.ref.WeakReference;
import java.util.Map;

/**
 * Process-wide capability runtime: probe + hooks + registry + preferences.
 * Every ITV app calls ItvRuntime.init(this) from Application/Activity onCreate.
 */
public final class ItvRuntime {
    public static final String PREFS = "itv";
    public static final String KEY_DISPLAY_MODE = "itv_display_mode";
    public static final String KEY_OVERSCAN = "itv_overscan_percent";
    public static final String KEY_VOLUME = "itv_volume_percent";
    public static final String KEY_PASSTHROUGH = "itv_audio_passthrough";
    public static final String KEY_SCREENSAVER = "itv_screensaver_min";

    private static ItvRuntime instance;

    private final Context app;
    private WeakReference<Activity> activityRef = new WeakReference<Activity>(null);
    private final Probe probe;
    private final VendorHooks hooks;
    private final VendorHooks.Hook hook;
    private final AdapterRegistry registry;
    private final SharedPreferences prefs;

    private ItvRuntime(Context ctx) {
        this.app = ctx.getApplicationContext();
        this.prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        this.hooks = loadHooks();
        this.probe = CapabilityProbe.probe(app, hooks);
        VendorHooks.Hook h = hooks.find(probe.socVendor());
        if (h.isEmpty()) {
            h = hooks.findByHardware(Json.str(Json.map(probe.raw(), "soc"), "hardware", ""),
                    Json.str(Json.map(probe.raw(), "soc"), "board", ""));
        }
        this.hook = h;
        this.registry = AndroidCapabilities.createRegistry();
    }

    /** Secure setting system_server reads to decide whether to show the immersive-mode cling. */
    private static final String KEY_IMMERSIVE_CONFIRMATIONS = "immersive_mode_confirmations";
    private static boolean immersiveConfirmed;

    public static synchronized ItvRuntime init(Context ctx) {
        if (instance == null) {
            instance = new ItvRuntime(ctx);
        } else {
            instance = new ItvRuntime(ctx);
        }
        confirmImmersiveMode(ctx);
        return instance;
    }

    /**
     * The ITV shell is always fullscreen. AOSP's first-run "Viewing full screen — GOT IT" cling
     * (ImmersiveModeConfirmation) pops up over the home screen on devices that report a navigation
     * bar, takes window focus and leaves the launcher without any focused item until the user
     * presses OK. Record the confirmation up front as the OS itself — it runs as a privileged app
     * with WRITE_SECURE_SETTINGS; builds without that grant silently keep the stock prompt.
     */
    private static void confirmImmersiveMode(Context ctx) {
        if (immersiveConfirmed) {
            return;
        }
        immersiveConfirmed = true;
        try {
            ContentResolver cr = ctx.getApplicationContext().getContentResolver();
            if (!"confirmed".equals(Settings.Secure.getString(cr, KEY_IMMERSIVE_CONFIRMATIONS))) {
                Settings.Secure.putString(cr, KEY_IMMERSIVE_CONFIRMATIONS, "confirmed");
            }
        } catch (Throwable ignored) {
            // not privileged (e.g. a sideloaded debug APK): stock system prompt remains
        }
    }

    public static synchronized ItvRuntime get() {
        if (instance == null) {
            throw new IllegalStateException("ItvRuntime.init(Context) was not called");
        }
        return instance;
    }

    public static synchronized boolean isReady() {
        return instance != null;
    }

    private VendorHooks loadHooks() {
        File ext = CapabilityProbe.externalHooksFile();
        if (ext != null) {
            String text = Sys.readFile(ext.getAbsolutePath(), "");
            if (!text.isEmpty()) {
                try {
                    return VendorHooks.fromJson(text);
                } catch (Throwable ignored) {
                    // fall through to bundled asset
                }
            }
        }
        try {
            java.io.InputStream in = app.getAssets().open("itv_fallback_hooks.json");
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) {
                bos.write(buf, 0, n);
            }
            in.close();
            return VendorHooks.fromJson(new String(bos.toByteArray(), "UTF-8"));
        } catch (Throwable t) {
            return VendorHooks.empty();
        }
    }

    public Context context() {
        return app;
    }

    public SharedPreferences prefs() {
        return prefs;
    }

    public Probe probe() {
        return probe;
    }

    public VendorHooks hooks() {
        return hooks;
    }

    public VendorHooks.Hook hook() {
        return hook;
    }

    public AdapterRegistry registry() {
        return registry;
    }

    public Result invoke(Capability capability, String action, Map<String, Object> args) {
        return registry.invoke(capability, action, args, probe, hook);
    }

    public void attach(Activity activity) {
        activityRef = new WeakReference<Activity>(activity);
        applyStoredDisplayMode(activity);
    }

    public Activity activity() {
        return activityRef.get();
    }

    /** Re-apply the persisted preferred display mode to a freshly attached window (FR-04). */
    public void applyStoredDisplayMode(Activity activity) {
        if (activity == null || Build.VERSION.SDK_INT < 23) {
            return;
        }
        String saved = prefs.getString(KEY_DISPLAY_MODE, "");
        if (saved.isEmpty()) {
            return;
        }
        try {
            Display d = activity.getWindowManager().getDefaultDisplay();
            for (Display.Mode m : d.getSupportedModes()) {
                if (CapabilityProbe.shortMode(m.getPhysicalWidth(), m.getPhysicalHeight(), m.getRefreshRate()).equals(saved)) {
                    WindowManager.LayoutParams lp = activity.getWindow().getAttributes();
                    lp.preferredDisplayModeId = m.getModeId();
                    activity.getWindow().setAttributes(lp);
                    return;
                }
            }
        } catch (Throwable ignored) {
            // window not ready or mode vanished: keep default
        }
    }

    public int overscanPercent() {
        return prefs.getInt(KEY_OVERSCAN, 5);
    }

    /** Read a system property via reflection (ro.* build facts shown in Settings/Diag). */
    public static String systemProp(String key, String def) {
        return Sys.prop(key, def);
    }

    /** Current keymap: defaults overlaid with the user's remap string in prefs. */
    public Map<Integer, String> keymap() {
        Map<Integer, String> effective = org.itv.capability.Keymap.effective(
                org.itv.capability.Keymap.parseRemaps(prefs.getString(KEY_KEYMAP, "")));
        return effective;
    }

    public static final String KEY_KEYMAP = "itv_keymap";
    public static final String KEY_AUDIO_SYNC = "itv_audio_sync_ms";
    public static final String KEY_SETUP_DONE = "itv_setup_done";
    public static final String KEY_ROLLBACK_INDEX = "itv_rollback_index";
}