package org.itv.store;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.itv.capability.Capability;
import org.itv.capability.Json;
import org.itv.capability.Probe;
import org.itv.capability.Result;
import org.itv.capability.android.ItvRuntime;
import org.itv.ui.CardPoster;
import org.itv.ui.IconView;
import org.itv.ui.Itv;
import org.itv.ui.Osd;
import org.itv.ui.PathIcons;
import org.itv.ui.RowList;
import org.itv.ui.SettingRow;
import org.itv.ui.SettingsGroup;
import org.itv.ui.SettingsPage;
import org.itv.ui.StateView;

import java.io.File;
import java.io.FileOutputStream;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * ITV Store (FR-15 / §7): ad-free, account-free, signed static catalog, pinned HTTPS,
 * SHA-256 + APK signer certificate check before install. Incompatible entries never show.
 *
 * <p>The browse surface keeps the tvOS shelf layout (full-bleed 16:9 posters); the detail page
 * uses the Settings page shell — artwork on the left, grouped pill rows on the right.
 */
public final class StoreActivity extends Activity {
    private static final int REQ_IMPORT = 41;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private StateView state;
    private FrameLayout root;
    private Osd osd;
    private StoreCatalog.Catalog catalog;
    private List<StoreCatalog.App> visible;
    private boolean busy;
    private StoreCatalog.App detailApp;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ItvRuntime.init(this);
        Itv.setupWindow(this);
        ItvRuntime.get().attach(this);
        root = new FrameLayout(this);
        state = new StateView(this);
        root.addView(state, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        setContentView(root);
        Itv.applyOverscan(this, root);
        osd = Osd.attach(this);
        loadCatalog();
    }

