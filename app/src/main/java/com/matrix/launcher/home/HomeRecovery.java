package com.matrix.launcher;

import android.Manifest;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.UserManager;
import android.provider.Settings;
import androidx.core.content.ContextCompat;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/** Event-driven repair for firmware that retains a selected helper but clears or drops binding. */
public final class HomeRecovery extends BroadcastReceiver {
    enum Status { ACTIVE, MASTER_DISABLED, SELECTED_UNBOUND, OFF }

    static final String KEY = "startup_recovery";
    static final String ACTION_STR_RESUME = "tcl.sys.intent.action.STR_RESUME_COMPLETED";
    static final long REBIND_SETTLE_MS = 650L;
    static final long REBIND_CYCLE_MS = 450L;
    static final long REBIND_COOLDOWN_MS = 10_000L;

    private static final Executor REPAIRS = Executors.newSingleThreadExecutor();
    private static final Object REPAIR_LOCK = new Object();
    private static volatile long lastCycleMs = -REBIND_COOLDOWN_MS;
    private static BroadcastReceiver screenOnWatcher;

    static boolean enabled(Context context) {
        return context.createDeviceProtectedStorageContext().getSharedPreferences("matrix_boot", 0).getBoolean(KEY, false);
    }

    // The boot recovery flag must be on disk before a reboot.
    @android.annotation.SuppressLint("ApplySharedPref")
    static void enable(Context context, boolean value) {
        context.createDeviceProtectedStorageContext().getSharedPreferences("matrix_boot", 0).edit().putBoolean(KEY, value).commit();
    }

    static void setEnabled(Context context, boolean value, Runnable onComplete) {
        Context app = context.getApplicationContext();
        Handler main = new Handler(Looper.getMainLooper());
        REPAIRS.execute(() -> {
            enable(app, value);
            if (value) {
                ensureScreenWatcher(app);
                repair(app, true, false);
            } else {
                stopScreenWatcher(app);
            }
            if (onComplete != null) main.post(onComplete);
        });
    }

    static boolean selected(String services, String component) {
        if (services == null || component == null || component.isEmpty()) return false;
        for (String service : services.split(":")) if (component.equals(service)) return true;
        return false;
    }

    static boolean selected(String services, ComponentName mine) {
        return mine != null && selected(services, mine.flattenToString(), mine.flattenToShortString());
    }

    static boolean selected(String services, String fullComponent, String shortComponent) {
        return selected(services, fullComponent) || selected(services, shortComponent);
    }

    static String withoutService(String services, ComponentName mine) {
        return mine == null ? withoutService(services, null, null)
                : withoutService(services, mine.flattenToString(), mine.flattenToShortString());
    }

    static String withoutService(String services, String fullComponent, String shortComponent) {
        if (services == null || services.isEmpty()) return "";
        List<String> kept = new ArrayList<>();
        for (String entry : services.split(":")) {
            if (entry.isEmpty()) continue;
            if (entry.equals(fullComponent) || entry.equals(shortComponent)) continue;
            kept.add(entry);
        }
        return String.join(":", kept);
    }

    static Status status(boolean connected, String services, ComponentName mine, int accessibilityEnabled) {
        return mine == null ? (connected ? Status.ACTIVE : Status.OFF)
                : status(connected, services, mine.flattenToString(), mine.flattenToShortString(), accessibilityEnabled);
    }

    static Status status(boolean connected, String services, String fullComponent, String shortComponent,
            int accessibilityEnabled) {
        if (connected) return Status.ACTIVE;
        if (!selected(services, fullComponent, shortComponent)) return Status.OFF;
        return accessibilityEnabled == 0 ? Status.MASTER_DISABLED : Status.SELECTED_UNBOUND;
    }

