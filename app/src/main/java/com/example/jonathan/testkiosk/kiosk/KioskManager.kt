package com.example.jonathan.testkiosk.kiosk

import android.app.Activity
import android.app.ActivityManager
import android.app.KeyguardManager
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.UserManager
import android.provider.Settings
import android.util.Log
import com.example.jonathan.testkiosk.MainActivity

/**
 * Snapshot of the current kiosk lockdown and device-management state shown in the Admin Panel.
 */
data class KioskStatus(
    val isDeviceOwner: Boolean,
    val isLockTaskPermitted: Boolean,
    val isLockTaskModeActive: Boolean,
    val isMaintenanceMode: Boolean,
    val isCharging: Boolean,
    val batteryPercent: Int
)

/**
 * Centralized manager for Android Enterprise Dedicated Device (Device Owner) kiosk policies.
 *
 * Responsibilities:
 * - Allowlisting the kiosk app for Lock Task Mode (`setLockTaskPackages`) and disabling
 *   system UI buttons/features (`LOCK_TASK_FEATURE_NONE`).
 * - Registering and clearing [MainActivity] as the persistent Home launcher so the kiosk
 *   starts automatically at boot and always remains in the foreground.
 * - Disabling the status bar, notification shade, keyguard/lock screen, and kiosk user
 *   restrictions (safe boot, factory reset, adding users, physical media, overlays, error dialogs).
 * - Keeping the device awake while plugged into power (`STAY_ON_WHILE_PLUGGED_IN`).
 * - Safely entering and exiting Lock Task Mode without accidentally triggering consumer Screen Pinning.
 */
class KioskManager(context: Context) {

    private val appContext: Context = context.applicationContext
    private val dpm: DevicePolicyManager =
        appContext.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
    private val activityManager: ActivityManager =
        appContext.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    private val keyguardManager: KeyguardManager =
        appContext.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
    private val adminComponent: ComponentName =
        KioskDeviceAdminReceiver.getComponentName(appContext)

    /** Returns true when this app is provisioned as the Device Owner of the device. */
    fun isDeviceOwner(): Boolean = dpm.isDeviceOwnerApp(appContext.packageName)

    /** Returns true when this package is currently allowlisted for Lock Task Mode. */
    fun isLockTaskPermitted(): Boolean = dpm.isLockTaskPermitted(appContext.packageName)

    /**
     * Returns true when the activity is running in full Device Owner Lock Task Mode
     * (excluding consumer Screen Pinning).
     */
    fun isInLockTaskMode(): Boolean {
        return activityManager.lockTaskModeState == ActivityManager.LOCK_TASK_MODE_LOCKED
    }

    /**
     * Returns the exact ADB shell command developers can run on a fresh device/emulator
     * (with no accounts configured) to provision this app as Device Owner.
     */
    fun getAdbProvisioningCommand(): String {
        return "adb shell dpm set-device-owner ${adminComponent.flattenToShortString()}"
    }

    /**
     * Applies all Device Owner policies required for full kiosk lockdown.
     * Safe to call repeatedly (idempotent) and safely no-ops if the app is not Device Owner.
     */
    fun applyDeviceOwnerKioskPolicies() {
        if (!isDeviceOwner()) {
            Log.d(TAG, "Not Device Owner; skipping DevicePolicyManager kiosk policies.")
            return
        }

        // 1. Allowlist only this kiosk app for Lock Task Mode.
        dpm.setLockTaskPackages(adminComponent, arrayOf(appContext.packageName))

        // 2. Disable all system UI features in Lock Task Mode (Home, Recents/Overview,
        //    Notifications, System Info, Keyguard, and Power Global Actions menu).
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            dpm.setLockTaskFeatures(adminComponent, DevicePolicyManager.LOCK_TASK_FEATURE_NONE)
        }

        // 3. Make MainActivity the persistent default Home launcher so Android boots into
        //    this app directly and returns to it automatically if anything tries to go Home.
        val homeFilter = IntentFilter(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            addCategory(Intent.CATEGORY_DEFAULT)
        }
        val mainActivityComponent = ComponentName(appContext, MainActivity::class.java)
        dpm.addPersistentPreferredActivity(adminComponent, homeFilter, mainActivityComponent)

        // 4. Disable the top status bar pull-down and the lock screen keyguard.
        dpm.setStatusBarDisabled(adminComponent, true)
        dpm.setKeyguardDisabled(adminComponent, true)

        // 5. Apply recommended public-kiosk user restrictions.
        getKioskUserRestrictions().forEach { restriction ->
            try {
                dpm.addUserRestriction(adminComponent, restriction)
            } catch (e: SecurityException) {
                Log.w(TAG, "Could not add restriction $restriction: ${e.message}")
            }
        }

