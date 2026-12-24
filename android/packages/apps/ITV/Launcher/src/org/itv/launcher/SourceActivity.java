package org.itv.launcher;

import android.app.Activity;
import android.content.Context;
import android.media.tv.TvContract;
import android.media.tv.TvInputManager;
import android.media.tv.TvView;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.itv.capability.Capability;
import org.itv.capability.Result;
import org.itv.capability.android.ItvRuntime;
import org.itv.ui.Itv;
import org.itv.ui.NoSignalView;
import org.itv.ui.Osd;
import org.itv.ui.StateView;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Input source switching (FR-03): lists TIF inputs exposed by the hardware, tunes via TvView,
 * shows a no-signal page instead of a silent black screen, and blanks after 5 minutes idle.
 */
public final class SourceActivity extends Activity {
    private static final long SCREENSAVER_MS = 5 * 60 * 1000L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private FrameLayout root;
    private Osd osd;
    private TvView tvView;
    private NoSignalView noSignal;
    private String currentLabel = "";
    private final Runnable blank = new Runnable() {
        @Override
        public void run() {
            if (root != null) {
                root.setBackgroundColor(0xFF000000);
                if (tvView != null) {
                    tvView.setVisibility(View.INVISIBLE);
                }
                if (noSignal != null) {
                    noSignal.setVisibility(View.INVISIBLE);
                }
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ItvRuntime.init(this);
        Itv.setupWindow(this);
        ItvRuntime.get().attach(this);
        root = new FrameLayout(this);
        root.setBackgroundColor(0xFF000000);
        setContentView(root);
        osd = Osd.attach(this);
        showInputList();
    }

    private void showInputList() {
        final Result r = ItvRuntime.get().invoke(Capability.INPUT_SOURCE, "list", null);
        final List<Map<String, Object>> inputs = parseInputs(r);
        StateView state = new StateView(this);
        root.removeAllViews();
        root.addView(state, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        if (!r.isOk() || inputs.isEmpty()) {
            state.showEmpty("未发现可用的信号源",
                    "当前设备未提供电视输入服务（TIF）。应用覆盖通道下属预期行为，硬件不支持的输入源不会显示。");
            return;
        }

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setClipChildren(false);
        col.setPadding(Itv.dp(this, 48), Itv.dp(this, 36), Itv.dp(this, 48), Itv.dp(this, 36));
        TextView title = Itv.text(this, "选择信号源", Itv.SP_TITLE, Itv.COLOR_TEXT, true);
        col.addView(title);
        final List<TextView> rows = new ArrayList<TextView>();
        for (int i = 0; i < inputs.size(); i++) {
            final String id = String.valueOf(inputs.get(i).get("id"));
            final String label = String.valueOf(inputs.get(i).get("label"));
            TextView row = Itv.text(this, label, Itv.SP_SUBTITLE, Itv.COLOR_TEXT, false);
            row.setFocusable(true);
            row.setFocusableInTouchMode(false);
            row.setPadding(Itv.dp(this, 24), Itv.dp(this, 16), Itv.dp(this, 24), Itv.dp(this, 16));
            row.setBackground(Itv.roundRect(Itv.COLOR_CARD, 12, this));
            row.setOnFocusChangeListener(new View.OnFocusChangeListener() {
                @Override
                public void onFocusChange(View v, boolean hasFocus) {
                    v.setBackground(Itv.roundRect(hasFocus ? Itv.blend(Itv.COLOR_CARD, Itv.COLOR_ACCENT, 0.4f)
                            : Itv.COLOR_CARD, 12, v.getContext()));
                    Itv.focusScale(v, hasFocus, Itv.FOCUS_SCALE_ROW);
                }
            });
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    tune(id, label);
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.topMargin = Itv.dp(this, 14);
            col.addView(row, lp);
            rows.add(row);
        }
        state.showReady(col);
        if (!rows.isEmpty()) {
            rows.get(0).requestFocus();
        }
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> parseInputs(Result r) {
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        Object raw = r.data.get("inputs");
        if (raw instanceof List) {
            for (Object o : (List<Object>) raw) {
                if (o instanceof Map) {
                    out.add((Map<String, Object>) o);
                }
            }
        }
        return out;
    }

    private void tune(String inputId, String label) {
        currentLabel = label;
        // Black immediately (<=150ms): swap the list for the player surface first.
        root.removeAllViews();
        root.setBackgroundColor(0xFF000000);
        try {
            tvView = new TvView(this);
            root.addView(tvView, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
            tvView.setCallback(new TvView.TvInputCallback() {
                @Override
                public void onConnectionFailed(String inputId) {
                    showNoSignal();
                }

                @Override
                public void onVideoAvailable(String inputId) {
                    hideNoSignalAndBlank();
                }

                @Override
                public void onVideoUnavailable(String inputId, int reason) {
                    showNoSignal();
                }
            });
            tvView.tune(inputId, TvContract.buildChannelUriForPassthroughInput(inputId));
            osd.showSource(label);
        } catch (Throwable t) {
            showNoSignal();
        }
        scheduleBlank();
    }

    private void showNoSignal() {
        handler.removeCallbacks(blank);
        if (noSignal == null) {
            noSignal = new NoSignalView(this);
            root.addView(noSignal, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        }
        noSignal.setSourceName(currentLabel);
        noSignal.setVisibility(View.VISIBLE);
        noSignal.bringToFront();
        scheduleBlank();
    }

    private void hideNoSignalAndBlank() {
        if (noSignal != null) {
            noSignal.setVisibility(View.GONE);
        }
        if (tvView != null) {
            tvView.setVisibility(View.VISIBLE);
        }
        scheduleBlank();
    }

    private void scheduleBlank() {
        handler.removeCallbacks(blank);
        handler.postDelayed(blank, SCREENSAVER_MS);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            // Any key wakes the screen saver.
            if (tvView != null && noSignal != null) {
                root.setBackgroundColor(0xFF000000);
                noSignal.setVisibility(View.VISIBLE);
                scheduleBlank();
            }
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (tvView != null) {
            try {
                tvView.reset();
            } catch (Throwable ignored) {
                // surface already gone
            }
        }
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}