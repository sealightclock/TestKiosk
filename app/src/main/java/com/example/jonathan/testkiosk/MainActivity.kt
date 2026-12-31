package com.example.jonathan.testkiosk

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.jonathan.testkiosk.kiosk.KioskManager
import com.example.jonathan.testkiosk.kiosk.KioskPinAuthenticator
import com.example.jonathan.testkiosk.kiosk.KioskStatus
import com.example.jonathan.testkiosk.kiosk.KioskUncaughtExceptionHandler
import com.example.jonathan.testkiosk.kiosk.SharedPrefsPinStorage
import com.example.jonathan.testkiosk.kiosk.SystemUiController
import com.example.jonathan.testkiosk.ui.KioskAppRoot
import com.example.jonathan.testkiosk.ui.theme.TestKioskTheme

/**
 * Primary kiosk [ComponentActivity] hosting the self-ordering UI and enforcing kiosk lifecycle
 * controls (Lock Task Mode, immersive system bar hiding, Back/hardware key blocking,
 * crash auto-recovery, and inactivity touch tracking).
 */
class MainActivity : ComponentActivity() {

    private lateinit var kioskManager: KioskManager
    private lateinit var pinAuthenticator: KioskPinAuthenticator

    /**
     * Tracks whether an authorized administrator has intentionally exited kiosk mode for
     * maintenance. Reset automatically after a full device reboot so unattended power cycles
     * always boot back into locked kiosk mode.
     */
    private var isMaintenanceMode by mutableStateOf(false)

    /** True while the Admin PIN dialog or Admin Console is displayed on screen. */
    private var isAdminOverlayVisible by mutableStateOf(false)

    /** Monotonically incremented on every touch event to reset the customer inactivity timer. */
    private var interactionTick by mutableIntStateOf(0)

    /** Current diagnostic snapshot observed by the Internal Admin Console. */
    private var kioskStatus by mutableStateOf(
        KioskStatus(
            isDeviceOwner = false,
            isLockTaskPermitted = false,
            isLockTaskModeActive = false,
            isMaintenanceMode = false,
            isCharging = false,
            batteryPercent = -1
        )
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Install automatic crash-recovery watchdog before initializing UI.
        KioskUncaughtExceptionHandler.install(this)

        kioskManager = KioskManager(this)
        pinAuthenticator = KioskPinAuthenticator(SharedPrefsPinStorage(this))

        isMaintenanceMode = savedInstanceState?.getBoolean(KEY_MAINTENANCE_MODE, false) ?: false

        // Configure edge-to-edge, display cutouts, wake-over-lockscreen, and keep-screen-on.
        enableEdgeToEdge()
        SystemUiController.configureKioskWindow(this)

        // Suppress Back button and predictive-back gestures while kiosk mode is active.
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (isMaintenanceMode) {
                        // Allow normal back navigation only when an administrator has unlocked the kiosk.
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                        isEnabled = true
                    }
                }
            }
        )

        refreshKioskStatus()

        setContent {
            TestKioskTheme {
                KioskAppRoot(
                    kioskStatus = kioskStatus,
                    adbProvisioningCommand = kioskManager.getAdbProvisioningCommand(),
                    interactionTick = interactionTick,
                    onVerifyPin = { enteredPin ->
                        pinAuthenticator.verifyPin(enteredPin, System.currentTimeMillis())
                    },
                    onUpdatePin = { newPin -> pinAuthenticator.updatePin(newPin) },
                    onExitKioskMode = { exitKioskMode() },
                    onReenterKioskMode = { enterKioskMode() },
                    onOpenHomeLauncher = { exitToSystemHome() },
                    onOpenSystemSettings = { exitToSystemSettings() },
                    onRebootDevice = { kioskManager.rebootDevice() },
                    onAdminOverlayVisibilityChanged = { visible ->
                        isAdminOverlayVisible = visible
                        if (visible) {
                            refreshKioskStatus()
                        } else if (!isMaintenanceMode) {
                            SystemUiController.hideSystemBars(window)
                        }
                    }
                )
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_MAINTENANCE_MODE, isMaintenanceMode)
    }

    override fun onResume() {
        super.onResume()
        if (!isMaintenanceMode) {
            kioskManager.enterKioskMode(this)
            SystemUiController.hideSystemBars(window)
        } else {
            SystemUiController.showSystemBars(window)
        }
        refreshKioskStatus()
    }

    /**
     * Re-hides system bars whenever window focus returns (for example, after transient gestures
     * or dismissing internal dialogs) so the top and bottom system bars never remain visible.
     */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && !isMaintenanceMode) {
            SystemUiController.hideSystemBars(window)
        }
    }

    /**
     * Observes every touch interaction at the window level to reset the idle session timer.
     */
    override fun dispatchTouchEvent(ev: MotionEvent?): Boolean {
        if (ev?.action == MotionEvent.ACTION_DOWN) {
            interactionTick += 1
        }
        return super.dispatchTouchEvent(ev)
    }

    /**
     * Intercepts hardware key presses (volume, app switch, search, menu, assist) while locked in
     * kiosk mode so public users cannot alter device volume or invoke system shortcuts.
     */
    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (!isMaintenanceMode && !isAdminOverlayVisible && keyCode in BLOCKED_KIOSK_KEYS) {
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    /**
     * Consumes matching key-up events for hardware keys blocked during kiosk mode.
     */
    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        if (!isMaintenanceMode && !isAdminOverlayVisible && keyCode in BLOCKED_KIOSK_KEYS) {
            return true
        }
        return super.onKeyUp(keyCode, event)
    }

    /** Enters full kiosk lockdown, hides system bars, and updates diagnostic state. */
    private fun enterKioskMode() {
        isMaintenanceMode = false
        kioskManager.enterKioskMode(this)
        SystemUiController.hideSystemBars(window)
        refreshKioskStatus()
    }

    /** Exits kiosk lockdown into maintenance mode and restores system bars and policies. */
    private fun exitKioskMode() {
        isMaintenanceMode = true
        kioskManager.exitKioskMode(this)
        SystemUiController.showSystemBars(window)
        refreshKioskStatus()
    }

    /** Exits kiosk mode and navigates the administrator to the standard Android Home launcher. */
    private fun exitToSystemHome() {
        exitKioskMode()
        val homeIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        startActivity(homeIntent)
    }

    /** Exits kiosk mode and opens Android System Settings for device maintenance. */
    private fun exitToSystemSettings() {
        exitKioskMode()
        val settingsIntent = Intent(Settings.ACTION_SETTINGS).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        startActivity(settingsIntent)
    }

    private fun refreshKioskStatus() {
        kioskStatus = kioskManager.getStatus(isMaintenanceMode = isMaintenanceMode)
    }

    companion object {
        private const val KEY_MAINTENANCE_MODE = "key_maintenance_mode"

        private val BLOCKED_KIOSK_KEYS = setOf(
            KeyEvent.KEYCODE_VOLUME_UP,
            KeyEvent.KEYCODE_VOLUME_DOWN,
            KeyEvent.KEYCODE_VOLUME_MUTE,
            KeyEvent.KEYCODE_APP_SWITCH,
            KeyEvent.KEYCODE_SEARCH,
            KeyEvent.KEYCODE_MENU,
            KeyEvent.KEYCODE_ASSIST
        )
    }
}
