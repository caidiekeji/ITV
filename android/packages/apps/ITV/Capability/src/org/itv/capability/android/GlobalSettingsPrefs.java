package org.itv.capability.android;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.provider.Settings;

import java.util.Collections;
import java.util.Set;
import java.util.Map;

/**
 * Cross-package SharedPreferences facade backed by Settings.Global. All ITV APKs run as
 * privileged system apps with WRITE_SECURE_SETTINGS, so settings written by Settings
 * (overscan, screensaver timeout, remote key remap, setup-done flag) are read identically by
 * Launcher, SourceActivity and SetupActivity. Falls back to app-private prefs when unprivileged.
 */
public final class GlobalSettingsPrefs implements SharedPreferences {
    private static final String PREFIX = "itv_g_";
    private final ContentResolver cr;
    private final SharedPreferences fallback;

    public GlobalSettingsPrefs(Context app) {
        this.cr = app.getContentResolver();
        this.fallback = app.getSharedPreferences(ItvRuntime.PREFS, Context.MODE_PRIVATE);
    }

    private boolean write(String k, String v) {
        try {
            return Settings.Global.putString(cr, PREFIX + k, v);
        } catch (Throwable t) {
            return false;
        }
    }

    private String read(String k) {
        try {
            String v = Settings.Global.getString(cr, PREFIX + k);
            if (v != null) {
                return v;
            }
        } catch (Throwable ignored) {
            // unprivileged: fall back below
        }
        try {
            return fallback.getString(k, null);
        } catch (ClassCastException e) {
            return null;
        }
    }

    @Override
    public Map<String, ?> getAll() {
        return fallback.getAll();
    }

    @Override
    public String getString(String key, String defValue) {
        String v = read(key);
        return v == null ? defValue : v;
    }

    @Override
    public Set<String> getStringSet(String key, Set<String> defValues) {
        Set<String> s = fallback.getStringSet(key, defValues);
        return s == null ? null : Collections.unmodifiableSet(s);
    }

    @Override
    public int getInt(String key, int defValue) {
        String v = read(key);
        if (v == null) {
            return defValue;
        }
        try {
            return Integer.parseInt(v.trim());
        } catch (NumberFormatException e) {
            return defValue;
        }
    }

    @Override
    public long getLong(String key, long defValue) {
        String v = read(key);
        if (v == null) {
            return defValue;
        }
        try {
            return Long.parseLong(v.trim());
        } catch (NumberFormatException e) {
            return defValue;
        }
    }

    @Override
    public float getFloat(String key, float defValue) {
        String v = read(key);
        if (v == null) {
            return defValue;
        }
        try {
            return Float.parseFloat(v.trim());
        } catch (NumberFormatException e) {
            return defValue;
        }
    }

    @Override
    public boolean getBoolean(String key, boolean defValue) {
        String v = read(key);
        return v == null ? defValue : ("1".equals(v) || "true".equals(v));
    }

    @Override
    public boolean contains(String key) {
        String v;
        try {
            v = Settings.Global.getString(cr, PREFIX + key);
        } catch (Throwable t) {
            v = null;
        }
        return v != null || fallback.contains(key);
    }

    @Override
    public Editor edit() {
        return new Editor() {
            private final java.util.Map<String, String> puts = new java.util.HashMap<String, String>();
            private final java.util.Set<String> removes = new java.util.HashSet<String>();

            @Override
            public Editor putString(String key, String value) {
                puts.put(key, value == null ? "" : value);
                return this;
            }

            @Override
            public Editor putStringSet(String key, Set<String> values) {
                return this; // string sets are only used by fallback-local callers
            }

            @Override
            public Editor putInt(String key, int value) {
                puts.put(key, String.valueOf(value));
                return this;
            }

            @Override
            public Editor putLong(String key, long value) {
                puts.put(key, String.valueOf(value));
                return this;
            }

            @Override
            public Editor putFloat(String key, float value) {
                puts.put(key, String.valueOf(value));
                return this;
            }

            @Override
            public Editor putBoolean(String key, boolean value) {
                puts.put(key, value ? "1" : "0");
                return this;
            }

            @Override
            public Editor remove(String key) {
                removes.add(key);
                return this;
            }

            @Override
            public Editor clear() {
                fallback.edit().clear().apply();
                return this;
            }

            @Override
            public boolean commit() {
                SharedPreferences.Editor fe = fallback.edit();
                for (Map.Entry<String, String> en : puts.entrySet()) {
                    if (!write(en.getKey(), en.getValue())) {
                        fe.putString(en.getKey(), en.getValue());
                    } else {
                        fe.remove(en.getKey());
                    }
                }
                for (String key : removes) {
                    try { Settings.Global.putString(cr, PREFIX + key, null); } catch (Throwable ignored) { }
                    fe.remove(key);
                }
                return fe.commit();
            }

            @Override
            public void apply() {
                commit();
            }
        };
    }

    @Override
    public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener listener) {
        // cross-process Settings.Global changes are not broadcast via SharedPreferences listeners
    }

    @Override
    public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener listener) {
    }
}
