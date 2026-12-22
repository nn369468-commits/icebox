package com.abdullah.icebox;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

/** Shared preferences used by both the screen and the watcher service. */
final class Store {

    private Store() {
    }

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("icebox", Context.MODE_PRIVATE);
    }

    static String freezeMode(Context c) {
        String m = prefs(c).getString("freezeMode", null);
        if (m == null) {
            m = prefs(c).getBoolean("hideMode", false) ? Freezer.M_HIDE : Freezer.M_LIGHT;
        }
        return m;
    }

    static void setFreezeMode(Context c, String mode) {
        prefs(c).edit().putString("freezeMode", mode).commit();
    }

    static boolean afterUse(Context c) {
        return prefs(c).getBoolean("afterUse", false);
    }

    /** Entries are "package:epochMillis" so the watcher knows how long it has been open. */
    static List<String> temp(Context c) {
        ArrayList<String> out = new ArrayList<String>();
        Set<String> set = prefs(c).getStringSet("temp", null);
        if (set == null) {
            return out;
        }
        for (String s : set) {
            if (s != null && s.indexOf(':') > 0) {
                out.add(s);
            }
        }
        return out;
    }

    static boolean isTemp(Context c, String pkg) {
        List<String> list = temp(c);
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).startsWith(pkg + ":")) {
                return true;
            }
        }
        return false;
    }

    static void addTemp(Context c, String pkg, String mode) {
        HashSet<String> set = new HashSet<String>(temp(c));
        Iterator<String> it = set.iterator();
        while (it.hasNext()) {
            String s = it.next();
            if (s.startsWith(pkg + ":")) {
                it.remove();
            }
        }
        set.add(pkg + ":" + System.currentTimeMillis() + ":" + (mode == null ? "" : mode));
        prefs(c).edit().putStringSet("temp", set).commit();
    }

    /** The freeze mode the package was in when it was activated. */
    static String tempMode(Context c, String pkg) {
        List<String> list = temp(c);
        for (int i = 0; i < list.size(); i++) {
            String s = list.get(i);
            if (s.startsWith(pkg + ":")) {
                String[] parts = s.split(":");
                if (parts.length >= 3 && parts[2].length() > 0) {
                    return parts[2];
                }
            }
        }
        return null;
    }

    static void removeTemp(Context c, String pkg) {
        HashSet<String> set = new HashSet<String>(temp(c));
        Iterator<String> it = set.iterator();
        boolean changed = false;
        while (it.hasNext()) {
            String s = it.next();
            if (s.startsWith(pkg + ":")) {
                it.remove();
                changed = true;
            }
        }
        if (changed) {
            prefs(c).edit().putStringSet("temp", set).commit();
        }
    }

    static void clearTemp(Context c) {
        prefs(c).edit().remove("temp").commit();
    }

    /** When the package was first seen outside the foreground. */
    static long outSince(Context c, String pkg) {
        return prefs(c).getLong("out_" + pkg, 0L);
    }

    static void markOut(Context c, String pkg) {
        if (outSince(c, pkg) == 0L) {
            prefs(c).edit().putLong("out_" + pkg, System.currentTimeMillis()).commit();
        }
    }

    static void clearOut(Context c, String pkg) {
        prefs(c).edit().remove("out_" + pkg).commit();
    }

    static void setLastFreeze(Context c, String pkg, boolean ok) {
        prefs(c).edit().putString("lastPkg", pkg)
                .putLong("lastMs", System.currentTimeMillis())
                .putBoolean("lastOk", ok).commit();
    }

    static String lastPkg(Context c) {
        return prefs(c).getString("lastPkg", "");
    }

    static long lastMs(Context c) {
        return prefs(c).getLong("lastMs", 0L);
    }

    static boolean lastOk(Context c) {
        return prefs(c).getBoolean("lastOk", false);
    }
}
