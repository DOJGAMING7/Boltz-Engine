package com.boltz.engine;

public final class AppEntry {
    public static final int SOURCE_PHONE = 0;
    public static final int SOURCE_FILE = 1;

    public final String label;
    public final String packageName;
    public final boolean split;
    public final int sourceType;
    public final String fileUri;
    public final String fileName;
    public final boolean abiUnsupported;
    public boolean imported;
    public boolean prepared;
    public long vmSizeBytes;

    public AppEntry(String label, String packageName) {
        this(label, packageName, false, SOURCE_PHONE, null, null);
    }

    public AppEntry(String label, String packageName, boolean split) {
        this(label, packageName, split, SOURCE_PHONE, null, null);
    }

    public AppEntry(String label, String packageName, boolean split,
                    int sourceType, String fileUri, String fileName) {
        this(label, packageName, split, sourceType, fileUri, fileName, false);
    }

    public AppEntry(String label, String packageName, boolean split,
                    int sourceType, String fileUri, String fileName,
                    boolean abiUnsupported) {
        this.label = label;
        this.packageName = packageName;
        this.split = split;
        this.sourceType = sourceType;
        this.fileUri = fileUri;
        this.fileName = fileName;
        this.abiUnsupported = abiUnsupported;
        this.imported = false;
    }

    public boolean isFileSource() {
        return sourceType == SOURCE_FILE;
    }

    @Override
    public String toString() {
        return label;
    }
}
