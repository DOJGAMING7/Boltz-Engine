package com.boltz.engine;

public final class AppEntry {
    public final String label;
    public final String packageName;

    public AppEntry(String label, String packageName) {
        this.label = label;
        this.packageName = packageName;
    }

    @Override
    public String toString() {
        return label;
    }
}
