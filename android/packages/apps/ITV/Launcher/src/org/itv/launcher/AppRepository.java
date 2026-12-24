package org.itv.launcher;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Installed launchable apps (classic + leanback categories), deduped and sorted by label. */
final class AppRepository {
    static final class Entry {
        final String label;
        final String pkg;
        final String activity;
        final Drawable icon;

        Entry(String label, String pkg, String activity, Drawable icon) {
            this.label = label;
            this.pkg = pkg;
            this.activity = activity;
            this.icon = icon;
        }
    }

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
}