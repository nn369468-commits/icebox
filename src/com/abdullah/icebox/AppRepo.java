package com.abdullah.icebox;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Reads the installed applications and their live freeze state. */
final class AppRepo {

    private AppRepo() {
    }

    static List<AppEntry> loadAll(Context ctx) {
        PackageManager pm = ctx.getPackageManager();
        List<ApplicationInfo> infos = null;
        try {
            infos = pm.getInstalledApplications(PackageManager.MATCH_UNINSTALLED_PACKAGES);
        } catch (Throwable t) {
            infos = new ArrayList<ApplicationInfo>();
        }
        String self = ctx.getPackageName();
        ArrayList<AppEntry> out = new ArrayList<AppEntry>();
        for (int i = 0; i < infos.size(); i++) {
            ApplicationInfo ai = infos.get(i);
            if (ai == null || ai.packageName == null || self.equals(ai.packageName)) {
                continue;
            }
            String label = "";
            try {
                CharSequence cs = pm.getApplicationLabel(ai);
                if (cs != null) {
                    label = cs.toString().trim();
                }
            } catch (Throwable ignored) {
            }
            if (label.length() == 0) {
                label = ai.packageName;
            }
            AppEntry e = new AppEntry(ai.packageName, label, (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0);
            e.suspended = (ai.flags & ApplicationInfo.FLAG_SUSPENDED) != 0;
            e.disabled = !ai.enabled;
            e.launchable = hasLauncher(pm, ai.packageName);
            out.add(e);
        }
        sort(out);
        return out;
    }

    /** Launcher presence, counting disabled components so frozen apps stay visible. */
    static boolean hasLauncher(PackageManager pm, String pkg) {
        try {
            Intent i = new Intent(Intent.ACTION_MAIN);
            i.addCategory(Intent.CATEGORY_LAUNCHER);
            i.setPackage(pkg);
            List<ResolveInfo> ris = pm.queryIntentActivities(i,
                    PackageManager.MATCH_DISABLED_COMPONENTS | PackageManager.MATCH_UNINSTALLED_PACKAGES);
            return ris != null && ris.size() > 0;
        } catch (Throwable t) {
            return false;
        }
    }

    static void sort(List<AppEntry> list) {
        final Collator collator = Collator.getInstance(new Locale("ar"));
        Collections.sort(list, new Comparator<AppEntry>() {
            @Override
            public int compare(AppEntry a, AppEntry b) {
                if (a.frozen() != b.frozen()) {
                    return a.frozen() ? -1 : 1;
                }
                int r = collator.compare(a.label, b.label);
                return r != 0 ? r : a.pkg.compareTo(b.pkg);
            }
        });
    }

    static AppEntry find(List<AppEntry> list, String pkg) {
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).pkg.equals(pkg)) {
                return list.get(i);
            }
        }
        return null;
    }

    /** Re-reads one package state from PackageManager (fast, may lag a broadcast). */
    static void refreshState(Context ctx, AppEntry e) {
        try {
            ApplicationInfo ai = ctx.getPackageManager()
                    .getApplicationInfo(e.pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES);
            e.suspended = (ai.flags & ApplicationInfo.FLAG_SUSPENDED) != 0;
            e.disabled = !ai.enabled;
        } catch (Throwable ignored) {
        }
    }

    /** Bulk authoritative read of disabled packages: pm list packages -d */
    static Set<String> disabledFromPm() {
        HashSet<String> set = new HashSet<String>();
        RootShell.Out o = RootShell.run("/system/bin/pm list packages -d 2>/dev/null || /system/bin/cmd package list packages -d");
        if (!o.started) {
            return set;
        }
        String[] lines = o.text.split("\n");
        for (int i = 0; i < lines.length; i++) {
            String s = lines[i].trim();
            if (s.startsWith("package:")) {
                set.add(s.substring("package:".length()).trim());
            }
        }
        return set;
    }
}
