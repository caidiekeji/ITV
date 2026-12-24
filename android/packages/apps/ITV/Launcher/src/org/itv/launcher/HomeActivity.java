package org.itv.launcher;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.itv.capability.Capability;
import org.itv.capability.DegradationMatrix;
import org.itv.capability.android.ItvRuntime;
import org.itv.ui.AppIconView;
import org.itv.ui.CardBanner;
import org.itv.ui.CardPoster;
import org.itv.ui.FocusFrame;
import org.itv.ui.IconView;
import org.itv.ui.Itv;
import org.itv.ui.Osd;
import org.itv.ui.PathIcons;
import org.itv.ui.RowList;
import org.itv.ui.StateView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * ITV Launcher (FR-02): clock bar + at most one banner + poster row (130x195dp) + app row (88dp).
 * Tier T3/T4 use the compact 4-column icon grid with no banner/poster row.
 * Focus is never lost: root key dispatch re-focuses a default item whenever nothing is focused.
 */
public final class HomeActivity extends Activity {
    private static final int POSTER_LIMIT = 6;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private StateView state;
    private LinearLayout home;
    private Osd osd;
    private View defaultFocus;
    private TextView timeView;
    private TextView dateView;
    private TextView netView;
    private IconView netIcon;
    private List<AppRepository.Entry> apps;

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
        root.setBackgroundColor(Itv.COLOR_BG);
        state = new StateView(this);
        root.addView(state, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        setContentView(root);
        Itv.applyOverscan(this, root);
        osd = Osd.attach(this);

        applyFirstBootVolume();
        state.showLoading("正在准备桌面");
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                load();
            }
        }, 60);
    }

    private void applyFirstBootVolume() {
        if (!ItvRuntime.get().prefs().contains(ItvRuntime.KEY_VOLUME)) {
            Map<String, Object> args = new LinkedHashMap<String, Object>();
            args.put("percent", Long.valueOf(20));
            ItvRuntime.get().invoke(Capability.AUDIO_PASSTHROUGH, "set_volume", args);
        }
    }

    private void load() {
        try {
            apps = AppRepository.load(this);
            if (apps.isEmpty()) {
                state.showEmpty("没有可显示的应用", "安装应用后回到桌面即可看到");
                return;
            }
            buildHome();
            if (DegradationMatrix.compactHome(ItvRuntime.get().probe())) {
                state.showReady(home);
            } else {
                // T1/T2: banner + poster row (130x195dp) + app row (88dp) exceeds the 486dp usable
                // height at 1080p@320dpi with 5% overscan, so the 3 rows live in a vertical scroller;
                // D-pad focus scrolling keeps the focused row visible and nothing gets clipped.
                ScrollView scroll = new ScrollView(this);
                scroll.setVerticalScrollBarEnabled(false);
                scroll.addView(home, new ScrollView.LayoutParams(
                        ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));
                state.showReady(scroll);
            }
            handler.post(new Runnable() {
                @Override
                public void run() {
                    focusDefault();
                }
            });
        } catch (Throwable t) {
            state.showError("桌面加载失败：" + t.getClass().getSimpleName(), "重试", new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    state.showLoading("正在准备桌面");
                    load();
                }
            });
        }
    }

    private void buildHome() {
        Context c = this;
        boolean compact = DegradationMatrix.compactHome(ItvRuntime.get().probe());
        home = new LinearLayout(this);
        home.setOrientation(LinearLayout.VERTICAL);
        home.setPadding(Itv.dp(this, 24), Itv.dp(this, 12), Itv.dp(this, 24), Itv.dp(this, 12));

        home.addView(buildClockBar());

        if (!compact) {
            LinearLayout.LayoutParams bannerLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, Itv.dp(this, 140));
            bannerLp.topMargin = Itv.dp(this, 12);
            home.addView(buildBanner(), bannerLp);

            RowList posters = new RowList(this, "推荐");
            int count = Math.min(POSTER_LIMIT, apps.size());
            for (int i = 0; i < count; i++) {
                final AppRepository.Entry e = apps.get(i);
                CardPoster p = new CardPoster(this, e.label, "应用", Itv.tileColor(e.pkg));
                p.setFocusable(true);
                p.setClickable(true);
                p.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        launch(e);
                    }
                });
                posters.addItem(p, CardPoster.WIDTH_DP, CardPoster.HEIGHT_DP, 14);
            }
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            plp.topMargin = Itv.dp(this, 14);
            home.addView(posters, plp);

            RowList appRow = new RowList(this, "应用");
            for (final AppRepository.Entry e : apps) {
                AppIconView icon = new AppIconView(this, e.label, e.icon, Itv.tileColor(e.pkg));
                icon.setClickable(true);
                icon.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        launch(e);
                    }
                });
                View item = appRow.addItem(icon, 112, -1, 8);
                if (defaultFocus == null) {
                    defaultFocus = item;
                }
            }
            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            alp.topMargin = Itv.dp(this, 12);
            home.addView(appRow, alp);
        } else {
            // T3/T4 compact: 4-column grid, single-line big icons, no banner, no video card.
            ScrollView sv = new ScrollView(this);
            sv.setVerticalScrollBarEnabled(false);
            LinearLayout grid = new LinearLayout(this);
            grid.setOrientation(LinearLayout.VERTICAL);
            LinearLayout row = null;
            for (int i = 0; i < apps.size(); i++) {
                if (i % 4 == 0) {
                    row = new LinearLayout(this);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    grid.addView(row, new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
                }
                final AppRepository.Entry e = apps.get(i);
                AppIconView icon = new AppIconView(this, e.label, e.icon, Itv.tileColor(e.pkg));
                icon.setClickable(true);
                icon.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        launch(e);
                    }
                });
                FocusFrame ff = FocusFrame.wrap(this, icon);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
                lp.topMargin = Itv.dp(this, 10);
                lp.bottomMargin = Itv.dp(this, 6);
                row.addView(ff, lp);
                if (defaultFocus == null) {
                    defaultFocus = icon;
                }
            }
            LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            glp.topMargin = Itv.dp(this, 14);
            sv.addView(grid, glp);
            home.addView(sv, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        }
    }

    private View buildClockBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout clockCol = new LinearLayout(this);
        clockCol.setOrientation(LinearLayout.HORIZONTAL);
        clockCol.setGravity(Gravity.CENTER_VERTICAL | Gravity.LEFT);

        timeView = Itv.text(this, "", Itv.SP_TITLE, Itv.COLOR_TEXT, true);
        clockCol.addView(timeView);

        dateView = Itv.text(this, "", Itv.SP_BODY, Itv.COLOR_TEXT2, false);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        dlp.leftMargin = Itv.dp(this, 14);
        clockCol.addView(dateView, dlp);
        bar.addView(clockCol, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        // Network status: path icon + short label, right-aligned before the source chip.
        LinearLayout netBox = new LinearLayout(this);
        netBox.setOrientation(LinearLayout.HORIZONTAL);
        netBox.setGravity(Gravity.CENTER_VERTICAL);
        netIcon = PathIcons.view(this, "network", 16, Itv.COLOR_TEXT2);
        netBox.addView(netIcon);
        netView = Itv.text(this, "", Itv.SP_BODY, Itv.COLOR_TEXT2, false);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        nlp.leftMargin = Itv.dp(this, 6);
        netBox.addView(netView, nlp);
        LinearLayout.LayoutParams nblp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        nblp.rightMargin = Itv.dp(this, 16);
        bar.addView(netBox, nblp);

        // Source switch entry: focusing it costs one D-pad move, OK opens the source list.
        final LinearLayout sourceChip = new LinearLayout(this);
        sourceChip.setOrientation(LinearLayout.HORIZONTAL);
        sourceChip.setGravity(Gravity.CENTER_VERTICAL);
        sourceChip.setPadding(Itv.dp(this, 16), Itv.dp(this, 8), Itv.dp(this, 14), Itv.dp(this, 8));
        sourceChip.setBackground(Itv.roundRect(Itv.COLOR_CARD, 8, this));
        IconView sourceIcon = PathIcons.view(this, "source", 18, Itv.COLOR_TEXT);
        sourceChip.addView(sourceIcon);
        TextView sourceLabel = Itv.text(this, "信号源", Itv.SP_BODY, Itv.COLOR_TEXT, true);
        LinearLayout.LayoutParams sllp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        sllp.leftMargin = Itv.dp(this, 8);
        sourceChip.addView(sourceLabel, sllp);
        sourceChip.setFocusable(true);
        sourceChip.setFocusableInTouchMode(false);
        sourceChip.setClickable(true);
        sourceChip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(HomeActivity.this, SourceActivity.class));
            }
        });
        FocusFrame chipFrame = FocusFrame.wrap(this, sourceChip);
        sourceChip.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                v.setBackground(Itv.roundRect(hasFocus ? Itv.COLOR_OVERLAY : Itv.COLOR_CARD, 8, HomeActivity.this));
            }
        });
        if (defaultFocus == null) {
            defaultFocus = sourceChip;
        }
        bar.addView(chipFrame, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        updateClock();
        handler.removeCallbacks(clockTick);
        handler.postDelayed(clockTick, 30000);
        return bar;
    }

    private View buildBanner() {
        CardBanner banner = new CardBanner(this,
                "应用库", "共 " + apps.size() + " 个应用 · 按 OK 查看全部", "ITV · 应用", 0xFF1B2A4A, 0xFF16161C);
        banner.setClickable(true);
        banner.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(HomeActivity.this, AppsActivity.class));
            }
        });
        FocusFrame frame = FocusFrame.wrap(this, banner);
        frame.setLayoutParams(new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        banner.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                // FocusFrame draws the white outline; banner keeps its gradient.
            }
        });
        return frame;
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
            netView.setTextColor(online ? Itv.COLOR_TEXT2 : Itv.COLOR_ERROR);
            if (netIcon != null) {
                netIcon.setIcon(online ? "network" : "wifi-off");
                netIcon.setColor(online ? Itv.COLOR_TEXT2 : Itv.COLOR_ERROR);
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
            startActivity(AppRepository.launchIntent(e));
        } catch (Throwable t) {
            osd.toast("无法启动 " + e.label);
        }
    }

    private void focusDefault() {
        View cur = getCurrentFocus();
        if (cur != null && cur.isAttachedToWindow()) {
            return;
        }
        if (defaultFocus != null && defaultFocus.isAttachedToWindow()) {
            defaultFocus.requestFocus();
        } else if (home != null) {
            home.requestFocus();
        }
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            int kc = event.getKeyCode();
            if (kc == KeyEvent.KEYCODE_VOLUME_UP || kc == KeyEvent.KEYCODE_VOLUME_DOWN) {
                adjustVolume(kc == KeyEvent.KEYCODE_VOLUME_UP ? 5 : -5);
                return true;
            }
            String action = ItvRuntime.get().keymap().get(Integer.valueOf(kc));
            if ("source".equals(action)) {
                startActivity(new Intent(HomeActivity.this, SourceActivity.class));
                return true;
            }
            if ("apps".equals(action)) {
                startActivity(new Intent(HomeActivity.this, AppsActivity.class));
                return true;
            }
            if ("settings".equals(action)) {
                Intent s = new Intent(Intent.ACTION_MAIN);
                s.addCategory(Intent.CATEGORY_LAUNCHER);
                s.setClassName("org.itv.settings", "org.itv.settings.SettingsActivity");
                try {
                    startActivity(s);
                } catch (Throwable ignored) {
                    // ITVSettings not installed on this device
                }
                return true;
            }
            int dir = direction(kc);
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
        int cur = ItvRuntime.get().prefs().getInt(ItvRuntime.KEY_VOLUME, 20);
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