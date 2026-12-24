package org.itv.ota;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.RecoverySystem;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import org.itv.capability.Capability;
import org.itv.capability.Result;
import org.itv.capability.android.ItvRuntime;
import org.itv.ui.Itv;
import org.itv.ui.Osd;
import org.itv.ui.SettingRow;
import org.itv.ui.StateView;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * OTA client (FR-11): verify SHA-256 -> signature -> rollback_index -> patch date; delete the
 * package on any failure; full-screen progress with back disabled; error codes + log export.
 * App-suite packages install through the capability chain; system OTA packages require system
 * privileges and are reported as such instead of faking success.
 */
public final class OtaActivity extends Activity {
    private static final int REQ_PICK = 77;

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private StateView state;
    private Osd osd;
    private volatile boolean busy;
    private String lastResult = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ItvRuntime.init(this);
        Itv.setupWindow(this);
        ItvRuntime.get().attach(this);
        state = new StateView(this);
        setContentView(state);
        Itv.applyOverscan(this, state);
        osd = Osd.attach(this);
        renderHome();
    }

    private void renderHome() {
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Itv.COLOR_BG);
        LinearLayout col = SettingRow.container(this);
        col.setPadding(Itv.dp(this, 48), Itv.dp(this, 28), Itv.dp(this, 48), Itv.dp(this, 36));
        sv.addView(col, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        LinearLayout title = Itv.titleRow(this, "upgrade", "系统升级");
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tlp.bottomMargin = Itv.dp(this, 10);
        col.addView(title, tlp);
        SettingRow.addSpaced(col, Itv.text(this, "校验顺序：SHA-256 → 签名 → rollback_index → 补丁日期；任一失败立即删除升级包。",
                Itv.SP_BODY, Itv.COLOR_TEXT2, false), 14);

        SettingRow.addSpaced(col, info("当前版本", versionLine()), 8);
        SettingRow.addSpaced(col, info("回滚索引", String.valueOf(currentRollback())), 8);
        SettingRow.addSpaced(col, info("安全补丁", currentPatchDate()), 8);
        SettingRow.addSpaced(col, info("升级槽位", "应用套件：用户确认/静默安装；系统包：Recovery（需系统签名）"), 8);
        if (!lastResult.isEmpty()) {
            SettingRow.addSpaced(col, info("最近结果", lastResult), 8);
        }

        final SettingRow pick = new SettingRow(this, "download", "选择升级包", "选择 itv_ota_*.zip（由 itv_ota_pack.py 签名生成）");
        pick.fullWidth();
        pick.setValue("按 OK 选择");
        pick.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("*/*");
                startActivityForResult(i, REQ_PICK);
            }
        });
        SettingRow.addSpaced(col, pick, 12);

        SettingRow export = new SettingRow(this, "inbox", "导出升级日志", "记录每次校验的时间与结果码");
        export.fullWidth();
        export.setValue(OtaLog.file(this).getAbsolutePath());
        export.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                osd.toast("日志位于 " + OtaLog.file(OtaActivity.this).getName());
            }
        });
        SettingRow.addSpaced(col, export, 10);

        state.showReady(sv);
        pick.requestFocus();
    }

    private SettingRow info(String title, String value) {
        SettingRow row = new SettingRow(this, title, null);
        row.fullWidth();
        row.setValue(value);
        row.setFocusable(false);
        return row;
    }

    private String versionLine() {
        try {
            PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            return pi.versionName + " (" + pi.versionCode + ")";
        } catch (Throwable t) {
            return "unknown";
        }
    }

    private int currentRollback() {
        int vc = 0;
        try {
            vc = getPackageManager().getPackageInfo(getPackageName(), 0).versionCode;
        } catch (Throwable ignored) {
            // keep 0
        }
        return ItvRuntime.get().prefs().getInt(ItvRuntime.KEY_ROLLBACK_INDEX, vc);
    }

    private String currentPatchDate() {
        if (Build.VERSION.SDK_INT >= 23 && Build.VERSION.SECURITY_PATCH != null
                && !Build.VERSION.SECURITY_PATCH.isEmpty()) {
            return Build.VERSION.SECURITY_PATCH;
        }
        return "1970-01-01";
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_PICK && resultCode == RESULT_OK && data != null && data.getData() != null) {
            startVerify(data.getData());
        }
    }

    private void startVerify(final Uri uri) {
        if (busy) {
            return;
        }
        busy = true;
        state.showLoading("正在校验升级包…");
        io.execute(new Runnable() {
            @Override
            public void run() {
                final String[] result = new String[2]; // {code, message}
                File pkg = new File(new File(getFilesDir(), "ota"), "update.zip");
                File stage = new File(getFilesDir(), "ota/stage");
                try {
                    copyUri(uri, pkg);
                    runVerify(pkg, stage, result);
                } catch (Throwable t) {
                    result[0] = "E_EXCEPTION";
                    result[1] = t.getClass().getSimpleName() + ": " + t.getMessage();
                }
                final boolean failed = result[0] != null && !result[0].isEmpty();
                if (failed) {
                    // PRD FR-11: delete the package and staged files immediately on any failure.
                    deleteRecursive(pkg);
                    deleteRecursive(stage);
                }
                final String code = result[0];
                final String msg = result[1];
                OtaLog.append(OtaActivity.this, (failed ? "FAIL " : "OK ") + code + " " + msg);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        busy = false;
                        lastResult = failed ? (code + " · " + msg) : msg;
                        if (failed) {
                            state.showError("升级包校验失败：" + code + "\n" + msg, "返回", new View.OnClickListener() {
                                @Override
                                public void onClick(View v) {
                                    renderHome();
                                }
                            });
                        } else {
                            osd.toast("升级包校验通过：" + msg);
                            renderHome();
                        }
                    }
                });
            }
        });
    }

    private void runVerify(File pkg, File stage, String[] result) throws Exception {
        if (!stage.exists()) {
            stage.mkdirs();
        }
        byte[] manifestBytes = null;
        byte[] sigBytes = null;
        List<String> names = new ArrayList<String>();
        Map<String, String> hashes = new LinkedHashMap<String, String>();
        Map<String, File> staged = new LinkedHashMap<String, File>();

        ZipInputStream zis = new ZipInputStream(new FileInputStream(pkg));
        ZipEntry e;
        while ((e = zis.getNextEntry()) != null) {
            String name = e.getName();
            if (e.isDirectory()) {
                continue;
            }
            if ("manifest.json".equals(name)) {
                manifestBytes = readAll(zis);
            } else if ("manifest.sig".equals(name)) {
                sigBytes = readAll(zis);
            } else if (name.startsWith("payload/")) {
                String base = name.substring("payload/".length());
                File out = new File(stage, new File(base).getName());
                FileOutputStream fo = new FileOutputStream(out);
                java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
                byte[] buf = new byte[65536];
                int n;
                while ((n = zis.read(buf)) > 0) {
                    fo.write(buf, 0, n);
                    md.update(buf, 0, n);
                }
                fo.close();
                StringBuilder hex = new StringBuilder();
                for (byte b : md.digest()) {
                    hex.append(String.format("%02x", b & 0xff));
                }
                hashes.put(base, hex.toString());
                staged.put(base, out);
                names.add(base);
            }
        }
        zis.close();

        if (manifestBytes == null || sigBytes == null) {
            result[0] = OtaRules.E_PARSE;
            result[1] = "包内缺少 manifest.json 或 manifest.sig";
            return;
        }
        // 1) SHA-256 of payload files against manifest entries
        OtaRules.Manifest manifest = OtaRules.parseManifest(manifestBytes);
        String hashErr = OtaRules.verifyPayloadHashes(manifest, hashes);
        if (hashErr != null) {
            result[0] = hashErr.startsWith(OtaRules.E_SHA256) ? OtaRules.E_SHA256 : OtaRules.E_PARSE;
            result[1] = hashErr;
            return;
        }
        // 2-4) signature -> rollback_index -> patch_date
        String pem = new String(readAsset("ota_public.pem"), "UTF-8");
        OtaRules.VerifyOutcome out = OtaRules.verifyManifest(manifestBytes, sigBytes, pem,
                currentRollback(), currentPatchDate());
        if (!out.ok()) {
            result[0] = out.code;
            result[1] = out.message;
            return;
        }
        result[0] = null;
        if ("system".equals(manifest.kind)) {
            // System OTA is applied by Recovery; only platform-signed builds are allowed to.
            try {
                File sysPkg = staged.values().iterator().next();
                RecoverySystem.installPackage(this, sysPkg);
                result[1] = "系统升级已交给 Recovery（v" + manifest.versionName + "）";
            } catch (Throwable t) {
                result[0] = "E_RECOVERY_DENIED";
                result[1] = "系统拒绝 Recovery 安装：" + t.getClass().getSimpleName() + "（需系统签名/刷机解锁）";
            }
            return;
        }
        // App-suite OTA: install each staged APK through the capability chain.
        int submitted = 0;
        for (File apk : staged.values()) {
            Map<String, Object> args = new LinkedHashMap<String, Object>();
            args.put("path", apk.getAbsolutePath());
            Result r = ItvRuntime.get().invoke(Capability.SILENT_INSTALL, "install", args);
            if (!r.isOk()) {
                result[0] = "E_INSTALL";
                result[1] = r.message;
                return;
            }
            submitted++;
        }
        ItvRuntime.get().prefs().edit().putInt(ItvRuntime.KEY_ROLLBACK_INDEX, manifest.rollbackIndex).apply();
        result[1] = "已提交安装 " + submitted + " 个应用（v" + manifest.versionName + "）";
    }

    private byte[] readAsset(String name) throws Exception {
        InputStream in = getAssets().open(name);
        try {
            return readAll(in);
        } finally {
            in.close();
        }
    }

    private static byte[] readAll(InputStream in) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0) {
            bos.write(buf, 0, n);
        }
        return bos.toByteArray();
    }

    private void copyUri(Uri uri, File dst) throws Exception {
        File parent = dst.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }
        InputStream in = getContentResolver().openInputStream(uri);
        FileOutputStream out = new FileOutputStream(dst);
        try {
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            out.flush();
        } finally {
            out.close();
            in.close();
        }
    }

    private static void deleteRecursive(File f) {
        if (f == null || !f.exists()) {
            return;
        }
        if (f.isDirectory()) {
            File[] kids = f.listFiles();
            if (kids != null) {
                for (File k : kids) {
                    deleteRecursive(k);
                }
            }
        }
        f.delete();
    }

    /** Full-screen progress: back is ignored while a package is being verified/installed. */
    @Override
    public void onBackPressed() {
        if (busy) {
            osd.toast("正在升级，请勿退出");
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        io.shutdownNow();
        super.onDestroy();
    }
}