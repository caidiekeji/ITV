package org.itv.legacy.diag;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.Toast;

import org.itv.legacy.common.LegacyDiag;
import org.itv.legacy.common.LegacyUi;

import java.io.File;

/** ITVDiagLegacy (FR-20, API 14+): probe snapshot + zip export with hashed identifiers. */
public final class DiagLegacyActivity extends Activity {
    private LinearLayout col;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LegacyUi.setupWindow(getWindow());
        col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(LegacyUi.title(this, "ITV 诊断 4"));
        col.addView(LegacyUi.note(this, LegacyDiag.probeJson(this), LegacyUi.TEXT2));
        col.addView(LegacyUi.note(this, LegacyDiag.deviceInfo(this), LegacyUi.TEXT2));
        LinearLayout export = LegacyUi.row(this, "导出诊断包", "zip", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                export();
            }
        });
        col.addView(export);
        setContentView(LegacyUi.page(this, col));
        export.requestFocus();
    }

    private void export() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                long start = System.nanoTime();
                try {
                    final File f = LegacyDiag.exportZip(DiagLegacyActivity.this);
                    final long ms = (System.nanoTime() - start) / 1000000L;
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            Toast.makeText(DiagLegacyActivity.this,
                                    "已导出 " + f.getName() + "（" + ms + " ms）", Toast.LENGTH_LONG).show();
                        }
                    });
                } catch (final Throwable t) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            Toast.makeText(DiagLegacyActivity.this,
                                    "导出失败：" + t.getClass().getSimpleName(), Toast.LENGTH_LONG).show();
                        }
                    });
                }
            }
        }).start();
    }
}