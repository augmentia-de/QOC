package de.augmentia.qoc.workflowrunner.store;

import java.util.regex.Pattern;

/** Validation for IDs that become file names in the file-backed stores. */
public final class StoreIds {

    private static final Pattern SAFE = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]*");

    private StoreIds() {
    }

    public static String require(String id) {
        if (id == null || !SAFE.matcher(id).matches()) {
            throw new IllegalArgumentException("invalid store id: " + id);
        }
        return id;
    }
}
