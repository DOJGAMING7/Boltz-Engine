package com.boltz.engine;

public final class AppEntry {
    public final String label;
    public final String packageName;
    public final boolean split;

    public AppEntry(String label, String packageName) {
        this(label, packageName, false);
    }

    public AppEntry(String label, String packageName, boolean split) {
        this.label = label;
        this.packageName = packageName;
        this.split = split;
    }

    @Override
    public String toString() {
        return label;
    }
}
