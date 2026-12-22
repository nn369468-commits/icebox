package com.abdullah.icebox;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Freezes and unfreezes packages through root, and guards critical packages. */
final class Freezer {

    static final String M_LIGHT = "light";
    static final String M_SUSPEND = "suspend";
    static final String M_HIDE = "hide";

    static final class Res {
        boolean ok;
        String mode = "";
        String cmd = "";
        String out = "";
        String why = "";
    }

    private static final HashMap<String, String> CRITICAL = new HashMap<String, String>();
    private static Set<String> sHomePackages = null;

    static {
        CRITICAL.put("android", "نواة النظام");
        CRITICAL.put("com.android.systemui", "واجهة النظام (شريط الحالة والتنبيهات)");
        CRITICAL.put("com.android.settings", "إعدادات النظام");
        CRITICAL.put("com.android.phone", "خدمات الاتصال والشريحة");
        CRITICAL.put("com.android.server.telecom", "المكالمات");
        CRITICAL.put("com.android.dialer", "تطبيق الاتصال");
        CRITICAL.put("com.google.android.dialer", "تطبيق الاتصال");
        CRITICAL.put("com.android.incallui", "واجهة المكالمات");
        CRITICAL.put("com.android.providers.telephony", "بيانات الاتصال والشريحة");
        CRITICAL.put("com.android.permissioncontroller", "إدارة صلاحيات التطبيقات");
        CRITICAL.put("com.google.android.permissioncontroller", "إدارة صلاحيات التطبيقات");
        CRITICAL.put("com.android.packageinstaller", "تثبيت التطبيقات");
        CRITICAL.put("com.google.android.packageinstaller", "تثبيت التطبيقات");
        CRITICAL.put("com.android.launcher3", "اللانشر");
        CRITICAL.put("com.coloros.launcher", "اللانشر");
        CRITICAL.put("com.oppo.launcher", "اللانشر");
        CRITICAL.put("com.realme.launcher", "اللانشر");
        CRITICAL.put("com.miui.home", "اللانشر");
        CRITICAL.put("com.sec.android.app.launcher", "اللانشر");
        CRITICAL.put("com.google.android.apps.nexuslauncher", "اللانشر");
        CRITICAL.put("com.tct.launcher", "اللانشر");
        CRITICAL.put("com.transsion.XOSLauncher", "اللانشر");
        CRITICAL.put("com.android.keychain", "شهادات النظام");
        CRITICAL.put("com.android.credentialmanager", "بيانات الدخول");
    }

    private Freezer() {
    }

    static String criticalReason(Context ctx, String pkg) {
        if (pkg == null || pkg.length() == 0) {
            return "اسم حزمة غير صالح";
        }
        if (pkg.equals(ctx.getPackageName())) {
            return "التطبيق نفسه";
        }
        String known = CRITICAL.get(pkg);
        if (known != null) {
            return known;
        }
        if (pkg.startsWith("com.android.systemui")) {
            return "واجهة النظام";
        }
        if (homePackages(ctx).contains(pkg)) {
            return "اللانشر (الشاشة الرئيسية)";
        }
        return null;
    }

    static synchronized Set<String> homePackages(Context ctx) {
        if (sHomePackages != null) {
            return sHomePackages;
        }
        HashSet<String> set = new HashSet<String>();
        try {
            Intent i = new Intent(Intent.ACTION_MAIN);
            i.addCategory(Intent.CATEGORY_HOME);
            List<ResolveInfo> list = ctx.getPackageManager().queryIntentActivities(i, 0);
            for (int k = 0; k < list.size(); k++) {
                ResolveInfo ri = list.get(k);
                if (ri != null && ri.activityInfo != null && ri.activityInfo.packageName != null) {
                    set.add(ri.activityInfo.packageName);
                }
            }
        } catch (Throwable ignored) {
        }
        sHomePackages = set;
        return set;
    }

    /** Fills {suspended, disabled, hidden} from one "User 0:" line; -1 means unknown. */
    private static void parseUserLine(String line, int[] st) {
        String t = line.trim();
        if (!t.startsWith("User 0:") && !t.startsWith("User 0 ")) {
            return;
        }
        if (t.contains("suspended=true")) {
            st[0] = 1;
        } else if (t.contains("suspended=false")) {
            st[0] = 0;
        }
        if (t.contains("hidden=true")) {
            st[2] = 1;
        } else if (t.contains("hidden=false")) {
            st[2] = 0;
        }
        int idx = t.indexOf("enabled=");
        if (idx >= 0) {
            int p = idx + "enabled=".length();
            StringBuilder num = new StringBuilder();
            while (p < t.length() && Character.isDigit(t.charAt(p))) {
                num.append(t.charAt(p));
                p++;
            }
            if (num.length() > 0) {
                int v = Integer.parseInt(num.toString());
                st[1] = (v >= 2 && v <= 4) ? 1 : 0;
            }
        }
    }

