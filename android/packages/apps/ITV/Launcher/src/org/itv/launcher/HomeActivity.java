package org.itv.launcher;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.itv.capability.Capability;
import org.itv.capability.DegradationMatrix;
import org.itv.capability.android.ItvRuntime;
import org.itv.ui.AppIconView;
import org.itv.ui.CardPoster;
import org.itv.ui.FocusFrame;
import org.itv.ui.IconView;
import org.itv.ui.Itv;
import org.itv.ui.Osd;
import org.itv.ui.PathIcons;
import org.itv.ui.RowList;
import org.itv.ui.SmoothScrollView;
import org.itv.ui.StateView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * ITV Launcher (FR-02), Apple tvOS layout: clock bar + two aligned shelves on one 1120dp grid
 * (32dp gutters, 4x256 + 3x32 = 6x160 + 5x32 = 1120dp) —
 * 推荐: four exact 16:9 (256x144dp) colour-field posters visible + a 5th peeking from the right;
 * 常用应用: six tvOS 5:3 landscape icons (5 frequent + 全部应用), labels shown only on focus.
 * Default focus is the first 推荐 poster, so D-pad DOWN moves cleanly into 常用应用.
 * Full app list lives behind 全部应用 (AppsActivity). Tier T3/T4 keep the compact 4-column grid.
 */
public final class HomeActivity extends Activity {
    private static final int FREQUENT_LIMIT = 5;
    private static final int RECOMMEND_LIMIT = 6;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private StateView state;
    private LinearLayout home;
    private Osd osd;
    private View defaultFocus;
    private FrameLayout rootFrame;
    private boolean setupLaunched;
    private TextView timeView;
    private TextView dateView;
    private TextView netView;
    private IconView netIcon;
    private List<AppRepository.Entry> apps;
    private boolean built;
    private boolean refreshOnResume;
    private String pendingFocusPkg;
    private String focusedPkg;
    /** The "信号源" chip: focusable, but never the default landing spot on cold boot. */
    private LinearLayout sourceChip;
    /** True once a deliberate focus target (常用应用 tile / restored tile) has been accepted. */
    private boolean initialFocusDone;

    private final Runnable clockTick = new Runnable() {
        @Override
        public void run() {
            updateClock();
            handler.postDelayed(this, 30000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ItvRuntime.init(this);
        Itv.setupWindow(this);
        ItvRuntime.get().attach(this);

        FrameLayout root = new FrameLayout(this);
        rootFrame = root;
        Itv.ambient(root);
        state = new StateView(this);
        root.addView(state, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        setContentView(root);
        Itv.applyOverscan(this, root);
        osd = Osd.attach(this);

        state.showLoading("正在准备桌面");
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                load(true);
            }
        }, 60);
    }

