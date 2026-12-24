package org.itv.legacy.maintainer;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.Toast;

import org.itv.legacy.common.LegacyDiag;
import org.itv.legacy.common.LegacyUi;

import java.io.File;

/** ITVMaintainerLegacy (FR-20, API 14+): status, self-check, log export. */
public final class MaintainerLegacyActivity extends Activity {
    private LinearLayout col;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LegacyUi.setupWindow(getWindow());
        col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(LegacyUi.title(this, "ITV 维护 4"));
        col.addView(LegacyUi.note(this,
                "Android 4.x 受系统限制：Recovery 回滚与自动拉起需刷机解锁/系统签名；本页提供状态、自检与日志导出。",
                LegacyUi.TEXT2));
        addRow("系统版本", android.os.Build.VERSION.RELEASE + " (API " + android.os.Build.VERSION.SDK_INT + ")", null);
        addRow("机型", android.os.Build.MODEL, null);
        addRow("升级通道", "应用自升级（不碰系统）", null);
        LinearLayout check = addRow("运行自检", "执行", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                runCheck();
            }
        });
        LinearLayout export = addRow("导出日志", "zip", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                export();
            }
        });
        setContentView(LegacyUi.page(this, col));
        check.requestFocus();
    }

    private LinearLayout addRow(String title, String value, View.OnClickListener click) {
        LinearLayout r = LegacyUi.row(this, title, value, click);
        col.addView(r);
        return r;
    }

    private void runCheck() {
        int ok = 0;
        int total = 3;
        try {
            if (getFilesDir().canWrite()) {
                ok++;
            }
            if (LegacyDiag.probeJson(this).contains("api")) {
                ok++;
            }
            if (LegacyDiag.hash8("probe").length() == 8) {
                ok++;
            }
        } catch (Throwable ignored) {
            // counted as failure
        }
        Toast.makeText(this, "自检 " + ok + "/" + total + " 通过", Toast.LENGTH_SHORT).show();
    }

    private void export() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    final File f = LegacyDiag.exportZip(MaintainerLegacyActivity.this);
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            Toast.makeText(MaintainerLegacyActivity.this,
                                    "已导出 " + f.getAbsolutePath(), Toast.LENGTH_LONG).show();
                        }
                    });
                } catch (final Throwable t) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            Toast.makeText(MaintainerLegacyActivity.this,
                                    "导出失败：" + t.getClass().getSimpleName(), Toast.LENGTH_LONG).show();
                        }
                    });
                }
            }
        }).start();
    }
}