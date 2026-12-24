package org.itv.ui;

import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * On-screen display layer (FR-14): volume bar (480dp, 10 segments, 3s), source banner (3s),
 * toast-like cards in the top-right corner (at most 2 visible).
 */
public final class Osd {
    private final Context ctx;
    private final FrameLayout layer;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private View volumeView;
    private View sourceView;
    private final LinearLayout toastColumn;
    private Runnable hideVolume;
    private Runnable hideSource;

    private Osd(Activity a) {
        this.ctx = a;
        ViewGroup content = (ViewGroup) a.findViewById(android.R.id.content);
        layer = new FrameLayout(a);
        layer.setClickable(false);
        layer.setFocusable(false);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT);
        content.addView(layer, lp);
        toastColumn = new LinearLayout(a);
        toastColumn.setOrientation(LinearLayout.VERTICAL);
        toastColumn.setGravity(Gravity.RIGHT);
        FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.RIGHT);
        int margin = Itv.dp(a, 32);
        // 88dp top keeps toasts clear of the launcher clock bar (status + source chip sit above it).
        tlp.setMargins(margin, Itv.dp(a, 88), margin, margin);
        layer.addView(toastColumn, tlp);
    }

    public static Osd attach(Activity a) {
        return new Osd(a);
    }

    /** 480dp wide, 10 segments, auto-hide after 3 seconds. */
    public void showVolume(int percent) {
        removeView(volumeView);
        if (hideVolume != null) {
            handler.removeCallbacks(hideVolume);
        }
        int p = Math.max(0, Math.min(100, percent));
        LinearLayout panel = new LinearLayout(ctx);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(Itv.dp(ctx, 24), Itv.dp(ctx, 18), Itv.dp(ctx, 24), Itv.dp(ctx, 18));
        panel.setBackground(Itv.roundRect(Itv.COLOR_OVERLAY, 16, ctx));

        TextView label = Itv.text(ctx, "音量 " + p, Itv.SP_SUBTITLE, Itv.COLOR_TEXT, true);
        panel.addView(label, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        LinearLayout segs = new LinearLayout(ctx);
        segs.setOrientation(LinearLayout.HORIZONTAL);
        int lit = (p + 9) / 10;
        for (int i = 0; i < 10; i++) {
            View seg = new View(ctx);
            seg.setBackground(Itv.roundRect(i < lit ? Itv.COLOR_ACCENT : 0xFF33333D, 3, ctx));
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, Itv.dp(ctx, 10), 1f);
            if (i > 0) {
                slp.leftMargin = Itv.dp(ctx, 6);
            }
            segs.addView(seg, slp);
        }
        LinearLayout.LayoutParams segLp = new LinearLayout.LayoutParams(Itv.dp(ctx, 480 - 48), LinearLayout.LayoutParams.WRAP_CONTENT);
        segLp.topMargin = Itv.dp(ctx, 12);
        panel.addView(segs, segLp);

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                Itv.dp(ctx, 480), FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        lp.bottomMargin = Itv.dp(ctx, 48);
        layer.addView(panel, lp);
        volumeView = panel;
        hideVolume = new Runnable() {
            @Override
            public void run() {
                removeView(volumeView);
                volumeView = null;
            }
        };
        handler.postDelayed(hideVolume, 3000);
    }

    /** Source switch banner: black -> banner <=150ms, banner auto hides after 3s. */
    public void showSource(String sourceName) {
        removeView(sourceView);
        if (hideSource != null) {
            handler.removeCallbacks(hideSource);
        }
        TextView banner = Itv.text(ctx, "信号源 · " + (sourceName == null ? "" : sourceName), Itv.SP_SUBTITLE, Itv.COLOR_TEXT, true);
        banner.setPadding(Itv.dp(ctx, 28), Itv.dp(ctx, 16), Itv.dp(ctx, 28), Itv.dp(ctx, 16));
        banner.setBackground(Itv.roundRect(Itv.COLOR_OVERLAY, 12, ctx));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        lp.topMargin = Itv.dp(ctx, 32);
        layer.addView(banner, lp);
        sourceView = banner;
        hideSource = new Runnable() {
            @Override
            public void run() {
                removeView(sourceView);
                sourceView = null;
            }
        };
        handler.postDelayed(hideSource, 3000);
    }

    /** Top-right notice card; keeps at most two. */
    public void toast(String message) {
        while (toastColumn.getChildCount() >= 2) {
            toastColumn.removeViewAt(toastColumn.getChildCount() - 1);
        }
        TextView card = Itv.text(ctx, message, Itv.SP_BODY, Itv.COLOR_TEXT, false);
        card.setPadding(Itv.dp(ctx, 18), Itv.dp(ctx, 12), Itv.dp(ctx, 18), Itv.dp(ctx, 12));
        card.setBackground(Itv.roundRect(Itv.COLOR_OVERLAY, 12, ctx));
        card.setMaxWidth(Itv.dp(ctx, 360));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = Itv.dp(ctx, 8);
        toastColumn.addView(card, lp);
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (card.getParent() == toastColumn) {
                    toastColumn.removeView(card);
                }
            }
        }, 3000);
    }

    private void removeView(View v) {
        if (v != null && v.getParent() == layer) {
            layer.removeView(v);
        }
    }
}