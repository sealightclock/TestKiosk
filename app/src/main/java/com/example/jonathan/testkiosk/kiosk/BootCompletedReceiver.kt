package com.example.jonathan.testkiosk.kiosk

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.jonathan.testkiosk.MainActivity

/**
 * Broadcast receiver that launches [MainActivity] automatically after the device boots
 * or after the kiosk package is silently updated.
 *
 * This works alongside the Device Owner persistent Home launcher policy so that the kiosk
 * reliably comes to the foreground after power cycles, even if the persistent Home preference
 * has not yet been applied.
 */
class BootCompletedReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }

        Log.i(TAG, "Received $action; launching kiosk MainActivity")

        // Ensure kiosk policies are re-established on reboot before bringing MainActivity forward.
        val kioskManager = KioskManager(context.applicationContext)
        kioskManager.applyDeviceOwnerKioskPolicies()

        val launchIntent = Intent(context.applicationContext, MainActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
        }
        try {
            context.applicationContext.startActivity(launchIntent)
        } catch (e: Exception) {
            // On Android 10+ without Device Owner or Home role, background activity launch may be restricted.
            Log.w(TAG, "Unable to launch MainActivity from $action: ${e.message}")
        }
    }

    companion object {
        private const val TAG = "KioskBootReceiver"
    }
}
