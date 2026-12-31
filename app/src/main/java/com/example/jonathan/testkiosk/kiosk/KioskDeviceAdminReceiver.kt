package com.example.jonathan.testkiosk.kiosk

import android.app.admin.DeviceAdminReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.UserManager
import android.util.Log

/**
 * Device Policy Controller (DPC) receiver for Android Enterprise Dedicated Device (Kiosk) mode.
 *
 * When provisioned as the Device Owner (for example via `adb shell dpm set-device-owner`,
 * QR-code enrollment, or Zero-Touch), this receiver grants the app permission to enforce
 * Lock Task Mode, suppress system bars and error dialogs, set itself as the persistent Home
 * launcher, and apply hardware/user lockdown restrictions.
 */
class KioskDeviceAdminReceiver : DeviceAdminReceiver() {

    /**
     * Applies baseline error-dialog suppression immediately when Device Admin / Owner is enabled.
     */
    override fun onEnabled(context: Context, intent: Intent) {
        super.onEnabled(context, intent)
        Log.i(TAG, "Kiosk Device Admin enabled")

        val dpm = getManager(context)
        if (dpm.isDeviceOwnerApp(context.packageName) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            // Suppress system crash/ANR dialogs so public kiosk users never see system error prompts.
            dpm.addUserRestriction(getWho(context), UserManager.DISALLOW_SYSTEM_ERROR_DIALOGS)
        }
    }

    /**
     * Blocks background apps and services from drawing overlay windows, toasts, or dialogs
     * on top of the kiosk UI as soon as Lock Task Mode starts.
     */
    override fun onLockTaskModeEntering(context: Context, intent: Intent, pkg: String) {
        super.onLockTaskModeEntering(context, intent, pkg)
        Log.i(TAG, "Entering Lock Task Mode for package: $pkg")

        val dpm = getManager(context)
        if (dpm.isDeviceOwnerApp(context.packageName)) {
            dpm.addUserRestriction(getWho(context), UserManager.DISALLOW_CREATE_WINDOWS)
        }
    }

    /**
     * Removes the window-creation block when an authorized administrator exits Lock Task Mode.
     */
    override fun onLockTaskModeExiting(context: Context, intent: Intent) {
        super.onLockTaskModeExiting(context, intent)
        Log.i(TAG, "Exiting Lock Task Mode")

        val dpm = getManager(context)
        if (dpm.isDeviceOwnerApp(context.packageName)) {
            dpm.clearUserRestriction(getWho(context), UserManager.DISALLOW_CREATE_WINDOWS)
        }
    }

    companion object {
        private const val TAG = "KioskDeviceAdmin"

        /**
         * Returns the [ComponentName] referencing this [DeviceAdminReceiver] for use with
         * [android.app.admin.DevicePolicyManager] APIs.
         */
        fun getComponentName(context: Context): ComponentName {
            return ComponentName(context.applicationContext, KioskDeviceAdminReceiver::class.java)
        }
    }
}