        // 6. Keep the screen awake whenever the kiosk is connected to AC, USB, or wireless power.
        val stayOnFlags = BatteryManager.BATTERY_PLUGGED_AC or
            BatteryManager.BATTERY_PLUGGED_USB or
            BatteryManager.BATTERY_PLUGGED_WIRELESS
        try {
            @Suppress("DEPRECATION")
            dpm.setGlobalSetting(
                adminComponent,
                Settings.Global.STAY_ON_WHILE_PLUGGED_IN,
                stayOnFlags.toString()
            )
        } catch (e: SecurityException) {
            Log.w(TAG, "Could not set STAY_ON_WHILE_PLUGGED_IN: ${e.message}")
        }
    }

    /**
     * Enables full kiosk lockdown for the given foreground [activity]:
     * applies Device Owner policies and starts Lock Task Mode when allowlisted and unlocked.
     */
    fun enterKioskMode(activity: Activity) {
        applyDeviceOwnerKioskPolicies()

        // Guard against starting Lock Task Mode while the device is still locked or not allowlisted.
        // Calling startLockTask() when not allowlisted triggers consumer Screen Pinning with a prompt.
        if (isLockTaskPermitted() && !keyguardManager.isKeyguardLocked && !isInLockTaskMode()) {
            try {
                activity.startLockTask()
            } catch (e: IllegalArgumentException) {
                Log.w(TAG, "Unable to start Lock Task Mode right now: ${e.message}")
            }
        }
    }

    /**
     * Exits kiosk lockdown for authorized internal administrators:
     * stops Lock Task Mode, clears the lock task allowlist and persistent Home preference,
     * re-enables status bar & keyguard, and removes kiosk user restrictions.
     */
    fun exitKioskMode(activity: Activity) {
        if (isInLockTaskMode()) {
            try {
                activity.stopLockTask()
            } catch (e: IllegalArgumentException) {
                Log.w(TAG, "stopLockTask failed: ${e.message}")
            }
        }

        if (!isDeviceOwner()) {
            return
        }

        // Removing the package from the allowlist stops Lock Task Mode on API 23+ and prevents
        // android:lockTaskMode="if_whitelisted" from immediately re-locking the activity.
        dpm.setLockTaskPackages(adminComponent, emptyArray())

        // Restore the normal Android launcher so the administrator can press Home freely.
        dpm.clearPackagePersistentPreferredActivities(adminComponent, appContext.packageName)

        // Restore top status bar, notifications, and lock screen.
        dpm.setStatusBarDisabled(adminComponent, false)
        dpm.setKeyguardDisabled(adminComponent, false)

        // Clear kiosk restrictions so IT staff can use system settings, USB storage, etc.
        getKioskUserRestrictions().forEach { restriction ->
            try {
                dpm.clearUserRestriction(adminComponent, restriction)
            } catch (e: SecurityException) {
                Log.w(TAG, "Could not clear restriction $restriction: ${e.message}")
            }
        }

        // Restore default stay-on-while-plugged-in behavior.
        try {
            @Suppress("DEPRECATION")
            dpm.setGlobalSetting(
                adminComponent,
                Settings.Global.STAY_ON_WHILE_PLUGGED_IN,
                "0"
            )
        } catch (e: SecurityException) {
            Log.w(TAG, "Could not reset STAY_ON_WHILE_PLUGGED_IN: ${e.message}")
        }
    }

    /**
     * Reboots the kiosk device remotely/locally when provisioned as Device Owner.
     * Returns true if the reboot request was accepted by the system.
     */
    fun rebootDevice(): Boolean {
        if (!isDeviceOwner()) return false
        return try {
            dpm.reboot(adminComponent)
            true
        } catch (e: SecurityException) {
            Log.w(TAG, "Reboot failed: ${e.message}")
            false
        }
    }

    /**
     * Collects diagnostic status information for the Internal Admin Panel, including Device Owner
     * state, Lock Task Mode state, and battery/charging telemetry.
     */
    fun getStatus(isMaintenanceMode: Boolean): KioskStatus {
        val batteryIntent = appContext.registerReceiver(
            null,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        )
        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val percent = if (level >= 0 && scale > 0) (level * 100) / scale else -1

        return KioskStatus(
            isDeviceOwner = isDeviceOwner(),
            isLockTaskPermitted = isLockTaskPermitted(),
            isLockTaskModeActive = isInLockTaskMode(),
            isMaintenanceMode = isMaintenanceMode,
            isCharging = isCharging,
            batteryPercent = percent
        )
    }

    /**
     * Returns the list of Android [UserManager] restrictions enforced while kiosk mode is active.
     * Intentionally omits `DISALLOW_DEBUGGING_FEATURES` so developers/IT retain ADB access,
     * and omits `DISALLOW_ADJUST_VOLUME` to avoid muting accessibility/audio prompts.
     */
    private fun getKioskUserRestrictions(): List<String> = buildList {
        add(UserManager.DISALLOW_FACTORY_RESET)
        add(UserManager.DISALLOW_SAFE_BOOT)
        add(UserManager.DISALLOW_MOUNT_PHYSICAL_MEDIA)
        add(UserManager.DISALLOW_ADD_USER)
        add(UserManager.DISALLOW_CREATE_WINDOWS)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            add(UserManager.DISALLOW_SYSTEM_ERROR_DIALOGS)
        }
    }

    companion object {
        private const val TAG = "KioskManager"
    }
}