    static Status status(Context context) {
        if (HomeKeyService.isConnected()) return Status.ACTIVE;
        try {
            ContentResolver cr = context.getContentResolver();
            String list = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            int enabled = Settings.Secure.getInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 0);
            return status(false, list, MatrixComponents.homeService(context), enabled);
        } catch (RuntimeException ignored) {
            return Status.OFF;
        }
    }

    static boolean shouldCycleUnbound(boolean recoveryAllowed, boolean connected, boolean isSelected,
            boolean interactive, boolean unlocked, long nowMs, long previousCycleMs) {
        return recoveryAllowed && !connected && isSelected && interactive && unlocked
                && (nowMs - previousCycleMs >= REBIND_COOLDOWN_MS);
    }

    static void repair(Context context) {
        repair(context, false, false);
    }

    static boolean repairNow(Context context) {
        Context app = context.getApplicationContext();
        repair(app, true, true);
        if (!HomeKeyService.isConnected()) {
            try {
                Thread.sleep(300L);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
        return HomeKeyService.isConnected();
    }

    private static void repair(Context context, boolean allowCycle, boolean force) {
        synchronized (REPAIR_LOCK) {
            try {
                if (!force && !enabled(context)) return;
                if (context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS)
                        != PackageManager.PERMISSION_GRANTED) return;
                ContentResolver cr = context.getContentResolver();
                String list = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
                ComponentName mine = MatrixComponents.homeService(context);
                // Never add a removed service: explicitly switching Matrix off remains authoritative.
                if (!selected(list, mine)) return;
                if (Settings.Secure.getInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 0) == 0) {
                    Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 1);
                }
                if (!allowCycle || HomeKeyService.isConnected()) return;
                PowerManager power = context.getSystemService(PowerManager.class);
                UserManager users = context.getSystemService(UserManager.class);
                boolean interactive = power == null || power.isInteractive();
                boolean unlocked = users == null || users.isUserUnlocked();
                long now = SystemClock.elapsedRealtime();
                long effectiveNow = force ? lastCycleMs + REBIND_COOLDOWN_MS : now;
                if (!shouldCycleUnbound(true, false, true, interactive, unlocked, effectiveNow, lastCycleMs)) return;
                if (!force) {
                    Thread.sleep(REBIND_SETTLE_MS);
                    if (HomeKeyService.isConnected()) return;
                }
                String current = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
                if (!selected(current, mine)) return;
                interactive = power == null || power.isInteractive();
                now = SystemClock.elapsedRealtime();
                effectiveNow = force ? lastCycleMs + REBIND_COOLDOWN_MS : now;
                if (!shouldCycleUnbound(true, false, true, interactive, unlocked, effectiveNow, lastCycleMs)) return;
                lastCycleMs = now;
                // Android 14 may leave a selected helper unbound when re-enabling the master switch alone.
                String without = withoutService(current, mine);
                if (!ServiceRepair.replaceList(cr, current, without)) return;
                Thread.sleep(REBIND_CYCLE_MS);
                if (!ServiceRepair.replaceList(cr, without, current)) return;
                Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 1);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            } catch (RuntimeException ignored) {
                /* Provider failure or a revoked grant must not prevent Home opening. */
            }
        }
    }

    // Enabled/selected is not proof that vendor firmware actually connected the service.
    static boolean bound(Context context) { return HomeKeyService.isConnected(); }

    /** Repair the master switch and selected-but-unbound helper without adding a deselected service. */
    static void verifyWhenVisible(Context context) {
        Context app = context.getApplicationContext();
        if (enabled(app)) {
            ensureScreenWatcher(app);
            REPAIRS.execute(() -> repair(app, true, false));
        }
    }

    private static synchronized void ensureScreenWatcher(Context app) {
        if (screenOnWatcher != null) return;
        BroadcastReceiver watcher = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (!Intent.ACTION_SCREEN_ON.equals(intent.getAction())) return;
                if (enabled(app)) REPAIRS.execute(() -> repair(app, true, false));
            }
        };
        try {
            ContextCompat.registerReceiver(app, watcher, new IntentFilter(Intent.ACTION_SCREEN_ON),
                    ContextCompat.RECEIVER_NOT_EXPORTED);
            screenOnWatcher = watcher;
        } catch (RuntimeException ignored) {
        }
    }

    private static synchronized void stopScreenWatcher(Context app) {
        if (screenOnWatcher == null) return;
        try {
            app.unregisterReceiver(screenOnWatcher);
        } catch (RuntimeException ignored) {
        }
        screenOnWatcher = null;
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        if (Intent.ACTION_LOCKED_BOOT_COMPLETED.equals(action)
                || Intent.ACTION_BOOT_COMPLETED.equals(action)
                || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)
                || ACTION_STR_RESUME.equals(action)) {
            PendingResult pending = goAsync();
            Context app = context.getApplicationContext();
            boolean allowCycle = !Intent.ACTION_LOCKED_BOOT_COMPLETED.equals(action);
            if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
                AotOptimizationManager.scheduleSelfCompileAsync(app, true);
            }
            REPAIRS.execute(() -> {
                try {
                    if (enabled(app)) ensureScreenWatcher(app);
                    repair(app, allowCycle, false);
                } finally {
                    pending.finish();
                }
            });
        }
    }
}
