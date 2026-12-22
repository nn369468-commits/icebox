package com.abdullah.icebox;

import android.graphics.drawable.Drawable;

/** One installed application and its freeze state. */
final class AppEntry {

    final String pkg;
    final String label;
    final boolean system;

    boolean launchable;
    boolean suspended;
    boolean disabled;
    boolean hidden;
    boolean light;
    boolean busy;
    boolean selected;
    boolean ours;
    boolean tempOpen;
    Drawable icon;

    AppEntry(String pkg, String label, boolean system) {
        this.pkg = pkg;
        this.label = label;
        this.system = system;
    }

    boolean frozen() {
        return suspended || disabled || hidden || light;
    }

    String stateText() {
        return frozen() ? "متجمّد" : "مفتوح";
    }
}
