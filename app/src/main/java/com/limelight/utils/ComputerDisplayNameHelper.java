package com.limelight.utils;

import android.content.Context;
import android.content.SharedPreferences;

import com.limelight.nvstream.http.ComputerDetails;

/**
 * Stores and resolves optional local display names for paired or discovered PCs,
 * keyed by computer UUID so host polling updates do not overwrite user aliases.
 */
public final class ComputerDisplayNameHelper {
    private static final String PREF_NAME = "pc_custom_names";

    private ComputerDisplayNameHelper() {
    }

    public static String getDisplayName(Context context, ComputerDetails details) {
        if (details == null) {
            return "";
        }
        String customName = getCustomName(context, details.uuid);
        if (customName != null) {
            return customName;
        }
        return details.name != null ? details.name : "";
    }

    public static String getCustomName(Context context, String uuid) {
        if (context == null || uuid == null || uuid.isEmpty()) {
            return null;
        }
        SharedPreferences prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        String value = prefs.getString(uuid, null);
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    public static void setCustomName(Context context, String uuid, String customName) {
        if (context == null || uuid == null || uuid.isEmpty()) {
            return;
        }
        SharedPreferences prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        String trimmed = customName != null ? customName.trim() : "";
        if (trimmed.isEmpty()) {
            prefs.edit().remove(uuid).apply();
        } else {
            prefs.edit().putString(uuid, trimmed).apply();
        }
    }

    public static void clearCustomName(Context context, String uuid) {
        if (context == null || uuid == null || uuid.isEmpty()) {
            return;
        }
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .edit()
                .remove(uuid)
                .apply();
    }
}
