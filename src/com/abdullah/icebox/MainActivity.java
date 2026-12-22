package com.abdullah.icebox;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Semi transparent panel listing the frozen apps, freezing them through root. */
public class MainActivity extends Activity {

    static final String VERSION = "1.0.11";

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());

    private final ArrayList<AppEntry> allApps = new ArrayList<AppEntry>();
    private final HashSet<String> ours = new HashSet<String>();
    private final HashMap<String, String> modes = new HashMap<String, String>();
    private final HashMap<String, String> labels = new HashMap<String, String>();

    private GridAdapter adapter;
    private GridView grid;
    private TextView subtitle;
    private TextView rootChip;
    private TextView footer;
    private TextView watchLine;
    private TextView modeNote;
    private TextView tabDeep;
    private TextView tabLight;
    private LinearLayout bottomBar;
    private TextView bottomCount;

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            updateWatchLine();
            ui.postDelayed(this, 1000);
        }
    };

    private boolean selectionMode = false;
    private String freezeMode = Freezer.M_LIGHT;
    private boolean afterUse = false;
    private boolean deepTab = true;
    private boolean loaded = false;

    private SharedPreferences prefs;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Window w = getWindow();
        w.setStatusBarColor(0x33000000);
        w.setNavigationBarColor(0x33000000);

        prefs = getSharedPreferences("icebox", MODE_PRIVATE);
        freezeMode = Store.freezeMode(this);
        prefs.edit().putString("freezeMode", freezeMode).commit();
        afterUse = prefs.getBoolean("afterUse", false);
        deepTab = prefs.getBoolean("deepTab", true);
        Set<String> savedOurs = prefs.getStringSet("ours", null);
        if (savedOurs != null) {
            ours.addAll(savedOurs);
        }
        Set<String> savedModes = prefs.getStringSet("modes", null);
        if (savedModes != null) {
            for (String s : savedModes) {
                int i = s.indexOf('=');
                if (i > 0) {
                    modes.put(s.substring(0, i), s.substring(i + 1));
                }
            }
        }
        Set<String> savedLabels = prefs.getStringSet("labels", null);
        if (savedLabels != null) {
            for (String s : savedLabels) {
                int i = s.indexOf('=');
                if (i > 0) {
                    labels.put(s.substring(0, i), s.substring(i + 1));
                }
            }
        }
        RootShell.setSuPath(prefs.getString("suPath", null));

        setContentView(buildUi());

        checkRoot();
        reloadApps();
        if (afterUse && !Store.temp(this).isEmpty()) {
            startWatcher();
        }
        if (!prefs.getBoolean("hintShown", false)) {
            prefs.edit().putBoolean("hintShown", true).commit();
            toast("دوس على المتجمّد وهتلاقي «تفعيل»، والضغط المطوّل للتحديد المتعدد");
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        ui.post(ticker);
        if (loaded) {
            refreshStatesOnly();
        }
    }

    @Override
    protected void onPause() {
        ui.removeCallbacks(ticker);
        super.onPause();
    }

    private View buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.setBackground(Ui.background());

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        root.addView(col, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        FrameLayout header = new FrameLayout(this);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.topMargin = Ui.dp(this, 18);
        col.addView(header, hlp);

        TextView title = Ui.text(this, "أداة التجميد", 20, Ui.TEXT);
        title.setGravity(Gravity.CENTER);
        header.addView(title, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView overflow = Ui.text(this, "⋮", 24, Ui.TEXT);
        overflow.setGravity(Gravity.CENTER);
        overflow.setBackground(Ui.rounded(0x1AFFFFFF, Ui.dp(this, 20)));
        FrameLayout.LayoutParams olp = new FrameLayout.LayoutParams(Ui.dp(this, 40), Ui.dp(this, 40));
        olp.gravity = Gravity.END | Gravity.CENTER_VERTICAL;
        olp.rightMargin = Ui.dp(this, 12);
        header.addView(overflow, olp);
        overflow.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showMenu(v);
            }
        });

        subtitle = Ui.text(this, "", 12, Ui.TEXT_DIM);
        subtitle.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.dp(this, 4);
        col.addView(subtitle, slp);

        rootChip = Ui.text(this, "بجهّز…", 11, Ui.TEXT_DIM);
        rootChip.setSingleLine(true);
        rootChip.setMaxLines(1);
        rootChip.setEllipsize(android.text.TextUtils.TruncateAt.END);
        rootChip.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 26));
        clp.gravity = Gravity.CENTER_HORIZONTAL;
        clp.topMargin = Ui.dp(this, 8);
        clp.leftMargin = Ui.dp(this, 16);
        clp.rightMargin = Ui.dp(this, 16);
        rootChip.setPadding(Ui.dp(this, 10), 0, Ui.dp(this, 10), 0);
        rootChip.setBackground(Ui.rounded(0x1AFFFFFF, Ui.dp(this, 20)));
        col.addView(rootChip, clp);
        rootChip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showStatusInfo();
            }
        });

        watchLine = Ui.text(this, "", 9.5f, 0x99FFFFFF);
        watchLine.setMaxLines(2);
        watchLine.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wlp.topMargin = Ui.dp(this, 6);
        wlp.leftMargin = Ui.dp(this, 16);
        wlp.rightMargin = Ui.dp(this, 16);
        col.addView(watchLine, wlp);

        LinearLayout tabRow = new LinearLayout(this);
        tabRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams trlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        trlp.topMargin = Ui.dp(this, 10);
        trlp.leftMargin = Ui.dp(this, 12);
        trlp.rightMargin = Ui.dp(this, 12);
        col.addView(tabRow, trlp);
        tabDeep = Ui.text(this, "تجميد عميق (0)", 12.5f, Ui.TEXT);
        tabLight = Ui.text(this, "تجميد خفيف (0)", 12.5f, Ui.TEXT_DIM);
        TextView[] tabViews = new TextView[]{tabDeep, tabLight};
        for (int ti = 0; ti < tabViews.length; ti++) {
            final boolean deep = ti == 0;
            TextView t = tabViews[ti];
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, Ui.dp(this, 7), 0, Ui.dp(this, 7));
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (ti == 1) {
                tlp.leftMargin = Ui.dp(this, 8);
            }
            tabRow.addView(t, tlp);
            t.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    setTab(deep);
                }
            });
        }

        modeNote = Ui.text(this, "التجميد الخفيف بيوقف التطبيق، بس مش بيمنع إشعاراته أو خدماته",
                9, 0x80FFFFFF);
        modeNote.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.leftMargin = Ui.dp(this, 16);
        nlp.rightMargin = Ui.dp(this, 16);
        col.addView(modeNote, nlp);

        grid = new GridView(this);
        grid.setNumColumns(4);
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setHorizontalSpacing(Ui.dp(this, 2));
        grid.setVerticalSpacing(Ui.dp(this, 4));
        grid.setPadding(Ui.dp(this, 8), Ui.dp(this, 14), Ui.dp(this, 8), Ui.dp(this, 8));
        grid.setClipToPadding(false);
        grid.setVerticalScrollBarEnabled(false);
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        col.addView(grid, glp);
        adapter = new GridAdapter(this);
        grid.setAdapter(adapter);
        grid.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                Object o = adapter.getItem(position);
                if (o instanceof AppEntry) {
                    onTileTap((AppEntry) o);
                }
            }
        });
        grid.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override
            public boolean onItemLongClick(AdapterView<?> parent, View view, int position, long id) {
                Object o = adapter.getItem(position);
                if (o instanceof AppEntry && !GridAdapter.PKG_ADD.equals(((AppEntry) o).pkg)) {
                    enterSelection((AppEntry) o);
                    return true;
                }
                return false;
            }
        });

        footer = Ui.text(this, "", 10.5f, Ui.TEXT_DIM);
        footer.setGravity(Gravity.CENTER);
        footer.setPadding(Ui.dp(this, 12), Ui.dp(this, 2), Ui.dp(this, 12), Ui.dp(this, 10));
        col.addView(footer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        bottomBar = new LinearLayout(this);
        bottomBar.setOrientation(LinearLayout.VERTICAL);
        bottomBar.setPadding(Ui.dp(this, 10), Ui.dp(this, 8), Ui.dp(this, 10), Ui.dp(this, 12));
        bottomBar.setBackgroundColor(0x66000000);
        bottomBar.setVisibility(View.GONE);
        col.addView(bottomBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        row1.setGravity(Gravity.CENTER_VERTICAL);
        bottomBar.addView(row1, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        bottomCount = Ui.text(this, "محدد: 0", 12, Ui.TEXT);
        bottomCount.setPadding(Ui.dp(this, 6), 0, Ui.dp(this, 6), 0);
        LinearLayout.LayoutParams bclp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bclp.weight = 1f;
        row1.addView(bottomCount, bclp);
        row1.addView(smallButton("إلغاء", 0x33FFFFFF, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                exitSelection();
            }
        }));

        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams r2lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        r2lp.topMargin = Ui.dp(this, 6);
        bottomBar.addView(row2, r2lp);

        Button toLight = smallButton("نقل لخفيف", Ui.ACCENT_BLUE, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                moveBatch(Freezer.M_LIGHT);
            }
        });
        Button toDeep = smallButton("نقل لعميق", 0xFFF2A33C, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                moveBatch(modeForTab(true));
            }
        });
        Button act = smallButton("تفعيل", Ui.ACCENT, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                runBatch();
            }
        });
        row2.addView(toLight, weightedButton());
        row2.addView(toDeep, weightedButton());
        row2.addView(act, weightedButton());

        return root;
    }

    private Button smallButton(String label, int color, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(12);
        b.setTextColor(color == 0x33FFFFFF ? Ui.TEXT : 0xFF06131F);
        b.setBackground(Ui.rounded(color, Ui.dp(this, 18)));
        b.setPadding(Ui.dp(this, 14), 0, Ui.dp(this, 14), 0);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(this, 36));
        lp.leftMargin = Ui.dp(this, 6);
        b.setLayoutParams(lp);
        b.setOnClickListener(l);
        return b;
    }

    private LinearLayout.LayoutParams weightedButton() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(this, 36), 1f);
        lp.leftMargin = Ui.dp(this, 4);
        return lp;
    }

    // ---------------------------------------------------------------- data

    private void checkRoot() {
        worker.execute(new Runnable() {
            @Override
            public void run() {
                final RootShell.Out o = RootShell.checkRoot();
                final boolean ok = o.ok() && o.text.contains("uid=0");
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (ok) {
                            prefs.edit().putString("suPath", RootShell.suPath()).commit();
                            rootChip.setText("جاهز");
                            rootChip.setTextColor(Ui.ACCENT);
                            rootChip.setBackground(Ui.rounded(0x2635D07F, Ui.dp(MainActivity.this, 20)));
                        } else {
                            rootChip.setText(o.timedOut()
                                    ? "بيستنى موافقتك — اضغط للتفاصيل"
                                    : "مش جاهز — اضغط للتفاصيل");
                            rootChip.setTextColor(0xFFFF8A80);
                            rootChip.setBackground(Ui.rounded(0x26FF5252, Ui.dp(MainActivity.this, 20)));
                        }
                    }
                });
            }
        });
    }

    private void reloadApps() {
        setFooter("بقرأ التطبيقات المثبتة…");
        worker.execute(new Runnable() {
            @Override
            public void run() {
                final List<AppEntry> list = AppRepo.loadAll(MainActivity.this);
                final HashMap<String, int[]> scan = Freezer.scanAll();
                final HashMap<String, int[]> mine = Freezer.statesFor(new ArrayList<String>(ours));
                for (int i = 0; i < list.size(); i++) {
                    AppEntry e = list.get(i);
                    int[] st = scan.get(e.pkg);
                    if (st != null) {
                        if (st[0] >= 0) {
                            e.suspended = st[0] == 1;
                        }
                        if (st[1] >= 0) {
                            e.disabled = st[1] == 1;
                        }
                        if (st[2] >= 0) {
                            e.hidden = st[2] == 1;
                        }
                    }
                    int[] lm = mine.get(e.pkg);
                    if (lm != null && lm[3] >= 0) {
                        e.light = lm[3] == 1;
                    }
                }
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        allApps.clear();
                        allApps.addAll(list);
                        loaded = true;
                        int before = ours.size();
                        Iterator<String> it = ours.iterator();
                        while (it.hasNext()) {
                            String p = it.next();
                            int[] lm = mine.get(p);
                            boolean known = lm != null
                                    && (lm[0] >= 0 || lm[1] >= 0 || lm[2] >= 0 || lm[3] >= 0);
                            boolean frozen = known
                                    && (lm[0] == 1 || lm[1] == 1 || lm[2] == 1 || lm[3] == 1);
                            if (known && !frozen && !Store.isTemp(MainActivity.this, p)) {
                                it.remove();
                                modes.remove(p);
                                labels.remove(p);
                            }
                        }
                        if (ours.size() != before) {
                            saveOurs();
                            saveLabels();
                        }
                        refreshGrid();
                        setFooter("التطبيقات المثبتة: " + allApps.size() + " · الوضع: " + modeLabel());
                    }
                });
            }
        });
    }

    private void refreshStatesOnly() {
        final List<String> mine = new ArrayList<String>(ours);
        worker.execute(new Runnable() {
            @Override
            public void run() {
                final HashMap<String, int[]> states = Freezer.statesFor(mine);
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        applyStates(states);
                        refreshGrid();
                    }
                });
            }
        });
    }

    private void applyStates(HashMap<String, int[]> states) {
        for (int i = 0; i < allApps.size(); i++) {
            AppEntry e = allApps.get(i);
            int[] st = states.get(e.pkg);
            if (st == null) {
                continue;
            }
            if (st[0] >= 0) {
                e.suspended = st[0] == 1;
            }
            if (st[1] >= 0) {
                e.disabled = st[1] == 1;
            }
            if (st[2] >= 0) {
                e.hidden = st[2] == 1;
            }
            if (st[3] >= 0) {
                e.light = st[3] == 1;
            }
        }
    }

    private void refreshOneState(AppEntry e) {
        int[] st = Freezer.rootState(e.pkg);
        if (st[0] >= 0) {
            e.suspended = st[0] == 1;
        }
        if (st[1] >= 0) {
            e.disabled = st[1] == 1;
        }
        if (st[2] >= 0) {
            e.hidden = st[2] == 1;
        }
        if (st[3] >= 0) {
            e.light = st[3] == 1;
        }
    }

    private boolean isDeep(AppEntry e) {
        if (e.ours) {
            String m = modes.get(e.pkg);
            if (Freezer.M_LIGHT.equals(m)) {
                return false;
            }
            if (m != null && (m.equals(Freezer.M_SUSPEND) || m.equals(Freezer.M_HIDE)
                    || m.equals("disable"))) {
                return true;
            }
        }
        if (e.hidden || e.suspended || e.disabled) {
            return true;
        }
        if (e.light) {
            return false;
        }
        return true;
    }

    private String modeForTab(boolean deep) {
        if (!deep) {
            return Freezer.M_LIGHT;
        }
        return Freezer.M_HIDE.equals(freezeMode) ? Freezer.M_HIDE : Freezer.M_SUSPEND;
    }

    private void setTab(boolean deep) {
        if (deepTab == deep) {
            return;
        }
        deepTab = deep;
        prefs.edit().putBoolean("deepTab", deep).commit();
        refreshGrid();
    }

    private void updateTabs(int deepCount, int lightCount) {
        if (tabDeep == null) {
            return;
        }
        tabDeep.setText("تجميد عميق (" + deepCount + ")");
        tabLight.setText("تجميد خفيف (" + lightCount + ")");
        tabDeep.setTextColor(deepTab ? Ui.TEXT : Ui.TEXT_DIM);
        tabLight.setTextColor(deepTab ? Ui.TEXT_DIM : Ui.TEXT);
        tabDeep.setBackground(deepTab ? Ui.rounded(0x33FFFFFF, Ui.dp(this, 16)) : null);
        tabLight.setBackground(deepTab ? null : Ui.rounded(0x33FFFFFF, Ui.dp(this, 16)));
    }

    private void refreshGrid() {
        ArrayList<AppEntry> all = new ArrayList<AppEntry>();
        Iterator<String> it = ours.iterator();
        while (it.hasNext()) {
            String p = it.next();
            AppEntry e = AppRepo.find(allApps, p);
            if (e == null) {
                String known = labels.get(p);
                e = new AppEntry(p, known == null ? p : known, false);
                e.hidden = true;
                allApps.add(e);
            }
            e.ours = true;
            e.tempOpen = Store.isTemp(this, p);
            if (e.frozen() || e.tempOpen) {
                all.add(e);
            }
        }
        for (int i = 0; i < allApps.size(); i++) {
            AppEntry e = allApps.get(i);
            if (ours.contains(e.pkg) || !e.frozen()) {
                continue;
            }
            if (!e.launchable && e.system) {
                continue;
            }
            e.ours = false;
            e.tempOpen = false;
            all.add(e);
        }

        int deepCount = 0;
        int lightCount = 0;
        ArrayList<AppEntry> visible = new ArrayList<AppEntry>();
        for (int i = 0; i < all.size(); i++) {
            AppEntry e = all.get(i);
            boolean deep = isDeep(e);
            if (deep) {
                deepCount++;
            } else {
                lightCount++;
            }
            if (deep == deepTab) {
                visible.add(e);
            }
        }
        final java.text.Collator collator = java.text.Collator.getInstance(new java.util.Locale("ar"));
        java.util.Collections.sort(visible, new java.util.Comparator<AppEntry>() {
            @Override
            public int compare(AppEntry a, AppEntry b) {
                if (a.ours != b.ours) {
                    return a.ours ? -1 : 1;
                }
                int r = collator.compare(a.label, b.label);
                return r != 0 ? r : a.pkg.compareTo(b.pkg);
            }
        });
        visible.add(new AppEntry(GridAdapter.PKG_ADD, "إضافة", false));
        adapter.setItems(visible);
        updateTabs(deepCount, lightCount);
        updateHeader();
        updateBottomBar();
        if (visible.size() <= 1) {
            setFooter("مفيش تطبيقات في " + (deepTab ? "التجميد العميق" : "التجميد الخفيف")
                    + " — دوس «+» عشان تضيف");
        }
    }

    private String modeLabel() {
        if (Freezer.M_HIDE.equals(freezeMode)) {
            return "إخفاء";
        }
        if (Freezer.M_SUSPEND.equals(freezeMode)) {
            return "تعليق";
        }
        return "خفيف";
    }

    private void updateHeader() {
        List<AppEntry> items = adapter.items();
        int mine = 0;
        int ext = 0;
        for (int i = 0; i < items.size(); i++) {
            AppEntry e = items.get(i);
            if (GridAdapter.PKG_ADD.equals(e.pkg)) {
                continue;
            }
            if (e.ours) {
                mine++;
            } else {
                ext++;
            }
        }
        subtitle.setText("متوقّف: " + (mine + ext) + " (منهم " + ext + " من برّه)"
                + "  ·  مؤقتًا: " + Store.temp(this).size()
                + "  ·  " + modeLabel() + (afterUse ? " · بعد الاستخدام" : ""));
        if (modeNote != null) {
            modeNote.setVisibility(Freezer.M_LIGHT.equals(freezeMode) ? View.VISIBLE : View.GONE);
        }
    }

    private void updateBottomBar() {
        if (!selectionMode) {
            bottomBar.setVisibility(View.GONE);
            return;
        }
        bottomBar.setVisibility(View.VISIBLE);
        int n = 0;
        List<AppEntry> items = adapter.items();
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).selected) {
                n++;
            }
        }
        bottomCount.setText("محدد: " + n);
    }

    private void saveOurs() {
        prefs.edit().putStringSet("ours", new HashSet<String>(ours)).commit();
        saveModes();
    }

    private void saveLabels() {
        HashSet<String> set = new HashSet<String>();
        Iterator<String> it = labels.keySet().iterator();
        while (it.hasNext()) {
            String p = it.next();
            set.add(p + "=" + labels.get(p));
        }
        prefs.edit().putStringSet("labels", set).commit();
    }

    private void saveModes() {
        HashSet<String> set = new HashSet<String>();
        Iterator<String> it = modes.keySet().iterator();
        while (it.hasNext()) {
            String p = it.next();
            set.add(p + "=" + modes.get(p));
        }
        prefs.edit().putStringSet("modes", set).commit();
    }

    // ---------------------------------------------------------------- actions

    private void onTileTap(AppEntry e) {
        if (GridAdapter.PKG_ADD.equals(e.pkg)) {
            showPicker(false, false);
            return;
        }
        if (selectionMode) {
            e.selected = !e.selected;
            adapter.notifyDataSetChanged();
            updateBottomBar();
            return;
        }
        if (e.tempOpen || !e.frozen()) {
            launch(e.pkg);
            return;
        }
        askActivate(e);
    }

    private void askActivate(final AppEntry e) {
        final boolean outside = !ours.contains(e.pkg);
        String msg;
        if (outside) {
            msg = "التطبيق ده متوقّف من برّه (مش مننا).\nهتفعّله دلوقتي؟";
        } else if (afterUse) {
            msg = "هيتفعّل من غير ما يتفتح، ويرجع يتجمّد بعد ٣٠ دقيقة أو أول ما تفتحه وتسِيبه.";
        } else {
            msg = "هيتفعّل دلوقتي، وهيفضل مفكوك لحد ما تجمّده بنفسك.";
        }
        new AlertDialog.Builder(this)
                .setTitle(e.label)
                .setMessage(msg)
                .setPositiveButton("تفعيل", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        activate(e, outside);
                    }
                })
                .setNegativeButton("إلغاء", null)
                .show();
    }

    private void activate(final AppEntry e, final boolean outside) {
        e.busy = true;
        adapter.notifyDataSetChanged();
        setFooter("بتفعيل " + e.label + "…");
        worker.execute(new Runnable() {
            @Override
            public void run() {
                final Freezer.Res r = Freezer.setFrozen(MainActivity.this, e.pkg, false, freezeMode);
                refreshOneState(e);
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        e.busy = false;
                        if (!r.ok) {
                            refreshGrid();
                            setFooter("مقدرتش أفعّل " + e.label);
                            showResult("مقدرتش أفعّل " + e.label,
                                    r.why.length() > 0 ? r.why : "التغيير ما اتطبقش على التطبيق");
                            return;
                        }
                        if (afterUse && !outside) {
                            Store.addTemp(MainActivity.this, e.pkg,
                                    modeForTab(isDeep(e)));
                            startWatcher();
                        }
                        e.tempOpen = afterUse && !outside;
                        refreshGrid();
                        String msg;
                        if (outside) {
                            msg = "اتفعّل " + e.label + " — كان متوقّف من برّه";
                        } else if (afterUse) {
                            msg = "اتفعّل " + e.label + " — هيرجع يتجمّد بعد ٣٠ دقيقة أو أول ما تسيبه";
                        } else {
                            msg = "اتفعّل " + e.label;
                        }
                        setFooter(msg);
                        toast(msg);
                    }
                });
            }
        });
    }

    /** Optional path: unfreeze one app and open it right away. */
    private void activateAndOpen(final AppEntry e) {
        final boolean outside = !ours.contains(e.pkg);
        setFooter("بتفعيل " + e.label + "…");
        worker.execute(new Runnable() {
            @Override
            public void run() {
                final Freezer.Res r = Freezer.setFrozen(MainActivity.this, e.pkg, false, modeForTab(isDeep(e)));
                refreshOneState(e);
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (!r.ok) {
                            refreshGrid();
                            setFooter("مقدرتش أفعّل " + e.label);
                            showResult("مقدرتش أفعّل " + e.label,
                                    r.why.length() > 0 ? r.why : "التغيير ما اتطبقش على التطبيق");
                            return;
                        }
                        if (afterUse && !outside) {
                            Store.addTemp(MainActivity.this, e.pkg, modeForTab(isDeep(e)));
                            startWatcher();
                        }
                        refreshGrid();
                        boolean opened = launch(e.pkg);
                        String msg = opened ? "اتفعّل واتفتح " + e.label : "اتفعّل " + e.label + " بس مفيش واجهة أفتحها";
                        setFooter(msg);
                        toast(msg);
                    }
                });
            }
        });
    }

    private boolean launch(String pkg) {
        try {
            Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
            if (i == null) {
                Intent q = new Intent(Intent.ACTION_MAIN);
                q.addCategory(Intent.CATEGORY_LAUNCHER);
                q.setPackage(pkg);
                List<ResolveInfo> list = getPackageManager().queryIntentActivities(q,
                        android.content.pm.PackageManager.MATCH_UNINSTALLED_PACKAGES
                                | android.content.pm.PackageManager.MATCH_DISABLED_COMPONENTS);
                if (list != null && !list.isEmpty()) {
                    ResolveInfo ri = list.get(0);
                    i = new Intent(Intent.ACTION_MAIN);
                    i.addCategory(Intent.CATEGORY_LAUNCHER);
                    i.setComponent(new android.content.ComponentName(
                            ri.activityInfo.packageName, ri.activityInfo.name));
                }
            }
            if (i == null) {
                return false;
            }
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private String timeOf(long ms) {
        if (ms <= 0L) {
            return "—";
        }
        return new java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US)
                .format(new java.util.Date(ms));
    }

    private void updateWatchLine() {
        if (watchLine == null) {
            return;
        }
        if (!afterUse) {
            watchLine.setText("تجميد بعد الاستخدام: مقفول");
            return;
        }
        String svc = Watcher.serviceRunning ? "شغالة" : "واقفة";
        String lastPkg = Store.lastPkg(this);
        String lastTxt = "";
        if (lastPkg.length() > 0) {
            String name = labels.get(lastPkg);
            lastTxt = " · آخر تجميد: " + (name == null ? lastPkg : name)
                    + " " + timeOf(Store.lastMs(this)) + (Store.lastOk(this) ? " ✓" : " ✗");
        }
        watchLine.setText("المود: شغال · السيرفس: " + svc
                + " · مفتوح مؤقتًا: " + Store.temp(this).size() + " (مهلة ٣٠ دقيقة)"
                + " · آخر فحص: " + timeOf(Watcher.lastCheckMs) + lastTxt);
    }

    private void startWatcher() {
        try {
            Intent s = new Intent(this, KeepService.class);
            if (android.os.Build.VERSION.SDK_INT >= 26) {
                startForegroundService(s);
            } else {
                startService(s);
            }
        } catch (Throwable ignored) {
        }
    }

    private void setAfterUse(boolean on) {
        afterUse = on;
        prefs.edit().putBoolean("afterUse", on).commit();
        scheduleAlarm(on);
        if (on) {
            askNotificationPermission();
        } else {
            Store.clearTemp(this);
            try {
                stopService(new Intent(this, KeepService.class));
            } catch (Throwable ignored) {
            }
        }
        updateWatchLine();
        refreshGrid();
        toast(on ? "تجميد بعد الاستخدام: شغال" : "تجميد بعد الاستخدام: مقفول");
    }

    private void openBatterySettings() {
        try {
            Intent i = new Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
            i.setData(android.net.Uri.parse("package:" + getPackageName()));
            startActivity(i);
        } catch (Throwable t) {
            try {
                startActivity(new Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            } catch (Throwable t2) {
                toast("افتح إعدادات البطارية واختار «بدون قيود» لتطبيق أداة التجميد");
            }
        }
    }

    private void scheduleAlarm(boolean on) {
        try {
            android.app.AlarmManager am = (android.app.AlarmManager) getSystemService(ALARM_SERVICE);
            Intent i = new Intent(this, KeepAlarmReceiver.class);
            PendingIntent pi = PendingIntent.getBroadcast(this, 0, i,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            if (on) {
                am.setInexactRepeating(android.app.AlarmManager.RTC_WAKEUP,
                        System.currentTimeMillis() + 60000L, 60000L, pi);
            } else {
                am.cancel(pi);
            }
        } catch (Throwable ignored) {
        }
    }

    private void askNotificationPermission() {
        try {
            if (android.os.Build.VERSION.SDK_INT >= 33
                    && checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                    != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 10);
            }
        } catch (Throwable ignored) {
        }
    }

    private void applyOne(final AppEntry e, final boolean freeze) {
        final String mode = freezeMode;
        e.busy = true;
        adapter.notifyDataSetChanged();
        setFooter((freeze ? "بجمّد " : "بفعّل ") + e.label + "…");
        worker.execute(new Runnable() {
            @Override
            public void run() {
                final Freezer.Res r = Freezer.setFrozen(MainActivity.this, e.pkg, freeze, mode);
                refreshOneState(e);
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        e.busy = false;
                        if (r.ok) {
                            if (freeze) {
                                ours.add(e.pkg);
                                modes.put(e.pkg, r.mode);
                                labels.put(e.pkg, e.label);
                                saveLabels();
                            } else {
                                ours.remove(e.pkg);
                                modes.remove(e.pkg);
                                labels.remove(e.pkg);
                                Store.removeTemp(MainActivity.this, e.pkg);
                                saveLabels();
                            }
                            saveOurs();
                        }
                        refreshGrid();
                        String head = (r.ok ? "تم " : "مقدرتش ") + (freeze ? "تجميد " : "أفعّل ") + e.label;
                        setFooter(head);
                        toast(head);
                        if (!r.ok) {
                            showResult((freeze ? "مقدرتش أجمّد " : "مقدرتش أفعّل ") + e.label,
                                    r.why.length() > 0 ? r.why : "التغيير ما اتطبقش على التطبيق");
                        }
                    }
                });
            }
        });
    }

    private void enterSelection(AppEntry seed) {
        selectionMode = true;
        List<AppEntry> items = adapter.items();
        for (int i = 0; i < items.size(); i++) {
            AppEntry e = items.get(i);
            if (GridAdapter.PKG_ADD.equals(e.pkg)) {
                continue;
            }
            e.selected = seed == null || e == seed;
        }
        adapter.setSelectionMode(true);
        updateBottomBar();
    }

    private void exitSelection() {
        selectionMode = false;
        List<AppEntry> items = adapter.items();
        for (int i = 0; i < items.size(); i++) {
            items.get(i).selected = false;
        }
        adapter.setSelectionMode(false);
        updateBottomBar();
    }

    private List<AppEntry> selectedOnGrid() {
        ArrayList<AppEntry> out = new ArrayList<AppEntry>();
        List<AppEntry> items = adapter.items();
        for (int i = 0; i < items.size(); i++) {
            AppEntry e = items.get(i);
            if (e.selected && !GridAdapter.PKG_ADD.equals(e.pkg)) {
                out.add(e);
            }
        }
        return out;
    }

    private void runBatch() {
        final List<AppEntry> work = selectedOnGrid();
        if (work.isEmpty()) {
            toast("مفيش تطبيقات محددة");
            return;
        }
        for (int i = 0; i < work.size(); i++) {
            work.get(i).busy = true;
        }
        adapter.notifyDataSetChanged();
        setFooter("بتفعيل " + work.size() + " تطبيق…");
        worker.execute(new Runnable() {
            @Override
            public void run() {
                int ok = 0;
                int fail = 0;
                final ArrayList<String> done = new ArrayList<String>();
                final StringBuilder fails = new StringBuilder();
                for (int i = 0; i < work.size(); i++) {
                    AppEntry e = work.get(i);
                    Freezer.Res r = Freezer.setFrozen(MainActivity.this, e.pkg, false, freezeMode);
                    refreshOneState(e);
                    if (r.ok) {
                        ok++;
                        done.add(e.pkg);
                    } else {
                        fail++;
                        if (fails.length() < 800) {
                            fails.append("• ").append(e.label).append('\n');
                        }
                    }
                }
                final int fok = ok;
                final int ffail = fail;
                final String fFails = fails.toString();
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        for (int i = 0; i < work.size(); i++) {
                            work.get(i).busy = false;
                            work.get(i).selected = false;
                        }
                        for (int i = 0; i < done.size(); i++) {
                            ours.remove(done.get(i));
                            modes.remove(done.get(i));
                            labels.remove(done.get(i));
                            Store.removeTemp(MainActivity.this, done.get(i));
                        }
                        saveLabels();
                        saveOurs();
                        selectionMode = false;
                        bottomBar.setVisibility(View.GONE);
                        refreshGrid();
                        String head = "تفعيل " + (fok + ffail) + " · نجح " + fok + " · فشل " + ffail;
                        setFooter(head);
                        toast(head);
                        if (ffail > 0 && fFails.length() > 0) {
                            showResult("مقدرتش أفعّل بعض التطبيقات", fFails);
                        }
                    }
                });
            }
        });
    }

    /** Re-freezes the picked apps with another mode, so they move to the other tab. */
    private void moveBatch(final String targetMode) {
        final List<AppEntry> sel = selectedOnGrid();
        if (sel.isEmpty()) {
            toast("مفيش تطبيقات محددة");
            return;
        }
        final String targetName = Freezer.M_LIGHT.equals(targetMode) ? "تجميد خفيف" : "تجميد عميق";
        setFooter("بنقل " + sel.size() + " تطبيق لـ" + targetName + "…");
        for (int i = 0; i < sel.size(); i++) {
            sel.get(i).busy = true;
        }
        adapter.notifyDataSetChanged();
        worker.execute(new Runnable() {
            @Override
            public void run() {
                int ok = 0;
                int fail = 0;
                final ArrayList<AppEntry> moved = new ArrayList<AppEntry>();
                final StringBuilder report = new StringBuilder();
                for (int i = 0; i < sel.size(); i++) {
                    AppEntry e = sel.get(i);
                    Freezer.setFrozen(MainActivity.this, e.pkg, false, modeForTab(isDeep(e)));
                    Freezer.Res r = Freezer.setFrozen(MainActivity.this, e.pkg, true, targetMode);
                    refreshOneState(e);
                    if (r.ok) {
                        ok++;
                        moved.add(e);
                        report.append("✓ ").append(e.label).append('\n');
                    } else {
                        fail++;
                        report.append("✗ ").append(e.label).append('\n');
                    }
                }
                final int fok = ok;
                final int ffail = fail;
                final String freport = report.toString();
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        for (int i = 0; i < moved.size(); i++) {
                            AppEntry e = moved.get(i);
                            ours.add(e.pkg);
                            modes.put(e.pkg, modeFromState(e));
                            labels.put(e.pkg, e.label);
                        }
                        saveLabels();
                        saveOurs();
                        for (int i = 0; i < sel.size(); i++) {
                            sel.get(i).busy = false;
                            sel.get(i).selected = false;
                        }
                        selectionMode = false;
                        adapter.setSelectionMode(false);
                        bottomBar.setVisibility(View.GONE);
                        refreshGrid();
                        String head = "نقل لـ" + targetName + " · نجح " + fok + " · فشل " + ffail;
                        setFooter(head);
                        toast(head);
                        if (ffail > 0) {
                            showResult("نقل لـ" + targetName, freport);
                        }
                    }
                });
            }
        });
    }

    // ---------------------------------------------------------------- menu

    private void showMenu(View anchor) {
        PopupMenu p = new PopupMenu(this, anchor);
        p.getMenu().add(0, 1, 0, "تجميد التطبيقات المتعددة");
        p.getMenu().add(0, 9, 0, "تفعيل وفتح تطبيق");
        p.getMenu().add(0, 8, 0, "إلغاء تعليق التطبيقات المتعددة");
        p.getMenu().add(0, 20, 1, "تجميد خفيف (افتراضي)")
                .setCheckable(true).setChecked(Freezer.M_LIGHT.equals(freezeMode));
        p.getMenu().add(0, 21, 2, "تعليق (suspend)")
                .setCheckable(true).setChecked(Freezer.M_SUSPEND.equals(freezeMode));
        p.getMenu().add(0, 22, 3, "إخفاء من تطبيقات الفون")
                .setCheckable(true).setChecked(Freezer.M_HIDE.equals(freezeMode));
        p.getMenu().add(0, 3, 2, "تحديث القائمة والحالة");
        p.getMenu().add(0, 6, 3, "تجميد بعد الاستخدام: " + (afterUse ? "شغال" : "مقفول"));
        p.getMenu().add(0, 7, 3, "استثناء من تحسين البطارية");
        p.getMenu().add(0, 4, 4, "حالة التشغيل");
        p.getMenu().add(0, 5, 5, "الإصدار " + VERSION).setEnabled(false);
        p.setOnMenuItemClickListener(new PopupMenu.OnMenuItemClickListener() {
            @Override
            public boolean onMenuItemClick(MenuItem item) {
                switch (item.getItemId()) {
                    case 1:
                        showPicker(true, false);
                        return true;
                    case 9:
                        showPicker(false, true);
                        return true;
                    case 8:
                        enterSelection(null);
                        return true;
                    case 20:
                        setFreezeMode(Freezer.M_LIGHT);
                        return true;
                    case 21:
                        setFreezeMode(Freezer.M_SUSPEND);
                        return true;
                    case 22:
                        setFreezeMode(Freezer.M_HIDE);
                        return true;
                    case 3:
                        reloadApps();
                        return true;
                    case 6:
                        setAfterUse(!afterUse);
                        return true;
                    case 7:
                        openBatterySettings();
                        return true;
                    case 4:
                        showStatusInfo();
                        return true;
                    default:
                        return false;
                }
            }
        });
        p.show();
    }

    private void setFreezeMode(String mode) {
        if (mode.equals(freezeMode)) {
            return;
        }
        freezeMode = mode;
        Store.setFreezeMode(this, mode);
        updateHeader();
        refreshGrid();
        toast("الوضع: " + modeLabel());
        reapplyMode();
    }

    /** Re-applies the chosen mode to apps that are already in the list. */
    private void reapplyMode() {
        final List<String> targets = new ArrayList<String>();
        Iterator<String> it = ours.iterator();
        while (it.hasNext()) {
            String p = it.next();
            if (!freezeMode.equals(modes.get(p))) {
                targets.add(p);
            }
        }
        if (targets.isEmpty()) {
            return;
        }
        setFooter("بظبّط " + targets.size() + " تطبيق على الوضع الجديد…");
        worker.execute(new Runnable() {
            @Override
            public void run() {
                int ok = 0;
                int fail = 0;
                final HashMap<String, String> newModes = new HashMap<String, String>();
                for (int i = 0; i < targets.size(); i++) {
                    String p = targets.get(i);
                    Freezer.setFrozen(MainActivity.this, p, false, freezeMode);
                    Freezer.Res r = Freezer.setFrozen(MainActivity.this, p, true, freezeMode);
                    if (r.ok) {
                        ok++;
                        newModes.put(p, r.mode);
                    } else {
                        fail++;
                    }
                }
                final int fok = ok;
                final int ffail = fail;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        Iterator<String> it2 = newModes.keySet().iterator();
                        while (it2.hasNext()) {
                            String p = it2.next();
                            modes.put(p, newModes.get(p));
                        }
                        saveModes();
                        refreshGrid();
                        String head = "ظبطت " + fok + (ffail > 0 ? " وفشل " + ffail : "");
                        setFooter(head);
                        toast(head);
                    }
                });
            }
        });
    }

    private void showStatusInfo() {
        worker.execute(new Runnable() {
            @Override
            public void run() {
                final RootShell.Out o = RootShell.checkRoot();
                final boolean ok = o.ok() && o.text.contains("uid=0");
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        showResult("حالة التشغيل", ok
                                ? "الوضع: جاهز.\n\nالتطبيق قادر يجمّد ويفعّل التطبيقات."
                                : "الوضع: مش جاهز.\n\nالتطبيق مش قادر يغيّر حالة التطبيقات دلوقتي. "
                                + "راجع إعدادات الجهاز أو أعد تثبيت التطبيق وجرّب تاني.");
                    }
                });
            }
        });
    }

    // ---------------------------------------------------------------- add app picker

    private void showPicker(boolean multiMode, boolean openAfter) {
        final HashSet<String> sel = new HashSet<String>();

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(this, 12), Ui.dp(this, 8), Ui.dp(this, 12), Ui.dp(this, 6));
        box.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        TextView target = Ui.text(this, "الوضع المستهدف: " + (deepTab ? "تجميد عميق" : "تجميد خفيف"),
                12.5f, 0xFF06131F);
        target.setGravity(Gravity.CENTER);
        target.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 6));
        target.setBackground(Ui.rounded(deepTab ? 0xFFF2A33C : Ui.ACCENT_BLUE, Ui.dp(this, 10)));
        box.addView(target, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final EditText search = new EditText(this);
        search.setHint("ابحث بالاسم أو اسم الحزمة");
        search.setTextSize(13);
        search.setSingleLine(true);
        box.addView(search, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final TextView allToggle = Ui.text(this, "تحديد الكل", 12, Ui.ACCENT_BLUE);
        allToggle.setPadding(Ui.dp(this, 6), Ui.dp(this, 6), Ui.dp(this, 6), Ui.dp(this, 6));
        box.addView(allToggle, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final Button go = new Button(this);
        final ListView list = new ListView(this);
        final PickerAdapter pa = new PickerAdapter(sel, new Runnable() {
            @Override
            public void run() {
                go.setText("تجميد المحدد (" + sel.size() + ")");
                go.setEnabled(!sel.isEmpty());
            }
        });
        pa.setData(allApps);
        list.setAdapter(pa);
        box.addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 300)));

        go.setText("تجميد المحدد (0)");
        go.setEnabled(false);
        go.setAllCaps(false);
        go.setTextSize(13);
        go.setTextColor(0xFF06131F);
        go.setBackground(Ui.rounded(Ui.ACCENT, Ui.dp(this, 18)));
        box.addView(go, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 40)));

        final AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle(multiMode ? "تجميد التطبيقات المتعددة" : ("إضافة لـ" + (deepTab ? "تجميد عميق" : "تجميد خفيف")))
                .setView(box)
                .setNegativeButton("إغلاق", null)
                .create();

        allToggle.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean allSelected = pa.getCount() > 0 && sel.size() >= pa.getCount();
                sel.clear();
                if (!allSelected) {
                    for (int i = 0; i < pa.getCount(); i++) {
                        AppEntry e = (AppEntry) pa.getItem(i);
                        if (Freezer.criticalReason(MainActivity.this, e.pkg) == null) {
                            sel.add(e.pkg);
                        }
                    }
                }
                allToggle.setText(allSelected ? "تحديد الكل" : "إلغاء الكل");
                pa.notifyDataSetChanged();
                go.setText("تجميد المحدد (" + sel.size() + ")");
                go.setEnabled(!sel.isEmpty());
            }
        });

        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                AppEntry e = (AppEntry) pa.getItem(position);
                String reason = Freezer.criticalReason(MainActivity.this, e.pkg);
                if (reason != null) {
                    warnCritical(e, reason);
                    return;
                }
                if (openAfter) {
                    dlg.dismiss();
                    if (e.frozen()) {
                        activateAndOpen(e);
                    } else {
                        launch(e.pkg);
                    }
                    return;
                }
                if (sel.contains(e.pkg)) {
                    sel.remove(e.pkg);
                } else {
                    sel.add(e.pkg);
                }
                pa.notifyDataSetChanged();
                go.setText("تجميد المحدد (" + sel.size() + ")");
                go.setEnabled(!sel.isEmpty());
            }
        });

        go.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                final ArrayList<AppEntry> picked = new ArrayList<AppEntry>();
                for (int i = 0; i < allApps.size(); i++) {
                    AppEntry e = allApps.get(i);
                    if (sel.contains(e.pkg)) {
                        picked.add(e);
                    }
                }
                dlg.dismiss();
                if (picked.isEmpty()) {
                    return;
                }
                final String targetName = deepTab ? "تجميد عميق" : "تجميد خفيف";
                new AlertDialog.Builder(MainActivity.this)
                        .setTitle("تأكيد")
                        .setMessage("هيتجمّدوا " + targetName + " (" + picked.size() + " تطبيق) — متأكد؟")
                        .setPositiveButton("تمام", new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface d, int w) {
                                freezeMany(picked);
                            }
                        })
                        .setNegativeButton("إلغاء", null)
                        .show();
            }
        });

        search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                pa.filter(s == null ? "" : s.toString());
                allToggle.setText("تحديد الكل");
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });
        dlg.show();
    }

    private String modeFromState(AppEntry e) {
        if (e.hidden) {
            return Freezer.M_HIDE;
        }
        if (e.suspended || e.disabled) {
            return Freezer.M_SUSPEND;
        }
        return Freezer.M_LIGHT;
    }

    /** Freezes a picked batch in one run and adds every success to the home screen. */
    private void freezeMany(final List<AppEntry> list) {
        final List<AppEntry> work = new ArrayList<AppEntry>();
        final StringBuilder blocked = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            AppEntry e = list.get(i);
            String reason = Freezer.criticalReason(this, e.pkg);
            if (reason != null) {
                blocked.append("• ").append(e.label).append(" — ").append(reason).append('\n');
            } else {
                work.add(e);
            }
        }
        if (work.isEmpty()) {
            showResult("مفيش حاجة اتجمّدت", blocked.toString());
            return;
        }
        for (int i = 0; i < work.size(); i++) {
            work.get(i).busy = true;
        }
        adapter.notifyDataSetChanged();
        setFooter("بجمّد " + work.size() + " تطبيق…");
        worker.execute(new Runnable() {
            @Override
            public void run() {
                int ok = 0;
                int fail = 0;
                final ArrayList<AppEntry> doneOk = new ArrayList<AppEntry>();
                final StringBuilder report = new StringBuilder();
                for (int i = 0; i < work.size(); i++) {
                    AppEntry e = work.get(i);
                    Freezer.Res r;
                    if (e.frozen()) {
                        r = new Freezer.Res();
                        r.ok = true;
                        r.mode = modeFromState(e);
                    } else {
                        r = Freezer.setFrozen(MainActivity.this, e.pkg, true, modeForTab(deepTab));
                    }
                    refreshOneState(e);
                    if (r.ok) {
                        ok++;
                        e.ours = true;
                        doneOk.add(e);
                        report.append("✓ ").append(e.label).append('\n');
                    } else {
                        fail++;
                        report.append("✗ ").append(e.label).append('\n');
                    }
                }
                final int fok = ok;
                final int ffail = fail;
                final String freport = report.toString();
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        for (int i = 0; i < doneOk.size(); i++) {
                            AppEntry e = doneOk.get(i);
                            ours.add(e.pkg);
                            modes.put(e.pkg, modeFromState(e));
                            labels.put(e.pkg, e.label);
                        }
                        saveLabels();
                        saveOurs();
                        for (int i = 0; i < work.size(); i++) {
                            work.get(i).busy = false;
                        }
                        refreshGrid();
                        String head = "تجميد " + (fok + ffail) + " · نجح " + fok + " · فشل " + ffail;
                        String flat = freport.replace('\n', ' ');
                        if (flat.length() > 120) {
                            flat = flat.substring(0, 120) + "…";
                        }
                        setFooter(head + " · " + flat);
                        toast(head);
                        if (ffail > 0) {
                            showResult("نتيجة التجميد", freport);
                        }
                    }
                });
            }
        });
    }

    private final class PickerAdapter extends BaseAdapter {

        private final ArrayList<AppEntry> data = new ArrayList<AppEntry>();
        private final HashSet<String> selected;
        private final Runnable onChange;

        PickerAdapter(HashSet<String> selected, Runnable onChange) {
            this.selected = selected;
            this.onChange = onChange;
        }

        void setData(List<AppEntry> list) {
            data.clear();
            data.addAll(list);
            notifyDataSetChanged();
        }

        void filter(String q) {
            String needle = q.trim().toLowerCase();
            data.clear();
            for (int i = 0; i < allApps.size(); i++) {
                AppEntry e = allApps.get(i);
                if (needle.length() == 0
                        || e.label.toLowerCase().contains(needle)
                        || e.pkg.toLowerCase().contains(needle)) {
                    data.add(e);
                }
            }
            notifyDataSetChanged();
        }

        @Override
        public int getCount() {
            return data.size();
        }

        @Override
        public Object getItem(int position) {
            return data.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            AppEntry e = data.get(position);
            boolean on = selected.contains(e.pkg);

            LinearLayout row = new LinearLayout(MainActivity.this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(Ui.dp(MainActivity.this, 6), Ui.dp(MainActivity.this, 7),
                    Ui.dp(MainActivity.this, 6), Ui.dp(MainActivity.this, 7));
            if (on) {
                row.setBackground(Ui.rounded(0x1A4EA8FF, Ui.dp(MainActivity.this, 10)));
            }

            ImageView ic = new ImageView(MainActivity.this);
            int box = Ui.dp(MainActivity.this, 34);
            row.addView(ic, new LinearLayout.LayoutParams(box, box));
            if (e.icon != null) {
                ic.setImageDrawable(e.icon);
            } else {
                try {
                    android.content.pm.ApplicationInfo ai = getPackageManager().getApplicationInfo(e.pkg,
                            android.content.pm.PackageManager.MATCH_UNINSTALLED_PACKAGES);
                    e.icon = getPackageManager().getApplicationIcon(ai);
                    ic.setImageDrawable(e.icon);
                } catch (Throwable ignored) {
                }
            }

            LinearLayout texts = new LinearLayout(MainActivity.this);
            texts.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            tlp.leftMargin = Ui.dp(MainActivity.this, 10);
            row.addView(texts, tlp);
            TextView name = Ui.text(MainActivity.this, e.label, 13.5f, Ui.TEXT);
            name.setSingleLine(true);
            name.setEllipsize(android.text.TextUtils.TruncateAt.END);
            texts.addView(name);
            texts.addView(Ui.text(MainActivity.this, e.pkg, 9.5f, 0x80FFFFFF));

            TextView st = Ui.text(MainActivity.this, e.stateText(), 10.5f,
                    e.frozen() ? 0xFFF2A33C : 0x80FFFFFF);
            st.setPadding(0, 0, Ui.dp(MainActivity.this, 8), 0);
            row.addView(st);

            TextView chk = new TextView(MainActivity.this);
            int cs = Ui.dp(MainActivity.this, 22);
            chk.setGravity(Gravity.CENTER);
            chk.setTextSize(12);
            chk.setText(on ? "✓" : "");
            chk.setTextColor(0xFF06131F);
            if (on) {
                chk.setBackground(Ui.circle(Ui.ACCENT));
            } else {
                chk.setBackground(Ui.stroked(0x00000000, Ui.dp(MainActivity.this, 11),
                        Ui.dp(MainActivity.this, 1.5f), 0x66FFFFFF));
            }
            row.addView(chk, new LinearLayout.LayoutParams(cs, cs));
            return row;
        }
    }

    // ---------------------------------------------------------------- dialogs

    private void warnCritical(AppEntry e, String reason) {
        new AlertDialog.Builder(this)
                .setTitle("مش هينفع أجمّد " + e.label)
                .setMessage("الحزمة: " + e.pkg + "\n\nالتطبيق ده حرج: " + reason
                        + ".\nتجميده بيبوّظ الفون (شريط الحالة، الاتصال، أو الشاشة الرئيسية)، فالتطبيق بيرفضه.")
                .setPositiveButton("تمام", null)
                .show();
    }

    private void showResult(String title, String body) {
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(body)
                .setPositiveButton("تمام", null)
                .show();
    }

    private void setFooter(String s) {
        footer.setText(s);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    @Override
    public void onBackPressed() {
        if (selectionMode) {
            exitSelection();
            return;
        }
        super.onBackPressed();
    }
}
