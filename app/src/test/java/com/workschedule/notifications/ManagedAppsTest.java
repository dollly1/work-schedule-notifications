package com.workschedule.notifications;

import android.content.SharedPreferences;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import java.util.Map;
import java.util.Set;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class ManagedAppsTest {
    private SharedPreferences prefs;
    @Before public void setup() {
        prefs = Automation.prefs(RuntimeEnvironment.getApplication());
        prefs.edit().clear().commit();
    }

    @Test public void upgradePreservesOriginalTeamsPermissionAndUserEdits() {
        prefs.edit().putBoolean("active", true).putBoolean("restore", true)
            .putBoolean("initialEnabled", false).commit();
        ManagedApps.migrate(prefs);
        assertEquals(Set.of("com.microsoft.teams"), ManagedApps.selected(prefs));
        assertEquals(Map.of("com.microsoft.teams", false), ManagedApps.originals(prefs));
        ManagedApps.select(prefs, Set.of("com.example.chat"));
        ManagedApps.migrate(prefs);
        assertEquals(Set.of("com.example.chat"), ManagedApps.selected(prefs));
        assertTrue(prefs.getBoolean("active", false));
    }

    @Test public void removingAppsKeepsTheirIndependentPermissionsUntilRestored() {
        ManagedApps.migrate(prefs);
        assertTrue(ManagedApps.selected(prefs).isEmpty());
        ManagedApps.select(prefs, Set.of("com.example.one", "com.example.two"));
        prefs.edit().putBoolean("active", true).apply();
        assertTrue(ManagedApps.remember(prefs, "com.example.one", false));
        assertTrue(ManagedApps.remember(prefs, "com.example.two", true));
        assertTrue(ManagedApps.remember(prefs, "com.example.one", true));
        ManagedApps.select(prefs, Set.of("com.example.two"));
        assertEquals(Map.of("com.example.one", false, "com.example.two", true), ManagedApps.originals(prefs));
        ManagedApps.forget(prefs, "com.example.one");
        ManagedApps.select(prefs, Set.of());
        assertFalse(prefs.getBoolean("active", true));
        assertEquals(Map.of("com.example.two", true), ManagedApps.originals(prefs));
    }
}
