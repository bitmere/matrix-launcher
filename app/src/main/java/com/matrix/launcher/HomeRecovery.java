package com.matrix.launcher;

import android.Manifest;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.provider.Settings;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/** Event-driven repair for firmware that retains a selected helper but clears the master switch. */
public final class HomeRecovery extends BroadcastReceiver {
    static final String KEY = "startup_recovery";
    private static final Executor REPAIRS = Executors.newSingleThreadExecutor();
    static boolean enabled(Context context) {
        return context.createDeviceProtectedStorageContext().getSharedPreferences("matrix_boot",0).getBoolean(KEY,false);
    }
    // The boot recovery flag must be on disk before a reboot.
    @android.annotation.SuppressLint("ApplySharedPref")
    static void enable(Context context, boolean value) {
        context.createDeviceProtectedStorageContext().getSharedPreferences("matrix_boot",0).edit().putBoolean(KEY,value).commit();
    }
    static boolean selected(String services, String component) {
        if(services==null)return false;
        for(String service:services.split(":"))if(component.equals(service))return true;
        return false;
    }
    static void repair(Context context) {
        try {
        if(!enabled(context) || context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS)!=PackageManager.PERMISSION_GRANTED)return;
        String list=Settings.Secure.getString(context.getContentResolver(),Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        ComponentName mine=MatrixComponents.homeService(context);
        // Never add a removed service: explicitly switching Matrix off remains authoritative.
        if(!selected(list,mine.flattenToString()) && !selected(list,mine.flattenToShortString()))return;
        if(Settings.Secure.getInt(context.getContentResolver(),Settings.Secure.ACCESSIBILITY_ENABLED,0)==0)
            Settings.Secure.putInt(context.getContentResolver(),Settings.Secure.ACCESSIBILITY_ENABLED,1);
        }catch(RuntimeException ignored){/* Provider failure or a revoked grant must not prevent Home opening. */}
    }
    // Enabled/selected is not proof that vendor firmware actually connected the service.
    static boolean bound(Context context) { return HomeKeyService.isConnected(); }
    /** Repair the master switch without changing the selected accessibility services. */
    static void verifyWhenVisible(Context context) {
        Context app = context.getApplicationContext();
        if (enabled(app)) REPAIRS.execute(() -> repair(app));
    }
    @Override public void onReceive(Context context, Intent intent) {
        String action=intent.getAction();
        if(Intent.ACTION_LOCKED_BOOT_COMPLETED.equals(action) || Intent.ACTION_BOOT_COMPLETED.equals(action) || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
            PendingResult pending=goAsync();
            Context app = context.getApplicationContext();
            REPAIRS.execute(() -> {
                try { repair(app); }
                finally { pending.finish(); }
            });
        }
    }
}
