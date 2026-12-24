package org.itv.launcher;

import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;

import org.itv.ui.Itv;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Installed launchable apps (classic + leanback categories), deduped and sorted by label.
 * Also owns the two home-screen shelves:
 *  - recommended(): curated ITV services first (one-line description + system badge), then the
 *    rest of the installed apps, so the row is never empty on a stock-AOSP-only device;
 *  - frequent(): "常用应用" ranking = launcher-observed launch counts (itv prefs, no permission)
 *    merged with system foreground usage (UsageStatsManager, PACKAGE_USAGE_STATS granted to the
 *    privileged launcher on the ITV image). Fresh device has no usage data, so ranking falls back
 *    to the curated ITV order (same model as 当贝桌面的常用应用 / Google TV "Your apps" row).
 */
final class AppRepository {
    static final class Entry {
        final String label;
        final String pkg;
        final String activity;
        final Drawable icon;
        final String desc;
        final boolean system;

        Entry(String label, String pkg, String activity, Drawable icon) {
            this.label = label;
            this.pkg = pkg;
            this.activity = activity;
            this.icon = icon;
            this.desc = DESCRIPTIONS.get(pkg);
            this.system = pkg != null && pkg.startsWith("org.itv.");
        }
    }

    /** Curated order for the recommended shelf and the cold-start fallback of 常用应用. */
    static final String[] CURATED = {
            "org.itv.ota", "org.itv.store", "org.itv.settings",
            "org.itv.maintainer", "org.itv.diag", "org.itv.setup"
    };

    private static final Map<String, String> DESCRIPTIONS = new HashMap<String, String>();

    static {
        DESCRIPTIONS.put("org.itv.ota", "校验签名后安装系统升级包");
        DESCRIPTIONS.put("org.itv.store", "已签名应用目录 · 无账号无广告");
        DESCRIPTIONS.put("org.itv.settings", "网络 · 显示 · 声音 · 系统");
        DESCRIPTIONS.put("org.itv.maintainer", "守护服务与一键自愈");
        DESCRIPTIONS.put("org.itv.diag", "设备信息与诊断包导出");
        DESCRIPTIONS.put("org.itv.setup", "5 步完成首启配置");
    }

    /** Foreground time below this per bucket is treated as boot noise, not usage. */
    private static final long USAGE_NOISE_MS = 60L * 1000L;

    private AppRepository() {
    }