    private void loadCatalog() {
        state.showLoading("正在校验商店目录");
        io.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    final StoreCatalog.Catalog[] holder = new StoreCatalog.Catalog[1];
                    final String err = loadVerified(holder);
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            if (err != null) {
                                state.showError(err, "重试", new View.OnClickListener() {
                                    @Override
                                    public void onClick(View v) {
                                        loadCatalog();
                                    }
                                });
                            } else {
                                catalog = holder[0];
                                visible = StoreCatalog.visible(catalog, StoreCatalog.probeOrMinimal(StoreActivity.this), StoreActivity.this);
                                showHome();
                            }
                        }
                    });
                } catch (final Throwable t) {
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            state.showError("商店目录加载失败：" + t.getMessage(), "重试", new View.OnClickListener() {
                                @Override
                                public void onClick(View v) {
                                    loadCatalog();
                                }
                            });
                        }
                    });
                }
            }
        });
    }

    /** Returns null on success (holder[0] set), otherwise an error message. */
    private String loadVerified(StoreCatalog.Catalog[] holder) throws Exception {
        String pem = new String(StoreCatalog.readAsset(this, "store_public.pem"), "UTF-8");
        File imp = new File(getFilesDir(), "catalog_import.json");
        File impSig = new File(getFilesDir(), "catalog_import.sig");
        if (imp.isFile() && impSig.isFile()) {
            byte[] data = StoreCatalog.readAll(new java.io.FileInputStream(imp));
            byte[] sig = StoreCatalog.readAll(new java.io.FileInputStream(impSig));
            if (StoreCrypto.verifyRsaSha256(data, sig, pem)) {
                holder[0] = new StoreCatalog.Catalog(Json.parseObject(new String(data, "UTF-8")));
                return null;
            }
            // imported catalog no longer verifies: drop it and fall back to the built-in one
            imp.delete();
            impSig.delete();
        }
        byte[] data = StoreCatalog.readAsset(this, "catalog.json");
        byte[] sig = StoreCatalog.readAsset(this, "catalog.sig");
        if (!StoreCrypto.verifyRsaSha256(data, sig, pem)) {
            return "商店目录签名校验失败，已拒绝加载";
        }
        holder[0] = new StoreCatalog.Catalog(Json.parseObject(new String(data, "UTF-8")));
        return null;
    }

    private void showHome() {
        detailApp = null;
        Context0 c = new Context0(this);
        ScrollView sv = new ScrollView(this);
        Itv.ambient(sv);
        Itv.allowOverflow(sv);
        LinearLayout col = Itv.column(this);
        col.setPadding(Itv.dp(this, Itv.PAGE_PAD_X), Itv.dp(this, Itv.PAGE_PAD_Y),
                Itv.dp(this, Itv.PAGE_PAD_X), Itv.dp(this, Itv.PAGE_PAD_Y));
        sv.addView(col, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        // Centred page title, same language as the settings pages.
        TextView title = Itv.text(this, "商店", Itv.SP_PAGE, Itv.COLOR_TEXT, true);
        title.setGravity(Gravity.CENTER);
        title.setIncludeFontPadding(false);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tlp.bottomMargin = Itv.dp(this, 6);
        col.addView(title, tlp);

        TextView sub = Itv.text(this,
                "无广告 · 无账号 · 已校验 " + visible.size() + " 款 · 目录时间 " + catalog.generatedAt,
                Itv.SP_BODY, Itv.COLOR_TEXT2, false);
        sub.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        slp.bottomMargin = Itv.dp(this, 16);
        col.addView(sub, slp);

        if (visible.isEmpty()) {
            // Inline empty state inside the scroller: StateView.showEmpty would be replaced by
            // showReady(sv) right below, so the explanation must live in the same column as the import row.
            IconView emptyIcon = PathIcons.view(this, "inbox", 40, Itv.COLOR_TEXT2);
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            ilp.gravity = Gravity.CENTER_HORIZONTAL;
            ilp.topMargin = Itv.dp(this, 36);
            ilp.bottomMargin = Itv.dp(this, 14);
            col.addView(emptyIcon, ilp);
            TextView emptyTitle = Itv.text(this, "商店暂无可用应用", Itv.SP_TITLE, Itv.COLOR_TEXT, true);
            emptyTitle.setGravity(Gravity.CENTER);
            col.addView(emptyTitle);
            TextView hint = Itv.text(this,
                    "目录签名有效，但还没有通过 SHA-256 与证书校验上架的应用；可通过 U 盘导入已签名目录。",
                    Itv.SP_BODY, Itv.COLOR_TEXT2, false);
            hint.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            hlp.topMargin = Itv.dp(this, 10);
            hlp.bottomMargin = Itv.dp(this, 24);
            col.addView(hint, hlp);
            final SettingRow importRow = addImportRow(col);
            state.showReady(sv);
            importRow.post(new Runnable() {
                @Override
                public void run() {
                    importRow.requestFocus();
                }
            });
            return;
        }

        // Only show a curated shelf once catalog spans multiple rows; otherwise it repeats category rows verbatim.
        if (visible.size() > 4) {
            col.addView(featuredRow("精选", visible.subList(0, Math.min(6, visible.size()))));
        }
        if (visible.size() > 6) {
            int essEnd = Math.min(12, visible.size());
            col.addView(featuredRow("必备", visible.subList(6, essEnd)));
        }
        Map<String, List<StoreCatalog.App>> cats = StoreCatalog.byCategory(visible);
        for (Map.Entry<String, List<StoreCatalog.App>> e : cats.entrySet()) {
            col.addView(featuredRow(categoryLabel(e.getKey()), e.getValue()));
        }

        addImportRow(col);
        state.showReady(sv);
        c.focusFirst(col);
    }

    private static final class Context0 {
        private final Activity a;

        Context0(Activity a) {
            this.a = a;
        }

        void focusFirst(LinearLayout col) {
            col.post(new Runnable() {
                @Override
                public void run() {
                    for (int i = 0; i < col.getChildCount(); i++) {
                        View v = col.getChildAt(i);
                        if (v instanceof RowList) {
                            View f = ((RowList) v).firstFocusable();
                            if (f != null) {
                                f.requestFocus();
                                return;
                            }
                        }
                    }
                }
            });
        }
    }

    private SettingRow addImportRow(LinearLayout col) {
        SettingsGroup group = new SettingsGroup(this, "目录");
        SettingRow row = new SettingRow(this, "从 U 盘导入目录",
                "选择目录包 zip（含 catalog.json + catalog.sig）。");
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                    i.addCategory(Intent.CATEGORY_OPENABLE);
                    i.setType("*/*");
                    startActivityForResult(i, REQ_IMPORT);
                } catch (Throwable t) {
                    osd.toast("无法打开文件选择器");
                }
            }
        });
        group.add(row);
        col.addView(group, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return row;
    }

    private RowList featuredRow(String title, List<StoreCatalog.App> apps) {
        RowList row = new RowList(this, title);
        for (final StoreCatalog.App a : apps) {
            CardPoster p = new CardPoster(this, a.name, categoryLabel(a.category), null, a.pkg);
            p.setTag("store-card-" + a.id);
            p.setClickable(true);
            p.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    showDetail(a);
                }
            });
            row.addItem(p, CardPoster.WIDTH_DP, CardPoster.HEIGHT_DP, Itv.GRID_GAP_DP);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Itv.dp(this, 8);
        row.setLayoutParams(lp);
        return row;
    }

    private static String categoryLabel(String c) {
        if ("media".equals(c)) return "影视媒体";
        if ("tools".equals(c)) return "工具";
        if ("game".equals(c)) return "游戏";
        if ("music".equals(c)) return "音乐";
        if ("read".equals(c)) return "阅读";
        if ("eff".equals(c)) return "效率";
        return "其他";
    }

    private void showDetail(final StoreCatalog.App a) {
        detailApp = a;
        int installed = StoreCatalog.installedVersion(this, a.pkg);
        boolean upToDate = installed >= a.versionCode && installed > 0;
        String status = installed < 0 ? "未安装" : (upToDate ? "已安装 v" + installed : "可更新（已装 v" + installed + "）");

        SettingsPage page = new SettingsPage(this, null, a.name, Itv.TONE_GREEN, status);
        CardPoster poster = new CardPoster(this, a.name, categoryLabel(a.category), null, a.pkg);
        page.setHero(poster, 320, 180);

        SettingsGroup info = new SettingsGroup(this, "应用信息");
        infoRow(info, "版本", a.pkg + " · v" + a.versionName);
        infoRow(info, "分类", categoryLabel(a.category));
        infoRow(info, "大小", String.format(Locale.US, "%.2f MB", a.size / 1024.0 / 1024.0));
        infoRow(info, "最低系统", "Android API " + a.minSdk);
        infoRow(info, "支持 ABI", a.abis.isEmpty() ? "通用" : a.abis.toString());
        infoRow(info, "SHA-256", a.sha256.substring(0, 16) + "…");
        page.add(info);

        SettingsGroup actions = new SettingsGroup(this, null);
        final SettingRow install = new SettingRow(this, upToDate ? "打开" : "安装",
                upToDate ? "启动已安装应用。" : "下载后校验 SHA-256、包名与 APK 签名证书。");
        install.setTag(upToDate ? "btn-store-open" : "btn-store-install");
        install.setValue(upToDate ? "按 OK 打开" : "按 OK 安装");
        install.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (StoreCatalog.installedVersion(StoreActivity.this, a.pkg) >= a.versionCode
                        && StoreCatalog.installedVersion(StoreActivity.this, a.pkg) > 0) {
                    openInstalled(a.pkg);
                } else {
                    installApp(a, install);
                }
            }
        });
        actions.add(install);
        SettingRow back = new SettingRow(this, "返回列表", "回到商店首页。");
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showHome();
            }
        });
        actions.add(back);
        page.add(actions);

        state.showReady(page);
        install.post(new Runnable() {
            @Override
            public void run() {
                install.requestFocus();
            }
        });
    }

    private void openInstalled(String pkg) {
        try {
            android.content.pm.PackageManager pm = getPackageManager();
            Intent i = pm.getLeanbackLaunchIntentForPackage(pkg);
            if (i == null) {
                i = pm.getLaunchIntentForPackage(pkg);
            }
            if (i == null) {
                osd.toast("未找到该应用的启动入口");
                return;
            }
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Throwable t) {
            osd.toast("启动失败：" + t.getClass().getSimpleName());
        }
    }

    private void infoRow(SettingsGroup group, String title, String value) {
        SettingRow row = new SettingRow(this, title, null);
        row.setValue(value);
        row.setStatic(true);
        group.add(row);
    }

    private void installApp(final StoreCatalog.App a, final SettingRow row) {
        if (busy) {
            osd.toast("正在处理上一个安装任务");
            return;
        }
        busy = true;
        row.setValue("下载中…");
        final File target = new File(new File(getFilesDir(), "store_dl"), a.pkg + "-" + a.versionCode + ".apk");
        // Entire chain (download -> verify -> PackageInstaller session -> wait result) runs OFF the UI thread.
        io.execute(new Runnable() {
            @Override
            public void run() {
                String err = null;
                String statusText = null;
                Result installResult = null;
                try {
                    StoreCrypto.download(a.url, catalog.cdnHosts, catalog.tlsPinSha256, target, a.size);
                    postRowValue(a, "校验中…");
                    if (target.length() != a.size) {
                        target.delete();
                        throw new SecurityException("下载大小与目录不一致，已删除安装包");
                    }
                    String actual = StoreCrypto.sha256File(target);
                    if (!a.sha256.equalsIgnoreCase(actual)) {
                        target.delete();
                        throw new SecurityException("SHA-256 校验失败，已删除下载包");
                    }
                    android.content.pm.PackageInfo pi = getPackageManager().getPackageArchiveInfo(
                            target.getAbsolutePath(), android.content.pm.PackageManager.GET_SIGNATURES);
                    if (pi == null || !a.pkg.equals(pi.packageName)) {
                        target.delete();
                        throw new SecurityException("APK 包名与商店条目不符，已拒绝安装");
                    }
                    String signer = apkSignerSha256(target);
                    if (!StorePolicy.isHex64(a.signerSha256) || signer.length() == 0
                            || !a.signerSha256.equalsIgnoreCase(signer)) {
                        target.delete();
                        throw new SecurityException("APK 签名证书与目录不匹配，已删除下载包");
                    }
                    postRowValue(a, "正在安装…");
                    Map<String, Object> args = new java.util.LinkedHashMap<String, Object>();
                    args.put("path", target.getAbsolutePath());
                    installResult = ItvRuntime.get().invoke(Capability.SILENT_INSTALL, "install", args);
                    if (!installResult.isOk()) {
                        err = installResult.message;
                    }
                } catch (Throwable t) {
                    err = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
                }
                final String finalErr = err;
                final Result r = installResult;
                if (finalErr == null && r != null) {
                    if (Boolean.TRUE.equals(r.data.get("installed"))) {
                        target.delete();
                        ui.post(new Runnable() {
                            @Override
                            public void run() {
                                busy = false;
                                osd.toast("安装成功");
                                if (detailApp == a) {
                                    showDetail(a);
                                }
                            }
                        });
                    } else if (Boolean.TRUE.equals(r.data.get("pendingUserAction"))) {
                        pollUntilInstalled(a, target, 60);
                    } else {
                        target.delete();
                        postBusyDone(a, "安装结果未确认：" + r.message);
                    }
                } else {
                    postBusyDone(a, finalErr == null ? "安装失败" : finalErr);
                }
            }
        });
    }

    private void pollUntilInstalled(final StoreCatalog.App a, final File target, final int secondsLeft) {
        if (secondsLeft <= 0) {
            target.delete();
            postBusyDone(a, "确认超时，未完成安装");
            return;
        }
        ui.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (StoreCatalog.installedVersion(StoreActivity.this, a.pkg) >= a.versionCode
                        && StoreCatalog.installedVersion(StoreActivity.this, a.pkg) > 0) {
                    target.delete();
                    busy = false;
                    osd.toast("安装成功");
                    if (detailApp == a) {
                        showDetail(a);
                    }
                } else {
                    pollUntilInstalled(a, target, secondsLeft - 2);
                }
            }
        }, 2000);
    }

    private void postRowValue(final StoreCatalog.App a, final String value) {
        ui.post(new Runnable() {
            @Override
            public void run() {
                if (detailApp == a) {
                    renderInstallValue(value);
                }
            }
        });
    }

    private void renderInstallValue(String value) {
        android.view.View v = state.findViewWithTag("btn-store-install");
        if (v instanceof SettingRow) {
            ((SettingRow) v).setValue(value);
        }
    }

    private void postBusyDone(final StoreCatalog.App a, final String message) {
        targetFileDeleteQuietly();
        ui.post(new Runnable() {
            @Override
            public void run() {
                busy = false;
                if (detailApp == a) {
                    renderInstallValue("安装失败");
                }
                osd.toast(message);
            }
        });
    }

    private void targetFileDeleteQuietly() {
        File dir = new File(getFilesDir(), "store_dl");
        File[] fs = dir.listFiles();
        if (fs != null) {
            for (File f : fs) {
                f.delete();
            }
        }
    }

    @SuppressWarnings("deprecation")
    private String apkSignerSha256(File apk) {
        android.content.pm.PackageManager pm = getPackageManager();
        android.content.pm.PackageInfo pi = pm.getPackageArchiveInfo(apk.getAbsolutePath(),
                android.content.pm.PackageManager.GET_SIGNATURES);
        if (pi == null || pi.signatures == null || pi.signatures.length == 0) {
            return "";
        }
        return StoreCrypto.sha256Hex(pi.signatures[0].toByteArray());
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_IMPORT && resultCode == RESULT_OK && data != null && data.getData() != null) {
            final Uri uri = data.getData();
            io.execute(new Runnable() {
                @Override
                public void run() {
                    String msg;
                    try {
                        byte[] zipBytes = readZipBounded(getContentResolver().openInputStream(uri), StorePolicy.MAX_CATALOG_BYTES);
                        byte[] cat = null;
                        byte[] sig = null;
                        java.util.zip.ZipInputStream zis = new java.util.zip.ZipInputStream(
                                new java.io.ByteArrayInputStream(zipBytes));
                        java.util.zip.ZipEntry e;
                        while ((e = zis.getNextEntry()) != null) {
                            String n = e.getName();
                            if (n.endsWith("/")) {
                                continue;
                            }
                            // Exact top-level names only: a shadow catalog.json inside a nested dir
                            // must never be accepted as the signed catalog.
                            if (n.equals("catalog.json")) {
                                cat = readZipBounded(zis, StorePolicy.MAX_CATALOG_BYTES, false);
                            } else if (n.equals("catalog.sig")) {
                                sig = readZipBounded(zis, 65536, false);
                            }
                        }
                        zis.close();
                        String pem = new String(StoreCatalog.readAsset(StoreActivity.this, "store_public.pem"), "UTF-8");
                        boolean ok = cat != null && sig != null && StoreCrypto.verifyRsaSha256(cat, sig, pem);
                        if (!ok) {
                            msg = "U 盘目录签名无效，已拒绝导入（需包含 catalog.json 与 catalog.sig）";
                        } else {
                            writeImportFile("catalog_import.json", cat);
                            writeImportFile("catalog_import.sig", sig);
                            msg = "目录导入成功，已重新加载";
                        }
                    } catch (Throwable t) {
                        msg = "导入失败：" + t.getClass().getSimpleName();
                    }
                    final String text = msg;
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            osd.toast(text);
                            loadCatalog();
                        }
                    });
                }
            });
        }
    }

    private void writeImportFile(String name, byte[] data) throws Exception {
        FileOutputStream fo = new FileOutputStream(new File(getFilesDir(), name));
        try {
            fo.write(data);
        } finally {
            fo.close();
        }
    }

    private static byte[] readZipBounded(java.io.InputStream in, int maxBytes) throws Exception {
        return readZipBounded(in, maxBytes, true);
    }

    private static byte[] readZipBounded(java.io.InputStream in, int maxBytes, boolean closeIn) throws Exception {
        if (in == null) {
            throw new java.io.IOException("input stream null");
        }
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        int total = 0;
        try {
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > maxBytes) {
                    throw new java.io.IOException("导入文件超过大小上限");
                }
                bos.write(buf, 0, n);
            }
        } finally {
            if (closeIn) {
                try { in.close(); } catch (Exception ignored) { }
            }
        }
        return bos.toByteArray();
    }

    @Override
    public void onBackPressed() {
        if (busy) {
            osd.toast("正在安装，请稍候");
            return;
        }
        if (detailApp != null) {
            showHome();
            return;
        }
        super.onBackPressed();
    }

    @Override
    public boolean dispatchKeyEvent(android.view.KeyEvent event) {
        if (org.itv.ui.ItvKeys.handleMappedKey(this, event)) {
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    protected void onDestroy() {
        io.shutdownNow();
        super.onDestroy();
    }
}
