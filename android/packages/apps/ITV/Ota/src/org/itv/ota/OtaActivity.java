package org.itv.ota;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.RecoverySystem;
import android.view.KeyEvent;
import android.view.View;

import org.itv.capability.Capability;
import org.itv.capability.Result;
import org.itv.capability.android.ItvRuntime;
import org.itv.ui.Itv;
import org.itv.ui.Osd;
import org.itv.ui.SettingRow;
import org.itv.ui.SettingsGroup;
import org.itv.ui.SettingsPage;
import org.itv.ui.StateView;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * System software update (Settings -> System -> 系统更新, never a desktop icon).
 * Two explicit user steps: 1) verify exact manifest-declared payload set + sha256/size +
 * signature + rollback_index + patch_date; 2) only after an explicit confirm click does anything
 * install. Any failed verification deletes all staged files immediately.
 */
public final class OtaActivity extends Activity {
    private static final int REQ_PICK = 77;
    private static final long MAX_MANIFEST_BYTES = 2 * 1024 * 1024L;

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private StateView state;
    private Osd osd;
    private volatile boolean busy;
    private String lastResult = "";
    private boolean lastOk;
    private File verifiedPkg;
    private OtaRules.Manifest verifiedManifest;
    private List<File> localPackages = new ArrayList<File>();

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
        cleanDir(stageDir());
        refreshLocalPackages();
        renderHome(true);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!busy) {
            refreshLocalPackages();
            renderHome(false);
        }
    }

    private void renderHome(final boolean requestFocus) {
        if (busy) {
            return;
        }
        SettingsPage page = new SettingsPage(this, "upgrade", "系统更新", Itv.TONE_BLUE,
                "先校验签名、完整性、防降级索引与补丁日期，再由你确认安装。");

        SettingsGroup infoGroup = new SettingsGroup(this, "版本信息");
        infoRow(infoGroup, "当前系统版本", currentVersionText());
        infoRow(infoGroup, "防降级保护索引", String.valueOf(currentRollback()));
        infoRow(infoGroup, "安全补丁", currentPatchDate());
        if (!lastResult.isEmpty()) {
            infoRow(infoGroup, lastOk ? "校验 / 安装结果" : "提示", lastResult);
        }
        page.add(infoGroup);

        SettingRow firstRow = null;
        if (verifiedPkg != null && verifiedManifest != null) {
            SettingsGroup installGroup = new SettingsGroup(this, "待安装");
            SettingRow install = new SettingRow(this, Itv.TONE_BLUE, "upgrade",
                    "确认安装升级包 v" + verifiedManifest.versionName,
                    "已通过签名、完整性、防降级与补丁日期校验。");
            install.setTag("row-confirm-install");
            install.setValue(verifiedManifest.payload.size() + " 个组件 · 按 OK 安装");
            install.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    startInstall();
                }
            });
            installGroup.add(install);
            page.add(installGroup);
            firstRow = install;
        }

        if (!localPackages.isEmpty()) {
            SettingsGroup pkgGroup = new SettingsGroup(this, "本机升级包");
            for (final File f : localPackages) {
                SettingRow row = new SettingRow(this, Itv.TONE_TEAL, "inbox", f.getName(),
                        "本机存储 · " + (f.length() / 1024) + " KB");
                row.setTag("ota-cand-" + f.getName());
                row.setValue("按 OK 校验");
                row.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        verifyLocalFile(f);
                    }
                });
                pkgGroup.add(row);
                if (firstRow == null) {
                    firstRow = row;
                }
            }
            page.add(pkgGroup);
        }

        SettingsGroup toolsGroup = new SettingsGroup(this, "工具");
        SettingRow pick = new SettingRow(this, Itv.TONE_BLUE, "download", "从文件夹选择升级包",
                "支持选择 Download 目录中的 itv_ota zip 包。");
        pick.setTag("row-pick-ota");
        pick.setValue(localPackages.isEmpty() ? "浏览存储…" : "");
        pick.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                    i.addCategory(Intent.CATEGORY_OPENABLE);
                    i.setType("application/zip");
                    startActivityForResult(i, REQ_PICK);
                } catch (ActivityNotFoundException ex) {
                    lastOk = false;
                    lastResult = "本机无文件选择器，请将升级包复制到 Download 目录";
                    renderHome(false);
                }
            }
        });
        toolsGroup.add(pick);

        SettingRow export = new SettingRow(this, Itv.TONE_PURPLE, "inbox", "导出升级日志",
                "保存校验与安装记录到共享目录供售后提取。");
        export.setTag("row-export-ota-log");
        export.setValue("导出");
        export.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                exportLog();
            }
        });
        toolsGroup.add(export);
        page.add(toolsGroup);

        state.showReady(page);
        if (requestFocus && firstRow != null) {
            final SettingRow target = firstRow;
            target.post(new Runnable() {
                @Override
                public void run() {
                    target.requestFocus();
                }
            });
        }
    }

    private void infoRow(SettingsGroup group, String title, String value) {
        SettingRow row = new SettingRow(this, title, null);
        row.setValue(value);
        row.setStatic(true);
        group.add(row);
    }

    private String currentVersionText() {
        String v = ItvRuntime.systemProp("ro.itv.version", "");
        if (v.length() == 0) {
            v = Build.VERSION.RELEASE;
        }
        String b = ItvRuntime.systemProp("ro.itv.build", "");
        return b.length() > 0 ? v + "（构建 " + b + "）" : v;
    }

    private int currentRollback() {
        int prop = 0;
        try {
            prop = Integer.parseInt(ItvRuntime.systemProp("ro.itv.rollback_index", "0"));
        } catch (NumberFormatException ignored) {
            prop = 0;
        }
        return ItvRuntime.get().prefs().getInt(ItvRuntime.KEY_ROLLBACK_INDEX, prop);
    }

    private String currentPatchDate() {
        if (Build.VERSION.SDK_INT >= 23 && Build.VERSION.SECURITY_PATCH != null
                && !Build.VERSION.SECURITY_PATCH.isEmpty()) {
            return Build.VERSION.SECURITY_PATCH;
        }
        return "1970-01-01";
    }

    /** Scan Download and removable storage roots for OTA zip files so TV users can pick with D-pad only. */
    private void refreshLocalPackages() {
        Map<String, File> found = new LinkedHashMap<String, File>();
        List<File> dirs = new ArrayList<File>();
        File download = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        dirs.add(download);
        File root = Environment.getExternalStorageDirectory();
        if (root != null) {
            dirs.add(root);
        }
        File storage = new File("/storage");
        String[] vols = storage.list();
        if (vols != null) {
            for (String v : vols) {
                if (!"emulated".equals(v) && !"self".equals(v)) {
                    dirs.add(new File(storage, v));
                    dirs.add(new File(new File(storage, v), "Download"));
                }
            }
        }
        for (File d : dirs) {
            File[] files = d == null ? null : d.listFiles();
            if (files == null) {
                continue;
            }
            for (File f : files) {
                if (f.isFile() && f.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".zip")) {
                    found.put(f.getName(), f);
                }
            }
        }
        localPackages = new ArrayList<File>(found.values());
        localPackages.sort(new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                return Long.compare(b.lastModified(), a.lastModified());
            }
        });
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_PICK && resultCode == RESULT_OK && data != null && data.getData() != null) {
            verifyUri(data.getData());
        }
    }

    private void verifyLocalFile(final File file) {
        if (busy) {
            return;
        }
        busy = true;
        state.showLoading("正在校验升级包完整性…");
        io.execute(new Runnable() {
            @Override
            public void run() {
                String[] err = new String[2];
                OtaRules.Manifest m = verifyZip(file, stageDir(), err);
                finishVerify(file, m, err[0], err[1]);
            }
        });
    }

    private void verifyUri(final Uri uri) {
        if (busy) {
            return;
        }
        busy = true;
        state.showLoading("正在读取并校验升级包…");
        io.execute(new Runnable() {
            @Override
            public void run() {
                String[] err = new String[2];
                File pkg = new File(getFilesDir(), "ota/picked.zip");
                OtaRules.Manifest m = null;
                try {
                    copyUri(uri, pkg);
                    m = verifyZip(pkg, stageDir(), err);
                } catch (Throwable t) {
                    err[0] = OtaRules.E_PARSE;
                    err[1] = t.getClass().getSimpleName() + ": " + t.getMessage();
                }
                finishVerify(m == null ? null : pkg, m, err[0], err[1]);
            }
        });
    }

    private void finishVerify(final File pkg, final OtaRules.Manifest m, final String code, final String msg) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                busy = false;
                verifiedPkg = m != null ? pkg : null;
                verifiedManifest = m;
                lastOk = m != null;
                lastResult = m != null
                        ? ("签名与完整性校验通过：" + m.versionName + "（rollback " + m.rollbackIndex + "），请确认安装")
                        : (code + " · " + msg);
                OtaLog.append(OtaActivity.this, (m != null ? "VERIFY_OK " : "VERIFY_FAIL ") + lastResult);
                if (m == null) {
                    cleanDir(stageDir());
                }
                renderHome(true);
            }
        });
    }

    /** Streams payload entries from the zip, then enforces exact signed-manifest set + hashes + signature. */
    private OtaRules.Manifest verifyZip(File pkg, File stage, String[] err) {
        cleanDir(stage);
        if (!stage.mkdirs() && !stage.isDirectory()) {
            err[0] = OtaRules.E_IO;
            err[1] = "无法创建校验临时目录";
            return null;
        }
        ZipFile zf = null;
        try {
            zf = new ZipFile(pkg);
            byte[] manifestBytes = null;
            byte[] sigBytes = null;
            Map<String, String> hashes = new LinkedHashMap<String, String>();
            Map<String, Long> sizes = new LinkedHashMap<String, Long>();
            Set<String> archiveNames = new HashSet<String>();

            Enumeration<? extends ZipEntry> en = zf.entries();
            while (en.hasMoreElements()) {
                ZipEntry e = en.nextElement();
                if (e.isDirectory()) {
                    continue;
                }
                String name = e.getName();
                if ("manifest.json".equals(name) || "manifest.sig".equals(name)) {
                    if (e.getSize() > MAX_MANIFEST_BYTES) {
                        err[0] = OtaRules.E_PARSE;
                        err[1] = "manifest 文件过大";
                        return null;
                    }
                    byte[] data = readLimited(zf.getInputStream(e), MAX_MANIFEST_BYTES);
                    if ("manifest.json".equals(name)) {
                        manifestBytes = data;
                    } else {
                        sigBytes = data;
                    }
                } else if (name.startsWith("payload/")) {
                    String base = name.substring("payload/".length());
                    // reject directory traversal or nested directories immediately (zip-slip guard)
                    if (base.length() == 0 || base.contains("/") || base.contains("\\") || base.startsWith(".")) {
                        err[0] = OtaRules.E_PARSE;
                        err[1] = "非法的 payload 文件名：" + base;
                        return null;
                    }
                    if (!archiveNames.add(base)) {
                        err[0] = OtaRules.E_PARSE;
                        err[1] = "重复的 payload 条目：" + base;
                        return null;
                    }
                    File out = new File(stage, base);
                    MessageDigest md = MessageDigest.getInstance("SHA-256");
                    InputStream in = zf.getInputStream(e);
                    FileOutputStream fo = new FileOutputStream(out);
                    long total = 0;
                    try {
                        byte[] buf = new byte[65536];
                        int n;
                        while ((n = in.read(buf)) > 0) {
                            total += n;
                            md.update(buf, 0, n);
                            fo.write(buf, 0, n);
                        }
                        fo.flush();
                    } finally {
                        try { fo.close(); } catch (Exception ignored) { }
                        try { in.close(); } catch (Exception ignored) { }
                    }
                    hashes.put(base, toHex(md.digest()));
                    sizes.put(base, Long.valueOf(total));
                } else {
                    err[0] = OtaRules.E_PARSE;
                    err[1] = "包内含非规范条目：" + name;
                    return null;
                }
            }
            if (manifestBytes == null || sigBytes == null) {
                err[0] = OtaRules.E_PARSE;
                err[1] = "缺少 manifest.json 或 manifest.sig";
                return null;
            }
            OtaRules.Manifest m = OtaRules.parseManifest(manifestBytes);
            String setErr = OtaRules.verifyPayloadSet(m, hashes, sizes, archiveNames);
            if (setErr != null) {
                err[0] = setErr.startsWith(OtaRules.E_SHA256) ? OtaRules.E_SHA256 : OtaRules.E_PARSE;
                err[1] = setErr;
                return null;
            }
            String pem = new String(readAsset("ota_public.pem"), "UTF-8");
            OtaRules.VerifyOutcome out = OtaRules.verifyManifest(manifestBytes, sigBytes, pem,
                    currentRollback(), currentPatchDate());
            if (!out.ok()) {
                err[0] = out.code;
                err[1] = out.message;
                return null;
            }
            return m;
        } catch (Throwable t) {
            err[0] = OtaRules.E_PARSE;
            err[1] = t.getClass().getSimpleName() + ": " + t.getMessage();
            return null;
        } finally {
            if (zf != null) {
                try { zf.close(); } catch (Exception ignored) { }
            }
        }
    }

    private void startInstall() {
        final File pkg = verifiedPkg;
        final OtaRules.Manifest m = verifiedManifest;
        if (pkg == null || m == null || busy) {
            return;
        }
        busy = true;
        state.showLoading("正在安装升级包 v" + m.versionName + "，请勿断电…");
        OtaLog.append(this, "INSTALL_START " + pkg.getName() + " rollback=" + m.rollbackIndex);
        io.execute(new Runnable() {
            @Override
            public void run() {
                String msg = null;
                boolean ok = false;
                try {
                    if ("app".equals(m.kind)) {
                        int doneCount = 0;
                        boolean pendingConfirm = false;
                        for (OtaRules.PayloadFile pf : m.payload) {
                            File apk = new File(stageDir(), pf.file);
                            Map<String, Object> args = new LinkedHashMap<String, Object>();
                            args.put("path", apk.getAbsolutePath());
                            Result r = ItvRuntime.get().invoke(Capability.SILENT_INSTALL, "install", args);
                            if (!r.isOk()) {
                                msg = "E_INSTALL · " + pf.file + " 安装失败：" + r.message;
                                break;
                            }
                            if (Boolean.TRUE.equals(r.data.get("installed"))) {
                                doneCount++;
                            } else if (Boolean.TRUE.equals(r.data.get("pendingUserAction"))) {
                                pendingConfirm = true;
                            } else {
                                msg = "E_INSTALL · " + pf.file + " 未确认安装成功";
                                break;
                            }
                        }
                        if (msg == null && pendingConfirm) {
                            msg = "部分安装包已弹出系统确认框，请在弹窗中确认后继续";
                            ok = false;
                        } else if (msg == null) {
                            ok = true;
                            msg = "系统组件更新完成（v" + m.versionName + "，共 " + doneCount + " 个包）";
                        }
                    } else {
                        File dest = new File("/cache/itv_update.zip");
                        copyFile(pkg, dest);
                        RecoverySystem.installPackage(OtaActivity.this, dest);
                        ok = true;
                        msg = "Recovery 升级任务已写入，重启进入 Recovery 后应用生效";
                    }
                } catch (Throwable t) {
                    msg = "安装未完成：" + t.getClass().getSimpleName() + "（" + t.getMessage() + "）";
                }
                if (ok) {
                    int next = Math.max(currentRollback(), m.rollbackIndex);
                    ItvRuntime.get().prefs().edit().putInt(ItvRuntime.KEY_ROLLBACK_INDEX, next).apply();
                }
                OtaLog.append(OtaActivity.this, (ok ? "INSTALL_OK " : "INSTALL_FAIL ") + msg);
                final boolean finalOk = ok;
                final String finalMsg = msg;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        busy = false;
                        verifiedPkg = null;
                        verifiedManifest = null;
                        cleanDir(stageDir());
                        lastOk = finalOk;
                        lastResult = finalMsg;
                        renderHome(true);
                    }
                });
            }
        });
    }

    private File stageDir() {
        return new File(getFilesDir(), "ota/stage");
    }

    private void exportLog() {
        io.execute(new Runnable() {
            @Override
            public void run() {
                String outPath;
                try {
                    File ext = getExternalFilesDir("ota");
                    File dir = ext != null ? ext : getFilesDir();
                    if (!dir.exists()) {
                        dir.mkdirs();
                    }
                    File dst = new File(dir, "itv-ota-log.txt");
                    byte[] src = OtaLog.file(OtaActivity.this).exists()
                            ? readFileBytes(OtaLog.file(OtaActivity.this)) : "尚无升级记录\n".getBytes("UTF-8");
                    FileOutputStream out = new FileOutputStream(dst);
                    out.write(src);
                    out.close();
                    outPath = dst.getAbsolutePath() + "（" + dst.length() + " 字节）";
                } catch (Throwable t) {
                    outPath = "导出失败：" + t.getClass().getSimpleName();
                }
                final String msg = outPath;
                OtaLog.append(OtaActivity.this, "LOG_EXPORT " + msg);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        lastOk = !msg.startsWith("导出失败");
                        lastResult = msg;
                        osd.toast(msg);
                        renderHome(false);
                    }
                });
            }
        });
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (org.itv.ui.ItvKeys.handleMappedKey(this, event)) {
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    private byte[] readAsset(String name) throws Exception {
        InputStream in = getAssets().open(name);
        try {
            return readLimited(in, MAX_MANIFEST_BYTES);
        } finally {
            in.close();
        }
    }

    private static byte[] readLimited(InputStream in, long maxBytes) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        long total = 0;
        while ((n = in.read(buf)) > 0) {
            total += n;
            if (total > maxBytes) {
                throw new java.io.IOException("entry exceeds size limit");
            }
            bos.write(buf, 0, n);
        }
        return bos.toByteArray();
    }

    private static byte[] readFileBytes(File f) throws Exception {
        FileInputStream in = new FileInputStream(f);
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) {
                bos.write(buf, 0, n);
            }
            return bos.toByteArray();
        } finally {
            in.close();
        }
    }

    private void copyUri(Uri uri, File dst) throws Exception {
        InputStream in = getContentResolver().openInputStream(uri);
        if (in == null) {
            throw new java.io.IOException("无法读取所选文件");
        }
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

    private static void copyFile(File src, File dst) throws Exception {
        FileInputStream in = new FileInputStream(src);
        FileOutputStream out = new FileOutputStream(dst);
        try {
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            out.flush();
        } finally {
            try { out.close(); } catch (Exception ignored) { }
            try { in.close(); } catch (Exception ignored) { }
        }
    }

    private static String toHex(byte[] digest) {
        StringBuilder sb = new StringBuilder();
        for (byte b : digest) {
            sb.append(String.format("%02x", b & 0xff));
        }
        return sb.toString();
    }

    private static void cleanDir(File f) {
        if (f == null || !f.exists()) {
            return;
        }
        File[] kids = f.listFiles();
        if (kids != null) {
            for (File kid : kids) {
                cleanDir(kid);
            }
        }
        f.delete();
    }

    @Override
    public void onBackPressed() {
        if (busy) {
            osd.toast("正在处理升级包，请稍候");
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
