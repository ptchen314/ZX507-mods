package dev.walkman.zx507.modes;

import android.app.role.RoleManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Process;
import android.os.UserHandle;

import java.util.concurrent.Executor;
import java.util.function.Consumer;

/**
 * Makes ZX507 Home the home app once. A new install gets it from the activity's intent-filter
 * priority (above Launcher3's 0), but a unit updated with its data kept still has Launcher3
 * holding the HOME role, so the first boot with this app claims the role, and never again:
 * if the owner then picks Launcher3 in Settings, that stays.
 */
final class HomeDefault {
    private static final String CLAIMED = "home_role_claimed";
    private static final int DONT_KILL_APP = 1; // RoleManager.MANAGE_HOLDERS_FLAG_DONT_KILL_APP

    private HomeDefault() {}

    static void claimOnce(Context c, BroadcastReceiver.PendingResult result) {
        SharedPreferences prefs = c.getSharedPreferences("home", Context.MODE_PRIVATE);
        if (prefs.getBoolean(CLAIMED, false)) {
            result.finish();
            return;
        }
        Consumer<Boolean> done = ok -> {
            if (Boolean.TRUE.equals(ok)) {
                prefs.edit().putBoolean(CLAIMED, true).apply();
            }
            result.finish();
        };
        try {
            // A system API (MANAGE_ROLE_HOLDERS, which the system uid holds).
            RoleManager.class.getMethod("addRoleHolderAsUser", String.class, String.class,
                    int.class, UserHandle.class, Executor.class, Consumer.class)
                    .invoke(c.getSystemService(RoleManager.class), RoleManager.ROLE_HOME,
                            c.getPackageName(), DONT_KILL_APP, Process.myUserHandle(),
                            c.getMainExecutor(), done);
        } catch (ReflectiveOperationException | RuntimeException e) {
            result.finish();
        }
    }
}