    /** Live state of one package: {suspended, disabled, hidden}. */
    static int[] rootState(String pkg) {
        int[] st = new int[]{-1, -1, -1, -1};
        RootShell.Out o = RootShell.run("/system/bin/dumpsys package '" + pkg + "' 2>/dev/null"
                + " | /system/bin/grep \"User 0:\"\n"
                + "/system/bin/cmd appops get '" + pkg + "' RUN_IN_BACKGROUND 2>/dev/null");
        if (!o.started) {
            return st;
        }
        String[] lines = o.text.split("\n");
        for (int i = 0; i < lines.length; i++) {
            String t = lines[i].trim();
            if (t.startsWith("RUN_IN_BACKGROUND:")) {
                st[3] = t.contains("ignore") ? 1 : 0;
            } else {
                parseUserLine(t, st);
            }
        }
        return st;
    }

    /** Live state for many packages in one root call. */
    static HashMap<String, int[]> statesFor(List<String> pkgs) {
        HashMap<String, int[]> out = new HashMap<String, int[]>();
        if (pkgs == null || pkgs.isEmpty()) {
            return out;
        }
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < pkgs.size(); i++) {
            String p = pkgs.get(i);
            b.append("echo \"##").append(p).append("\"\n");
            b.append("/system/bin/dumpsys package '").append(p).append("' 2>/dev/null | grep \"User 0:\"\n");
            b.append("/system/bin/cmd appops get '").append(p).append("' RUN_IN_BACKGROUND 2>/dev/null\n");
        }
        RootShell.Out o = RootShell.run(b.toString());
        if (!o.started) {
            return out;
        }
        String current = null;
        String[] lines = o.text.split("\n");
        for (int i = 0; i < lines.length; i++) {
            String t = lines[i].trim();
            if (t.startsWith("##")) {
                current = t.substring(2).trim();
                out.put(current, new int[]{-1, -1, -1, -1});
            } else if (current != null && t.length() > 0) {
                int[] st = out.get(current);
                if (st != null) {
                    if (t.startsWith("RUN_IN_BACKGROUND:")) {
                        st[3] = t.contains("ignore") ? 1 : 0;
                    } else {
                        parseUserLine(t, st);
                    }
                }
            }
        }
        return out;
    }

    /** Real state of every installed package in one dump: pkg -> {suspended, disabled, hidden, -1}. */
    static HashMap<String, int[]> scanAll() {
        HashMap<String, int[]> out = new HashMap<String, int[]>();
        RootShell.Out o = RootShell.run("/system/bin/dumpsys package 2>/dev/null"
                + " | /system/bin/grep -E \"Package \\[|User 0:\"");
        if (!o.started) {
            return out;
        }
        String current = null;
        String[] lines = o.text.split("\n");
        for (int i = 0; i < lines.length; i++) {
            String t = lines[i].trim();
            if (t.startsWith("Package [")) {
                int e = t.indexOf(']');
                current = e > 9 ? t.substring(9, e).trim() : null;
                if (current != null && current.length() > 0) {
                    out.put(current, new int[]{-1, -1, -1, -1});
                }
            } else if (current != null && (t.startsWith("User 0:") || t.startsWith("User 0 "))) {
                int[] st = out.get(current);
                if (st != null) {
                    parseUserLine(t, st);
                }
            }
        }
        return out;
    }

    static boolean isFrozen(Context ctx, String pkg, int[] st) {
        if (st != null && (st[0] == 1 || st[1] == 1 || st[2] == 1 || st[3] == 1)) {
            return true;
        }
        if (st != null && st[0] == 0 && st[1] == 0 && st[2] == 0 && st[3] == 0) {
            return false;
        }
        try {
            android.content.pm.ApplicationInfo ai = ctx.getPackageManager()
                    .getApplicationInfo(pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES);
            return (ai.flags & android.content.pm.ApplicationInfo.FLAG_SUSPENDED) != 0 || !ai.enabled;
        } catch (Throwable t) {
            return false;
        }
    }

    private static String header() {
        return "P=/system/bin/pm\n"
                + "C=/system/bin/cmd\n"
                + "A=/system/bin/am\n"
                + "t() {\n"
                + "  echo \"### $*\"\n"
                + "  \"$@\" 2>&1\n"
                + "  rc=$?\n"
                + "  echo \"rc=$rc\"\n"
                + "  return $rc\n"
                + "}\n";
    }

    /** light path: stops the app and blocks background starts, but leaves it enabled. */
    private static String lightScript(String pkg) {
        String q = "'" + pkg + "'";
        StringBuilder b = new StringBuilder(header());
        b.append("t $C appops set ").append(q).append(" RUN_IN_BACKGROUND ignore\n");
        b.append("t $C appops set ").append(q).append(" RUN_ANY_IN_BACKGROUND ignore\n");
        b.append("t $C appops set ").append(q).append(" WAKE_LOCK ignore\n");
        b.append("t $A force-stop ").append(q).append("\n");
        b.append("echo \"### DONE\"\n");
        b.append("exit 0\n");
        return b.toString();
    }

    /** suspend path: keeps the icon in the launcher, greyed out by the system. */
    private static String suspendScript(String pkg) {
        String q = "'" + pkg + "'";
        StringBuilder b = new StringBuilder(header());
        b.append("t $P suspend --user 0 ").append(q).append(" && exit 0\n");
        b.append("t $P suspend ").append(q).append(" && exit 0\n");
        b.append("t $C package suspend --user 0 ").append(q).append(" && exit 0\n");
        b.append("t $C package suspend ").append(q).append(" && exit 0\n");
        b.append("t $P disable-user --user 0 ").append(q).append(" && exit 0\n");
        b.append("t $C package disable-user --user 0 ").append(q).append(" && exit 0\n");
        b.append("t $P disable ").append(q).append(" && exit 0\n");
        b.append("echo \"### ALL_FAILED\"\n");
        b.append("exit 1\n");
        return b.toString();
    }

    /** hide path: takes the icon out of the phone's own app list. */
    private static String hideScript(String pkg) {
        String q = "'" + pkg + "'";
        StringBuilder b = new StringBuilder(header());
        b.append("t $P unsuspend --user 0 ").append(q).append("\n");
        b.append("t $P enable ").append(q).append("\n");
        b.append("t $P hide --user 0 ").append(q).append(" && exit 0\n");
        b.append("t $C package hide --user 0 ").append(q).append(" && exit 0\n");
        b.append("t $P disable-user --user 0 ").append(q).append(" && exit 0\n");
        b.append("t $C package disable-user --user 0 ").append(q).append(" && exit 0\n");
        b.append("echo \"### ALL_FAILED\"\n");
        b.append("exit 1\n");
        return b.toString();
    }

    private static String unfreezeScript(String pkg) {
        String q = "'" + pkg + "'";
        StringBuilder b = new StringBuilder(header());
        b.append("t $P unsuspend --user 0 ").append(q).append("\n");
        b.append("t $P unsuspend ").append(q).append("\n");
        b.append("t $C package unsuspend --user 0 ").append(q).append("\n");
        b.append("t $P unhide --user 0 ").append(q).append("\n");
        b.append("t $C package unhide --user 0 ").append(q).append("\n");
        b.append("t $P enable ").append(q).append("\n");
        b.append("t $C package enable ").append(q).append("\n");
        b.append("t $C appops set ").append(q).append(" RUN_IN_BACKGROUND allow\n");
        b.append("t $C appops set ").append(q).append(" RUN_ANY_IN_BACKGROUND allow\n");
        b.append("t $C appops set ").append(q).append(" WAKE_LOCK allow\n");
        b.append("t $A force-stop ").append(q).append("\n");
        b.append("echo \"### DONE\"\n");
        b.append("exit 0\n");
        return b.toString();
    }

    private static String lastStep(String log) {
        String found = "";
        String[] lines = log.split("\n");
        for (int i = 0; i < lines.length; i++) {
            String t = lines[i].trim();
            if (t.startsWith("### ")) {
                found = t.substring(4).trim();
            }
        }
        return found;
    }

    private static String modeOf(String step) {
        if (step.contains("hide")) {
            return "hide";
        }
        if (step.contains("suspend")) {
            return "suspend";
        }
        if (step.contains("disable")) {
            return "disable";
        }
        return "";
    }

    static Res setFrozen(Context ctx, String pkg, boolean freeze, String mode) {
        Res r = new Res();
        String script;
        if (!freeze) {
            script = unfreezeScript(pkg);
        } else if (M_LIGHT.equals(mode)) {
            script = lightScript(pkg);
        } else if (M_HIDE.equals(mode)) {
            script = hideScript(pkg);
        } else {
            script = suspendScript(pkg);
        }
        RootShell.Out o = RootShell.run(script);
        r.out = o.text.trim();
        sleep(500);
        int[] st = rootState(pkg);
        boolean frozen = isFrozen(ctx, pkg, st);
        String step = lastStep(o.text);
        if (freeze) {
            r.cmd = (step.length() == 0 || step.equals("ALL_FAILED")) ? mode : step;
            r.ok = frozen;
            if (M_LIGHT.equals(mode)) {
                r.mode = st[3] == 1 ? M_LIGHT : mode;
            } else {
                String detected = modeOf(step);
                r.mode = detected.length() == 0 ? mode : detected;
            }
            if (!r.ok) {
                r.why = o.started
                        ? "التغيير ما اتطبقش على التطبيق"
                        : "مش قادر أشغّل صلاحية التشغيل على الجهاز";
            }
        } else {
            r.cmd = "تفعيل";
            r.ok = !frozen;
            r.mode = "unfreeze";
            if (!r.ok) {
                r.why = "التطبيق لسه متوقف";
            }
        }
        return r;
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
        }
    }
}