    static List<Entry> load(Context ctx) {
        PackageManager pm = ctx.getPackageManager();
        Map<String, Entry> byKey = new LinkedHashMap<String, Entry>();
        collect(ctx, pm, new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), byKey);
        collect(ctx, pm, new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER), byKey);
        List<Entry> out = new ArrayList<Entry>(byKey.values());
        Collections.sort(out, new Comparator<Entry>() {
            @Override
            public int compare(Entry a, Entry b) {
                return a.label.compareToIgnoreCase(b.label);
            }
        });
        return out;
    }

    private static void collect(Context ctx, PackageManager pm, Intent intent, Map<String, Entry> out) {
        List<ResolveInfo> list;
        try {
            list = pm.queryIntentActivities(intent, 0);
        } catch (Throwable t) {
            return;
        }
        for (ResolveInfo ri : list) {
            if (ri.activityInfo == null || ctx.getPackageName().equals(ri.activityInfo.packageName)) {
                continue;
            }
            String key = ri.activityInfo.packageName + "/" + ri.activityInfo.name;
            if (out.containsKey(key)) {
                continue;
            }
            CharSequence label = ri.loadLabel(pm);
            Drawable icon;
            try {
                icon = ri.loadIcon(pm);
            } catch (Throwable t) {
                icon = null;
            }
            out.put(key, new Entry(String.valueOf(label), ri.activityInfo.packageName, ri.activityInfo.name, icon));
        }
    }

    static Intent launchIntent(Entry e) {
        Intent i = new Intent(Intent.ACTION_MAIN);
        i.addCategory(Intent.CATEGORY_LAUNCHER);
        i.setClassName(e.pkg, e.activity);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        return i;
    }

    static String description(Entry e) {
        return e.desc != null ? e.desc : (e.system ? "系统应用" : "已安装应用");
    }

    /** Recommended shelf: curated ITV services in order, then the other apps; at most limit. */
    static List<Entry> recommended(List<Entry> all, int limit) {
        List<Entry> out = new ArrayList<Entry>(limit);
        for (String pkg : CURATED) {
            for (Entry e : all) {
                if (e.pkg.equals(pkg) && !out.contains(e)) {
                    out.add(e);
                    break;
                }
            }
        }
        for (Entry e : all) {
            if (out.size() >= limit) {
                break;
            }
            if (!out.contains(e)) {
                out.add(e);
            }
        }
        return out.size() > limit ? out.subList(0, limit) : out;
    }

    /**
     * 常用应用 ranking. Score (ms-equivalent): launcher launches * 10 min + system foreground time
     * over the last 14 days, where foreground time only counts once an app passed 60 s in a
     * bucket — every boot accumulates a few seconds on com.android.settings (FallbackHome runs
     * before the HOME activity resolves), and a few ms in AOSP Settings must not push a curated
     * ITV service out of the shelf. Ties (fresh device) resolve by curated ITV rank, then label.
     */
    @SuppressWarnings("deprecation")
    static List<Entry> frequent(Context ctx, List<Entry> all, int limit) {
        SharedPreferences sp = ctx.getSharedPreferences(Itv.PREFS, Context.MODE_PRIVATE);
        final Map<String, Long> score = new HashMap<String, Long>();
        final Map<String, Long> last = new HashMap<String, Long>();
        for (Entry e : all) {
            int c = sp.getInt("launch_count_" + e.pkg, 0);
            long t = sp.getLong("launch_last_" + e.pkg, 0L);
            score.put(e.pkg, Long.valueOf(c * 10L * 60L * 1000L));
            last.put(e.pkg, Long.valueOf(t));
        }
        try {
            UsageStatsManager usm = (UsageStatsManager) ctx.getSystemService(Context.USAGE_STATS_SERVICE);
            long now = System.currentTimeMillis();
            List<UsageStats> stats = usm == null ? null
                    : usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, now - 14L * 24L * 3600L * 1000L, now);
            if (stats != null) {
                for (UsageStats u : stats) {
                    long fg = u.getTotalTimeInForeground();
                    if (fg >= USAGE_NOISE_MS) {
                        Long old = score.get(u.getPackageName());
                        if (old != null) {
                            score.put(u.getPackageName(), Long.valueOf(old.longValue() + fg));
                        }
                        Long prev = last.get(u.getPackageName());
                        if (prev != null && u.getLastTimeUsed() > prev.longValue()) {
                            last.put(u.getPackageName(), Long.valueOf(u.getLastTimeUsed()));
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
            // No usage access on this build (plain AOSP / unprivileged install): launch counts only.
        }
        List<Entry> sorted = new ArrayList<Entry>(all);
        Collections.sort(sorted, new Comparator<Entry>() {
            @Override
            public int compare(Entry a, Entry b) {
                int s = Long.compare(score.get(b.pkg).longValue(), score.get(a.pkg).longValue());
                if (s != 0) {
                    return s;
                }
                int l = Long.compare(last.get(b.pkg).longValue(), last.get(a.pkg).longValue());
                if (l != 0) {
                    return l;
                }
                int r = curatedRank(a.pkg) - curatedRank(b.pkg);
                if (r != 0) {
                    return r;
                }
                return a.label.compareToIgnoreCase(b.label);
            }
        });
        return sorted.size() > limit ? sorted.subList(0, limit) : sorted;
    }

    private static int curatedRank(String pkg) {
        for (int i = 0; i < CURATED.length; i++) {
            if (CURATED[i].equals(pkg)) {
                return i;
            }
        }
        return CURATED.length;
    }

    static void recordLaunch(Context ctx, Entry e) {
        SharedPreferences sp = ctx.getSharedPreferences(Itv.PREFS, Context.MODE_PRIVATE);
        sp.edit()
                .putInt("launch_count_" + e.pkg, sp.getInt("launch_count_" + e.pkg, 0) + 1)
                .putLong("launch_last_" + e.pkg, System.currentTimeMillis())
                .apply();
    }
}