    private void load(final boolean animate) {
        try {
            apps = AppRepository.load(this);
            buildHome();
            SmoothScrollView scroll = new SmoothScrollView(this);
            Itv.allowOverflow(scroll);
            Itv.allowOverflow(state);
            scroll.addView(home, new SmoothScrollView.LayoutParams(
                    SmoothScrollView.LayoutParams.MATCH_PARENT, SmoothScrollView.LayoutParams.WRAP_CONTENT));
            state.showReady(scroll);
            built = true;
            handler.post(new Runnable() {
                @Override
                public void run() {
                    focusDefault();
                    if (animate) {
                        revealRows();
                    }
                }
            });
        } catch (Throwable t) {
            state.showError("桌面加载失败：" + t.getClass().getSimpleName(), "重试", new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    state.showLoading("正在准备桌面");
                    load(true);
                }
            });
        }
    }

    /** Staggered row reveal (fade + 12dp rise, 220ms, 40ms per row) — skipped when motion is off. */
    private void revealRows() {
        if (!Itv.motionEnabled(this) || home == null) {
            return;
        }
        int rise = Itv.dp(this, 12);
        for (int i = 0; i < home.getChildCount(); i++) {
            View v = home.getChildAt(i);
            v.setAlpha(0f);
            v.setTranslationY(rise);
            v.animate().alpha(1f).translationY(0f)
                    .setStartDelay(i * Itv.ANIM_ENTER_STAGGER)
                    .setDuration(Itv.ANIM_ENTER)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
        }
    }

    private void buildHome() {
        boolean compact = DegradationMatrix.compactHome(ItvRuntime.get().probe());
        defaultFocus = null;
        initialFocusDone = false;
        sourceChip = null;
        home = new LinearLayout(this);
        home.setOrientation(LinearLayout.VERTICAL);
        Itv.allowOverflow(home);
        // 5% overscan already supplies 96px side margins; +12dp keeps >=53dp safe zone at 0% overscan too.
        // Leave room for first-card focus scale so its left edge never clips against the panel.
        home.setPadding(Itv.dp(this, 28), Itv.dp(this, 8), Itv.dp(this, 28), Itv.dp(this, 8));

        home.addView(buildClockBar());

        if (!compact) {
            RowList posters = new RowList(this, "应用");
            for (AppRepository.Entry e : AppRepository.recommended(apps, RECOMMEND_LIMIT)) {
                final AppRepository.Entry app = e;
                if (!org.itv.capability.AppVisibility.isShelfApp(e.pkg)) {
                    continue;
                }
                CardPoster p = CardPoster.forApp(this, e.label, e.pkg, e.icon);
                p.setTag(e.pkg);
                p.setClickable(true);
                p.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        launch(app);
                    }
                });
                posters.addItem(p, CardPoster.WIDTH_DP, CardPoster.HEIGHT_DP, Itv.GRID_GAP_DP);
                if (defaultFocus == null) {
                    defaultFocus = p;
                }
            }
            if (defaultFocus == null) {
                // Store is preinstalled on ITV; keep a reachable app shelf entry even in stripped ROMs.
                CardPoster storePoster = new CardPoster(this, "应用商店", null, "bag", "org.itv.store");
                storePoster.setTag("store-fallback");
                storePoster.setClickable(true);
                storePoster.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        openStore();
                    }
                });
                posters.addItem(storePoster, CardPoster.WIDTH_DP, CardPoster.HEIGHT_DP, Itv.GRID_GAP_DP);
                defaultFocus = storePoster;
            }
            addRow(posters, 28);

            // Home-user quick functions on the exact same 1120dp grid; engineering tools live in Settings.
            RowList quick = new RowList(this, "快捷功能");
            quick.addItem(quickTile("信号源", "source", "org.itv.diag", new Runnable() {
                @Override
                public void run() {
                    startActivity(new Intent(HomeActivity.this, SourceActivity.class));
                }
            }), AppIconView.ICON_W_DP, -1, Itv.GRID_GAP_DP);
            quick.addItem(quickTile("网络", "network", "org.itv.ota", new Runnable() {
                @Override
                public void run() {
                    openSettingsSection("network");
                }
            }), AppIconView.ICON_W_DP, -1, Itv.GRID_GAP_DP);
            quick.addItem(quickTile("设置", "gear", "org.itv.settings", new Runnable() {
                @Override
                public void run() {
                    Intent si = new Intent(Intent.ACTION_MAIN);
                    si.setClassName("org.itv.settings", "org.itv.settings.SettingsActivity");
                    startActivity(si);
                }
            }), AppIconView.ICON_W_DP, -1, Itv.GRID_GAP_DP);
            quick.addItem(quickTile("全部应用", "apps", null, new Runnable() {
                @Override
                public void run() {
                    startActivity(new Intent(HomeActivity.this, AppsActivity.class));
                }
            }), AppIconView.ICON_W_DP, -1, Itv.GRID_GAP_DP);
            addRow(quick, 28);
        } else {
            // T3/T4 compact: 4-column grid of 5:3 icons (labels always shown, no shelves).
            LinearLayout grid = new LinearLayout(this);
            grid.setOrientation(LinearLayout.VERTICAL);
            Itv.allowOverflow(grid);
            LinearLayout row = null;
            for (int i = 0; i < apps.size(); i++) {
                if (i % 4 == 0) {
                    row = new LinearLayout(this);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    Itv.allowOverflow(row);
                    grid.addView(row, new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
                }
                AppRepository.Entry e = apps.get(i);
                View tile = AppIconView.forApp(this, e.label, e.pkg, e.icon);
                FocusFrame ff = FocusFrame.wrap(this, tile, Itv.FOCUS_SCALE_CARD);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
                lp.topMargin = Itv.dp(this, 10);
                lp.bottomMargin = Itv.dp(this, 10);
                row.addView(ff, lp);
                if (defaultFocus == null) {
                    defaultFocus = tile;
                }
            }
            LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            glp.topMargin = Itv.dp(this, 18);
            home.addView(grid, glp);
        }
    }

    private View quickTile(String label, String glyph, String seed, final Runnable action) {
        AppIconView icon = AppIconView.forGlyph(this, label, glyph, seed).setLabelOnFocusOnly(true);
        icon.setClickable(true);
        icon.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                action.run();
            }
        });
        return icon;
    }

    private void openStore() {
        try {
            Intent i = new Intent(Intent.ACTION_MAIN);
            i.setClassName("org.itv.store", "org.itv.store.StoreActivity");
            startActivity(i);
        } catch (Throwable t) {
            osd.toast("应用商店不可用");
        }
    }

    private void openSettingsSection(String section) {
        try {
            Intent i = new Intent(Intent.ACTION_MAIN);
            i.setClassName("org.itv.settings", "org.itv.settings.SettingsActivity");
            i.putExtra("open_section", section);
            startActivity(i);
        } catch (Throwable t) {
            osd.toast("设置应用不可用");
        }
    }

    /** First-boot Setup Wizard: runs once after provision, then never appears as a desktop icon. */
    private void maybeLaunchSetup() {
        if (setupLaunched) {
            return;
        }
        int done = ItvRuntime.get().prefs().getInt(ItvRuntime.KEY_SETUP_DONE, 0);
        try {
            if (android.provider.Settings.Global.getInt(getContentResolver(), ItvRuntime.KEY_SETUP_DONE, 0) == 1) {
                done = 1;
            }
        } catch (Throwable ignored) {
            // use prefs value above
        }
        if (done == 1 || ItvRuntime.get().prefs().getInt(ItvRuntime.KEY_SETUP_DONE, 0) == 1) {
            return;
        }
        setupLaunched = true;
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                try {
                    startActivity(new Intent().setClassName("org.itv.setup", "org.itv.setup.SetupActivity"));
                } catch (Throwable t) {
                    setupLaunched = false;
                }
            }
        }, 350);
    }

    private void addRow(View row, int topMarginDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Itv.dp(this, topMarginDp);
        home.addView(row, lp);
    }

    private View appTile(final AppRepository.Entry e) {
        AppIconView icon = AppIconView.forApp(this, e.label, e.pkg, e.icon).setLabelOnFocusOnly(true);
        icon.setTag(e.pkg);
        icon.setClickable(true);
        icon.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                launch(e);
            }
        });
        return icon;
    }

    private View buildClockBar() {
        LinearLayout bar = new LinearLayout(this);
        Itv.allowOverflow(bar);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout clockCol = new LinearLayout(this);
        clockCol.setOrientation(LinearLayout.HORIZONTAL);
        clockCol.setGravity(Gravity.CENTER_VERTICAL | Gravity.LEFT);

        timeView = Itv.mediumText(this, "", Itv.SP_CLOCK, Itv.COLOR_TEXT);
        timeView.setLetterSpacing(-0.025f);
        timeView.setIncludeFontPadding(false);
        clockCol.addView(timeView);

        dateView = Itv.mediumText(this, "", Itv.SP_STATUS, Itv.COLOR_TEXT2);
        dateView.setIncludeFontPadding(false);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        dlp.leftMargin = Itv.dp(this, 16);
        clockCol.addView(dateView, dlp);
        bar.addView(clockCol, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        // Network status: quiet neutral monochrome, never alarm-red on a healthy idle desktop.
        LinearLayout netBox = new LinearLayout(this);
        netBox.setOrientation(LinearLayout.HORIZONTAL);
        netBox.setGravity(Gravity.CENTER_VERTICAL);
        netIcon = PathIcons.view(this, "network", 18, Itv.COLOR_TEXT2);
        netBox.addView(netIcon);
        netView = Itv.mediumText(this, "", Itv.SP_STATUS, Itv.COLOR_TEXT2);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        nlp.leftMargin = Itv.dp(this, 7);
        netBox.addView(netView, nlp);
        LinearLayout.LayoutParams nblp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        nblp.rightMargin = Itv.dp(this, 20);
        bar.addView(netBox, nblp);

        // Source switch pill (radius 22dp, 44dp height) — Apple tvOS capsule proportions.
        sourceChip = new LinearLayout(this);
        sourceChip.setOrientation(LinearLayout.HORIZONTAL);
        sourceChip.setGravity(Gravity.CENTER_VERTICAL);
        sourceChip.setPadding(Itv.dp(this, 18), 0, Itv.dp(this, 18), 0);
        sourceChip.setBackground(Itv.rowFill(this, 22));
        final IconView sourceIcon = PathIcons.view(this, "source", 18, Itv.COLOR_TEXT);
        sourceChip.addView(sourceIcon);
        final TextView sourceLabel = Itv.mediumText(this, "信号源", Itv.SP_STATUS, Itv.COLOR_TEXT);
        LinearLayout.LayoutParams sllp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        sllp.leftMargin = Itv.dp(this, 8);
        sourceChip.addView(sourceLabel, sllp);
        sourceChip.setFocusable(true);
        sourceChip.setFocusableInTouchMode(true);
        sourceChip.setClickable(true);
        sourceChip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(HomeActivity.this, SourceActivity.class));
            }
        });
        // set the tonal listener BEFORE wrapping so FocusFrame chains it instead of replacing it
        sourceChip.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                v.setBackground(hasFocus ? Itv.focusPlate(HomeActivity.this, 22)
                        : Itv.rowFill(HomeActivity.this, 22));
                sourceLabel.setTextColor(hasFocus ? Itv.COLOR_ON_PLATE : Itv.COLOR_TEXT);
                sourceIcon.setColor(hasFocus ? Itv.COLOR_ON_PLATE : Itv.COLOR_TEXT);
            }
        });
        FocusFrame chipFrame = FocusFrame.wrap(this, sourceChip, Itv.FOCUS_SCALE_CHIP);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, Itv.dp(this, 44));
        bar.addView(chipFrame, clp);

        updateClock();
        handler.removeCallbacks(clockTick);
        handler.postDelayed(clockTick, 30000);
        return bar;
    }

    private void updateClock() {
        long now = System.currentTimeMillis();
        if (timeView != null) {
            timeView.setText(new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date(now)));
        }
        if (dateView != null) {
            dateView.setText(new SimpleDateFormat("M月d日 EEEE", Locale.CHINA).format(new Date(now)));
        }
        if (netView != null) {
            boolean online = isOnline();
            netView.setText(online ? "已联网" : "离线");
            netView.setTextColor(Itv.COLOR_TEXT2);
            if (netIcon != null) {
                netIcon.setIcon(online ? "network" : "wifi-off");
                netIcon.setColor(Itv.COLOR_TEXT2);
            }
        }
    }

    private boolean isOnline() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            NetworkInfo info = cm == null ? null : cm.getActiveNetworkInfo();
            return info != null && info.isConnected();
        } catch (Throwable t) {
            return false;
        }
    }

    private void launch(AppRepository.Entry e) {
        try {
            AppRepository.recordLaunch(this, e);
            pendingFocusPkg = e.pkg;
            refreshOnResume = true;
            startActivity(AppRepository.launchIntent(e));
        } catch (Throwable t) {
            osd.toast("无法启动 " + e.label);
        }
    }

    /** After returning from an app, re-rank 常用应用 and keep focus on the app just used. */
    @Override
    protected void onResume() {
        super.onResume();
        if (rootFrame != null) {
            Itv.applyOverscan(this, rootFrame);
        }
        maybeLaunchSetup();
        // Always reload on resume: apps may have been installed/uninstalled in Store or Settings
        // without Home.launch() running (previously new installs never appeared until reboot).
        if (built) {
            refreshOnResume = false;
            load(false);
        }
    }

    /** True when v is part of the current home content (not the decor / a stale removed view). */
    private boolean isInHome(View v) {
        if (home == null || v == null) {
            return false;
        }
        View p = v;
        while (p != null) {
            if (p == home) {
                return true;
            }
            android.view.ViewParent parent = p.getParent();
            p = parent instanceof View ? (View) parent : null;
        }
        return false;
    }

    private void focusDefault() {
        View cur = getCurrentFocus();
        // The window's automatic first-focus lands on the first focusable view in the layout,
        // which is the clock-bar 信号源 chip; before any deliberate target is accepted that does
        // not count as the user's position, so move to the intended default instead.
        if (!initialFocusDone && cur == sourceChip) {
            cur = null;
        }
        // Only a focus inside the current home counts: right after showReady() the window may still
        // report the decor (or the removed loading view) as focused, which used to swallow the
        // very first default-focus request and left the cold-boot home with no visible focus.
        if (isInHome(cur) && cur.isAttachedToWindow()) {
            initialFocusDone = true;
            focusedPkg = cur.getTag() instanceof String ? (String) cur.getTag() : null;
            return;
        }
        View target = null;
        if (pendingFocusPkg != null && home != null) {
            target = home.findViewWithTag(pendingFocusPkg);
            pendingFocusPkg = null;
        }
        if (target == null && focusedPkg != null && home != null) {
            target = home.findViewWithTag(focusedPkg);
        }
        if (target == null) {
            target = defaultFocus;
        }
        if (target == null) {
            if (home != null) {
                home.requestFocus();
            }
            return;
        }
        final View retry = target;
        if (retry.requestFocus() && isInHome(getCurrentFocus())) {
            initialFocusDone = true;
            return;
        }
        // Not attached/measured in this frame: retry after the next layout and once more after
        // 150ms (covers a window that is still gaining focus during cold boot).
        Runnable again = new Runnable() {
            @Override
            public void run() {
                View f = getCurrentFocus();
                if (f != null && isInHome(f) && !(!initialFocusDone && f == sourceChip)) {
                    initialFocusDone = true;
                    return;
                }
                if (retry.requestFocus() && isInHome(getCurrentFocus())) {
                    initialFocusDone = true;
                }
            }
        };
        retry.post(again);
        retry.postDelayed(again, 150);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            int kc = event.getKeyCode();
            if (kc == KeyEvent.KEYCODE_VOLUME_UP || kc == KeyEvent.KEYCODE_VOLUME_DOWN) {
                adjustVolume(kc == KeyEvent.KEYCODE_VOLUME_UP ? 5 : -5);
                return true;
            }
            if (org.itv.ui.ItvKeys.handleMappedKey(this, event)) {
                return true;
            }
            int dir = direction(event.getKeyCode());
            if (dir != 0) {
                View cur = getCurrentFocus();
                if (cur == null) {
                    focusDefault();
                    return true;
                }
                View next = cur.focusSearch(dir);
                if (next == null || next == cur) {
                    return true; // boundary: stay, never wrap
                }
            }
        }
        return super.dispatchKeyEvent(event);
    }

    private static int direction(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_UP: return View.FOCUS_UP;
            case KeyEvent.KEYCODE_DPAD_DOWN: return View.FOCUS_DOWN;
            case KeyEvent.KEYCODE_DPAD_LEFT: return View.FOCUS_LEFT;
            case KeyEvent.KEYCODE_DPAD_RIGHT: return View.FOCUS_RIGHT;
            default: return 0;
        }
    }

    private void adjustVolume(int delta) {
        android.media.AudioManager am = (android.media.AudioManager) getSystemService(Context.AUDIO_SERVICE);
        int max = am == null ? 25 : am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC);
        int idx = am == null ? 5 : am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC);
        int cur = max > 0 ? Math.round(idx * 100f / max) : 20;
        int next = Math.max(0, Math.min(100, cur + delta));
        // Adjust in steps of 5 but keep 0..100; Osd shows 10 segments like the spec.
        Map<String, Object> args = new LinkedHashMap<String, Object>();
        args.put("percent", Long.valueOf(next));
        ItvRuntime.get().invoke(Capability.AUDIO_PASSTHROUGH, "set_volume", args);
        osd.showVolume(next);
    }

    /** Root back does nothing (FR-02). */
    @Override
    public void onBackPressed() {
        // intentionally empty
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            Itv.setupWindow(this);
            getWindow().getDecorView().post(new Runnable() {
                @Override
                public void run() {
                    focusDefault();
                }
            });
        }
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}