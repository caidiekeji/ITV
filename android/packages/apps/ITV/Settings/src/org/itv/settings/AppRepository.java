package org.itv.settings;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;

import org.itv.capability.AppVisibility;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Installed TV-visible apps for Settings -> 应用 (queries both LAUNCHER and LEANBACK_LAUNCHER). */
final class AppRepository {
    static final class Entry {
        final String label;
        final String pkg;
        final Drawable icon;

        Entry(String label, String pkg, Drawable icon) {
            this.label = label;
            this.pkg = pkg;
            this.icon = icon;
        }
    }

    private AppRepository() {
    }

    static List<Entry> load(Context ctx) {
        Map<String, Entry> map = new LinkedHashMap<String, Entry>();
        android.content.pm.PackageManager pm = ctx.getPackageManager();
        for (String cat : new String[]{Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER}) {
            Intent i = new Intent(Intent.ACTION_MAIN).addCategory(cat);
            List<ResolveInfo> list = pm.queryIntentActivities(i, 0);
            for (ResolveInfo ri : list) {
                if (ri.activityInfo == null) {
                    continue;
                }
                String pkg = ri.activityInfo.packageName;
                if (map.containsKey(pkg) || !AppVisibility.isManageableApp(pkg)
                        || "com.android.settings".equals(pkg)) {
                    continue; // ITVSettings is our settings UI; phone Settings must not show twice
                }
                String label;
                try {
                    label = String.valueOf(ri.loadLabel(pm));
                } catch (Throwable t) {
                    label = pkg;
                }
                map.put(pkg, new Entry(label, pkg, null));
            }
        }
        List<Entry> out = new ArrayList<Entry>(map.values());
        Collections.sort(out, new Comparator<Entry>() {
            @Override
            public int compare(Entry a, Entry b) {
                return a.label.compareToIgnoreCase(b.label);
            }
        });
        return out;
    }
}
