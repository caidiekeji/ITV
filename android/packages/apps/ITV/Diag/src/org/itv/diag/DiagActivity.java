package org.itv.diag;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Choreographer;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import org.itv.capability.Probe;
import org.itv.capability.TierCalculator;
import org.itv.capability.android.ItvRuntime;
import org.itv.ui.Itv;
import org.itv.ui.Osd;
import org.itv.ui.SettingRow;
import org.itv.ui.StateView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Diagnostics UI (FR-21): probe summary, frame-time P50/P95, zip export <=3s, sanitized. */
public final class DiagActivity extends Activity {
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private LinearLayout col;
    private Osd osd;
    private long p50 = -1;
    private long p95 = -1;
    private int frameCount = 0;
    private String exportLine = "尚未导出";
    private boolean showingJson;
    private boolean initialFocusDone;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ItvRuntime.init(this);
        Itv.setupWindow(this);
        ItvRuntime.get().attach(this);
        ScrollView sv = new ScrollView(this);
        Itv.ambient(sv);
        col = SettingRow.container(this);
        col.setPadding(Itv.dp(this, 48), Itv.dp(this, 28), Itv.dp(this, 48), Itv.dp(this, 36));
        sv.addView(col, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        setContentView(sv);
        Itv.applyOverscan(this, sv);
        osd = Osd.attach(this);
        render();
        sampleFrames();
    }

    private void sampleFrames() {
        final List<Long> deltas = new ArrayList<Long>();
        final long[] last = {0};
        ui.postDelayed(new Runnable() {
            @Override
            public void run() {
                finishSample(deltas);
            }
        }, 1600);
        Choreographer.getInstance().postFrameCallback(new Choreographer.FrameCallback() {
            @Override
            public void doFrame(long frameTimeNanos) {
                if (last[0] != 0) {
                    deltas.add(Long.valueOf((frameTimeNanos - last[0]) / 1000000L));
                }
                last[0] = frameTimeNanos;
                if (deltas.size() < 30) {
                    Choreographer.getInstance().postFrameCallback(this);
                } else {
                    finishSample(deltas);
                }
            }
        });
    }

    private boolean sampleDone;

    private void finishSample(List<Long> deltas) {
        if (sampleDone) {
            return;
        }
        sampleDone = true;
        if (deltas.isEmpty()) {
            p50 = 0;
            p95 = 0;
            frameCount = 0;
        } else {
            List<Long> sorted = new ArrayList<Long>(deltas);
            Collections.sort(sorted);
            p50 = sorted.get((int) Math.floor((sorted.size() - 1) * 0.50));
            p95 = sorted.get((int) Math.floor((sorted.size() - 1) * 0.95));
            frameCount = sorted.size();
        }
        render();
    }

    private void render() {
        col.removeAllViews();
        Probe p = ItvRuntime.get().probe();
        if (showingJson) {
            col.addView(Itv.text(this, "itv_probe.json", Itv.SP_TITLE, Itv.COLOR_TEXT, true));
            android.widget.TextView body = Itv.text(this, prettyProbe(p), Itv.SP_BODY, Itv.COLOR_TEXT2, false);
            body.setTextIsSelectable(true);
            SettingRow.addSpaced(col, body, 14);
            SettingRow back = new SettingRow(this, "返回", "");
            back.fullWidth();
            back.setValue("");
            back.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    showingJson = false;
                    render();
                }
            });
            SettingRow.addSpaced(col, back, 10);
            back.requestFocus();
            return;
        }

        col.addView(Itv.titleRow(this, "pulse", "诊断"));
        SettingRow.addSpaced(col, Itv.spacer(this, 10), 0);
        addRow("设备", p.socVendor() + " · " + p.socModel() + " · Android " + p.androidRelease()
                + " (API " + p.api() + ")", "Tier T" + TierCalculator.tier(p) + " · 内核 " + p.kernel(), null);
        addRow("解码能力", "h264=" + p.decoder("h264") + " hevc=" + p.decoder("hevc")
                + " av1=" + p.decoder("av1") + " 4k60=" + p.decoder("max_4k60"), "", null);
        addRow("显示", "模式 " + p.displayModes() + " · HDR " + p.hdrModes(), "", null);
        addRow("输入", "TIF=" + p.tif() + " · CEC=" + p.cec() + " · HDMI 口 " + p.hdmiPorts(), "", null);
        addRow("帧耗时采样", "P50 / P95（最近 " + frameCount + " 帧）",
                p50 < 0 ? "采样中…" : (p50 + " ms / " + p95 + " ms"), null);
        addRow("最近导出", "脱敏：MAC/序列号/Android ID 仅保留哈希前 8 位", exportLine, null);

        SettingRow export = addRow("download", "导出诊断包", "zip 目标 ≤3 秒：probe + 日志 + 性能", "", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                doExport();
            }
        });
        if (!initialFocusDone) {
            initialFocusDone = true;
            export.requestFocus();
        }
        addRow("inbox", "查看 itv_probe.json", "完整能力快照（提交 issue 时附上）", "", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showingJson = true;
                render();
            }
        });
        addRow("重新采样帧耗时", "约 0.5 秒", "", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                sampleDone = false;
                p50 = -1;
                render();
                sampleFrames();
            }
        });
    }

    private SettingRow addRow(String title, String subtitle, String value, View.OnClickListener click) {
        return addRow(null, title, subtitle, value, click);
    }

    private SettingRow addRow(String icon, String title, String subtitle, String value, View.OnClickListener click) {
        SettingRow row = new SettingRow(this, icon, title, subtitle);
        row.fullWidth();
        row.setValue(value);
        if (click != null) {
            row.setOnClickListener(click);
        }
        SettingRow.addSpaced(col, row, 10);
        return row;
    }

    private static String prettyProbe(Probe p) {
        String json = p.toJson();
        StringBuilder sb = new StringBuilder();
        int depth = 0;
        boolean inStr = false;
        for (int i = 0; i < json.length(); i++) {
            char c = json.charAt(i);
            if (c == '"' && (i == 0 || json.charAt(i - 1) != '\\')) {
                inStr = !inStr;
            }
            if (!inStr && (c == '{' || c == '[')) {
                depth++;
                sb.append(c).append('\n');
                for (int k = 0; k < depth; k++) {
                    sb.append("  ");
                }
            } else if (!inStr && (c == '}' || c == ']')) {
                depth--;
                sb.append('\n');
                for (int k = 0; k < depth; k++) {
                    sb.append("  ");
                }
                sb.append(c);
            } else if (!inStr && c == ',') {
                sb.append(",\n");
                for (int k = 0; k < depth; k++) {
                    sb.append("  ");
                }
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private void doExport() {
        io.execute(new Runnable() {
            @Override
            public void run() {
                final DiagExporter.Result r = DiagExporter.export(DiagActivity.this, p50, p95, frameCount);
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (r.error != null) {
                            exportLine = "导出失败：" + r.error;
                        } else {
                            exportLine = r.file.getAbsolutePath() + "（" + r.file.length() / 1024 + " KB，" + r.durationMs + " ms）";
                            osd.toast("已导出：" + r.file.getAbsolutePath());
                        }
                        render();
                    }
                });
            }
        });
    }

    @Override
    protected void onDestroy() {
        io.shutdownNow();
        super.onDestroy();
    }
}