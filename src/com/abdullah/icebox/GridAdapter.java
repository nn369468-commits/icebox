package com.abdullah.icebox;

import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Grid of application tiles: icon, name, and a clear frozen mark. */
final class GridAdapter extends BaseAdapter {

    static final String PKG_ADD = "__add__";

    private final Context ctx;
    private final List<AppEntry> items = new ArrayList<AppEntry>();
    private final LruCache<String, Drawable> icons = new LruCache<String, Drawable>(160);
    private final ExecutorService pool = Executors.newFixedThreadPool(3);
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final HashSet<String> loading = new HashSet<String>();
    private final PackageManager pm;
    private boolean flushPosted = false;
    private boolean selectionMode = false;

    GridAdapter(Context ctx) {
        this.ctx = ctx;
        this.pm = ctx.getPackageManager();
    }

    void setSelectionMode(boolean on) {
        selectionMode = on;
        notifyDataSetChanged();
    }

    void setItems(List<AppEntry> list) {
        items.clear();
        if (list != null) {
            items.addAll(list);
        }
        notifyDataSetChanged();
    }

    List<AppEntry> items() {
        return items;
    }

    @Override
    public int getCount() {
        return items.size();
    }

    @Override
    public Object getItem(int position) {
        return items.get(position);
    }

    @Override
    public long getItemId(int position) {
        return position;
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        final AppEntry e = items.get(position);
        LinearLayout cell;
        Holder h;
        if (convertView instanceof LinearLayout && convertView.getTag() instanceof Holder) {
            cell = (LinearLayout) convertView;
            h = (Holder) cell.getTag();
        } else {
            cell = new LinearLayout(ctx);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            Ui.pad(cell, ctx, 2, 6, 2, 6);

            FrameLayout wrap = new FrameLayout(ctx);
            int box = Ui.dp(ctx, 58);
            LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(box, box);
            cell.addView(wrap, wlp);

            ImageView icon = new ImageView(ctx);
            icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            wrap.addView(icon, new FrameLayout.LayoutParams(box, box));

            TextView badge = new TextView(ctx);
            badge.setTextSize(11);
            badge.setTextColor(Color.WHITE);
            badge.setGravity(Gravity.CENTER);
            int bs = Ui.dp(ctx, 17);
            FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(bs, bs);
            blp.gravity = Gravity.BOTTOM | Gravity.END;
            wrap.addView(badge, blp);

            TextView plus = new TextView(ctx);
            plus.setText("+");
            plus.setTextSize(26);
            plus.setTextColor(Ui.TEXT);
            plus.setGravity(Gravity.CENTER);
            plus.setVisibility(View.GONE);
            wrap.addView(plus, new FrameLayout.LayoutParams(box, box));

            TextView pick = new TextView(ctx);
            int ps = Ui.dp(ctx, 18);
            pick.setGravity(Gravity.CENTER);
            pick.setTextSize(11);
            pick.setTextColor(0xFF06131F);
            pick.setVisibility(View.GONE);
            FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(ps, ps);
            plp.gravity = Gravity.TOP | Gravity.END;
            wrap.addView(pick, plp);

            TextView name = new TextView(ctx);
            name.setTextSize(10.5f);
            name.setSingleLine(true);
            name.setEllipsize(android.text.TextUtils.TruncateAt.END);
            name.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            nlp.topMargin = Ui.dp(ctx, 5);
            cell.addView(name, nlp);

            h = new Holder(icon, badge, name, plus, pick);
            cell.setTag(h);
        }

        h.name.setText(e.label);
        if (PKG_ADD.equals(e.pkg)) {
            h.name.setText("إضافة");
            h.name.setTextColor(Ui.TEXT);
            h.icon.setImageDrawable(null);
            h.icon.setBackground(null);
            h.icon.setVisibility(View.INVISIBLE);
            h.plus.setVisibility(View.VISIBLE);
            h.badge.setVisibility(View.GONE);
            cell.setBackground(Ui.stroked(0x1FFFFFFF, Ui.dp(ctx, 14), Ui.dp(ctx, 1), 0x55FFFFFF));
            return cell;
        }
        h.plus.setVisibility(View.GONE);
        h.icon.setVisibility(View.VISIBLE);
        h.badge.setVisibility(View.GONE);
        if (selectionMode) {
            h.pick.setVisibility(View.VISIBLE);
            h.pick.setText(e.selected ? "✓" : "");
            if (e.selected) {
                h.pick.setBackground(Ui.circle(Ui.ACCENT));
            } else {
                h.pick.setBackground(Ui.stroked(0x33000000, Ui.dp(ctx, 9),
                        Ui.dp(ctx, 1.5f), 0xCCFFFFFF));
            }
        } else {
            h.pick.setVisibility(View.GONE);
        }
        h.icon.setAlpha(e.frozen() ? 0.38f : 1f);
        h.name.setTextColor(e.frozen() ? 0x8AFFFFFF : Ui.TEXT);
        cell.setBackground(null);
        if (e.selected) {
            cell.setBackground(Ui.stroked(0x332FA8FF, Ui.dp(ctx, 10), Ui.dp(ctx, 1.5f), Ui.ACCENT_BLUE));
        }

        if (e.busy) {
            h.badge.setVisibility(View.VISIBLE);
            h.badge.setText("…");
            h.badge.setBackground(Ui.circle(0xCC0E1B2E));
        } else if (e.tempOpen) {
            h.badge.setVisibility(View.VISIBLE);
            h.badge.setText("✓");
            h.badge.setBackground(Ui.circle(0xFF9AA6B2));
        } else if (e.frozen()) {
            h.badge.setVisibility(View.VISIBLE);
            h.badge.setText(e.ours ? "✓" : "!");
            h.badge.setBackground(Ui.circle(e.ours ? Ui.ACCENT : 0xFFF2A33C));
        }

        Drawable d = e.icon != null ? e.icon : icons.get(e.pkg);
        if (d != null) {
            e.icon = d;
            h.icon.setImageDrawable(d);
        } else {
            h.icon.setImageDrawable(null);
            h.icon.setBackground(Ui.rounded(0x22FFFFFF, Ui.dp(ctx, 12)));
            loadIcon(e);
        }
        return cell;
    }

    private void loadIcon(final AppEntry e) {
        if (loading.contains(e.pkg)) {
            return;
        }
        loading.add(e.pkg);
        pool.execute(new Runnable() {
            @Override
            public void run() {
                Drawable d = null;
                try {
                    android.content.pm.ApplicationInfo ai = pm.getApplicationInfo(e.pkg,
                            PackageManager.MATCH_UNINSTALLED_PACKAGES);
                    d = pm.getApplicationIcon(ai);
                } catch (Throwable ignored) {
                }
                final Drawable got = d;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        loading.remove(e.pkg);
                        if (got != null) {
                            e.icon = got;
                            icons.put(e.pkg, got);
                            scheduleFlush();
                        }
                    }
                });
            }
        });
    }

    private void scheduleFlush() {
        if (flushPosted) {
            return;
        }
        flushPosted = true;
        ui.postDelayed(new Runnable() {
            @Override
            public void run() {
                flushPosted = false;
                notifyDataSetChanged();
            }
        }, 150);
    }

    private static final class Holder {
        final ImageView icon;
        final TextView badge;
        final TextView name;
        final TextView plus;
        final TextView pick;

        Holder(ImageView icon, TextView badge, TextView name, TextView plus, TextView pick) {
            this.icon = icon;
            this.badge = badge;
            this.name = name;
            this.plus = plus;
            this.pick = pick;
        }
    }
}
