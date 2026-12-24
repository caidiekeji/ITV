package org.itv.legacy.launcher;

import android.app.Activity;
import android.content.Context;
import android.media.tv.TvContract;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.media.tv.TvView;
import android.os.Bundle;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.itv.legacy.common.LegacyUi;

import java.util.List;

/**
 * TvView source picker (API 21+ only). Loaded reflectively from Launcher4Activity so API 14-20
 * devices never resolve the API 21 classes.
 */
public final class LegacySource21 {
    private LegacySource21() {
    }

    public static void open(final Activity activity) {
        final TvInputManager tm = (TvInputManager) activity.getSystemService(Context.TV_INPUT_SERVICE);
        if (tm == null) {
            final android.widget.Toast t = android.widget.Toast.makeText(activity,
                    "此设备未提供电视输入服务（TIF）", android.widget.Toast.LENGTH_LONG);
            t.show();
            return;
        }
        final List<TvInputInfo> inputs = tm.getTvInputList();
        final FrameLayout root = new FrameLayout(activity);
        root.setBackgroundColor(0xFF000000);
        activity.setContentView(root);
        if (inputs == null || inputs.isEmpty()) {
            LinearLayout col = new LinearLayout(activity);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setPadding(LegacyUi.dp(activity, 32), LegacyUi.dp(activity, 32),
                    LegacyUi.dp(activity, 32), LegacyUi.dp(activity, 32));
            col.addView(LegacyUi.text(activity, "未发现可用的信号源", 24, LegacyUi.TEXT, true));
            col.addView(LegacyUi.note(activity, "硬件不支持的输入源不会显示。按返回键回到桌面。", LegacyUi.TEXT2));
            root.addView(col);
            return;
        }
        LinearLayout col = new LinearLayout(activity);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(LegacyUi.dp(activity, 32), LegacyUi.dp(activity, 32),
                LegacyUi.dp(activity, 32), LegacyUi.dp(activity, 32));
        col.addView(LegacyUi.title(activity, "选择信号源"));
        TextView first = null;
        for (final TvInputInfo info : inputs) {
            final String id = info.getId();
            final String label = String.valueOf(info.loadLabel(activity));
            TextView row = LegacyUi.text(activity, label, 20, LegacyUi.TEXT, false);
            row.setPadding(LegacyUi.dp(activity, 20), LegacyUi.dp(activity, 14),
                    LegacyUi.dp(activity, 20), LegacyUi.dp(activity, 14));
            row.setBackground(LegacyUi.bg(LegacyUi.CARD, 10, activity));
            row.setFocusable(true);
            row.setFocusableInTouchMode(false);
            row.setClickable(true);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    tune(activity, root, id, label);
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = LegacyUi.dp(activity, 10);
            col.addView(row, lp);
            if (first == null) {
                first = row;
            }
        }
        root.addView(col);
        if (first != null) {
            first.requestFocus();
        }
    }

    private static void tune(final Activity activity, FrameLayout root, String inputId, String label) {
        root.removeAllViews();
        try {
            TvView tv = new TvView(activity);
            root.addView(tv, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
            tv.setCallback(new TvView.TvInputCallback() {
                @Override
                public void onConnectionFailed(String id) {
                    showNoSignal(activity, root, label);
                }
            });
            tv.tune(inputId, TvContract.buildChannelUriForPassthroughInput(inputId));
            android.widget.Toast.makeText(activity, "信号源：" + label, android.widget.Toast.LENGTH_SHORT).show();
        } catch (Throwable t) {
            showNoSignal(activity, root, label);
        }
    }

    private static void showNoSignal(Activity activity, FrameLayout root, String label) {
        root.removeAllViews();
        LinearLayout col = new LinearLayout(activity);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(LegacyUi.dp(activity, 32), LegacyUi.dp(activity, 32),
                LegacyUi.dp(activity, 32), LegacyUi.dp(activity, 32));
        col.addView(LegacyUi.text(activity, "无信号", 28, LegacyUi.TEXT, true));
        col.addView(LegacyUi.note(activity, "信号源：" + label + " · 按返回键回到桌面", LegacyUi.TEXT2));
        root.addView(col);
    }
}