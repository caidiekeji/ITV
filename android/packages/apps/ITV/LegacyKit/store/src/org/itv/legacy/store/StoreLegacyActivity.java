package org.itv.legacy.store;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Toast;

import org.itv.legacy.common.LegacyCatalog;
import org.itv.legacy.common.LegacyUi;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.List;

/**
 * ITVStoreLegacy (FR-20, API 14+): catalog + HTTPS download + SHA-256 check + system install
 * confirmation. Silent install and direct file-URI install on Android 7+ are labelled as restricted.
 */
public final class StoreLegacyActivity extends Activity {
    private LinearLayout col;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LegacyUi.setupWindow(getWindow());
        col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(LegacyUi.title(this, "ITV 商店 4"));
        col.addView(LegacyUi.note(this, "仅显示已签名校验且与当前系统兼容的应用；安装前校验 SHA-256。",
                LegacyUi.TEXT2));
        setContentView(LegacyUi.page(this, col));
        loadCatalog();
    }

    private void loadCatalog() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    final List<LegacyCatalog.App> apps = LegacyCatalog.load(StoreLegacyActivity.this);
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            render(apps);
                        }
                    });
                } catch (final Throwable t) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            col.addView(LegacyUi.note(StoreLegacyActivity.this,
                                    "目录校验失败：" + t.getClass().getSimpleName(), LegacyUi.ERROR));
                        }
                    });
                }
            }
        }).start();
    }

    private void render(List<LegacyCatalog.App> apps) {
        if (apps.isEmpty()) {
            col.addView(LegacyUi.note(this, "商店暂无可用应用", LegacyUi.TEXT2));
            return;
        }
        for (final LegacyCatalog.App a : apps) {
            LinearLayout row = LegacyUi.row(this, a.name + " · v" + a.versionName, "安装", new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    downloadAndInstall(a);
                }
            });
            col.addView(row);
        }
    }

    private void downloadAndInstall(final LegacyCatalog.App a) {
        if (Build.VERSION.SDK_INT >= 24) {
            Toast.makeText(this, "Android 7.0+ 请使用新版 ITV 商店（需 Android 5.0+）", Toast.LENGTH_LONG).show();
            return;
        }
        Toast.makeText(this, "开始下载 " + a.name, Toast.LENGTH_SHORT).show();
        new Thread(new Runnable() {
            @Override
            public void run() {
                String err = null;
                File out = null;
                try {
                    URL url = new URL(a.url);
                    if (!"https".equalsIgnoreCase(url.getProtocol())) {
                        throw new SecurityException("仅允许 HTTPS");
                    }
                    HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                    conn.setConnectTimeout(15000);
                    conn.setReadTimeout(30000);
                    conn.setInstanceFollowRedirects(true);
                    if (conn.getResponseCode() != 200) {
                        throw new java.io.IOException("HTTP " + conn.getResponseCode());
                    }
                    File dir = new File(Environment.getExternalStorageDirectory(), "Download/itv_store");
                    if (!dir.exists()) {
                        dir.mkdirs();
                    }
                    out = new File(dir, a.pkg + "-" + a.versionCode + ".apk");
                    InputStream in = conn.getInputStream();
                    FileOutputStream fo = new FileOutputStream(out);
                    MessageDigest md = MessageDigest.getInstance("SHA-256");
                    byte[] buf = new byte[65536];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        fo.write(buf, 0, n);
                        md.update(buf, 0, n);
                    }
                    fo.close();
                    in.close();
                    conn.disconnect();
                    StringBuilder hex = new StringBuilder();
                    for (byte b : md.digest()) {
                        hex.append(String.format("%02x", b & 0xff));
                    }
                    if (!a.sha256.equalsIgnoreCase(hex.toString())) {
                        out.delete();
                        throw new SecurityException("SHA-256 校验失败，已删除下载包");
                    }
                } catch (Throwable t) {
                    if (out != null) {
                        out.delete();
                    }
                    err = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
                }
                final String e = err;
                final File apk = out;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (e != null) {
                            Toast.makeText(StoreLegacyActivity.this, "安装失败：" + e, Toast.LENGTH_LONG).show();
                            return;
                        }
                        Intent i = new Intent(Intent.ACTION_VIEW);
                        i.setDataAndType(Uri.fromFile(apk), "application/vnd.android.package-archive");
                        i.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        try {
                            startActivity(i);
                        } catch (Throwable t) {
                            Toast.makeText(StoreLegacyActivity.this, "无法拉起系统安装器", Toast.LENGTH_LONG).show();
                        }
                    }
                });
            }
        }).start();
    }
}