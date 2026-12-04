package com.workschedule.notifications;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.PackageInfo;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

final class ManagedApps {
    private static final String SELECTION = "selectedPackages";
    private static final String ORIGINAL = "originalPermission.";
    private static final String LEGACY = "com.microsoft.teams";

    static void migrate(SharedPreferences prefs) {
        if (prefs.contains(SELECTION)) return;
        boolean existing = prefs.contains("anchor") || prefs.getBoolean("restore", false);
        var edit = prefs.edit().putStringSet(SELECTION, existing ? Set.of(LEGACY) : Set.of());
        if (prefs.getBoolean("restore", false)) {
            edit.putBoolean(ORIGINAL + LEGACY, prefs.getBoolean("initialEnabled", true));
        }
        edit.remove("restore").remove("initialEnabled").apply();
    }

    static Set<String> selected(SharedPreferences prefs) {
        return Set.copyOf(prefs.getStringSet(SELECTION, Set.of()));
    }

    static void select(SharedPreferences prefs, Set<String> packages) {
        var edit = prefs.edit().putStringSet(SELECTION, new HashSet<>(packages));
        if (packages.isEmpty()) edit.putBoolean("active", false);
        edit.apply();
    }

    static Map<String, Boolean> originals(SharedPreferences prefs) {
        var saved = new TreeMap<String, Boolean>();
        prefs.getAll().forEach((key, value) -> {
            if (key.startsWith(ORIGINAL)) saved.put(key.substring(ORIGINAL.length()), (Boolean)value);
        });
        return saved;
    }

    static boolean remember(SharedPreferences prefs, String pkg, boolean enabled) {
        return prefs.contains(ORIGINAL + pkg) || prefs.edit().putBoolean(ORIGINAL + pkg, enabled).commit();
    }

    static void forget(SharedPreferences prefs, String pkg) {
        prefs.edit().remove(ORIGINAL + pkg).apply();
    }

    record Entry(String pkg, String name) {}

    static List<Entry> choices(Context context) {
        var pm = context.getPackageManager();
        var selected = selected(Automation.prefs(context));
        var packages = new HashSet<>(selected);
        Intent launch = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        for (var item : pm.queryIntentActivities(launch, 0)) packages.add(item.activityInfo.packageName);
        packages.remove(context.getPackageName());
        var entries = new ArrayList<Entry>();
        for (String pkg : packages) {
            try {
                PackageInfo info = pm.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS);
                if (info.requestedPermissions != null && Arrays.asList(info.requestedPermissions)
                    .contains(Manifest.permission.POST_NOTIFICATIONS)) {
                    entries.add(new Entry(pkg, info.applicationInfo.loadLabel(pm).toString()));
                } else if (selected.contains(pkg)) {
                    entries.add(new Entry(pkg, pkg));
                }
            } catch (PackageManager.NameNotFoundException missing) {
                entries.add(new Entry(pkg, pkg + " (удалено)"));
            }
        }
        var collator = Collator.getInstance();
        entries.sort((a, b) -> {
            int order = collator.compare(a.name(), b.name());
            return order == 0 ? a.pkg().compareTo(b.pkg()) : order;
        });
        return entries;
    }
}
