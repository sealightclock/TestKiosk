# TestKiosk

## Requirements:

Create a kiosk app such as those that run on a big screen for ordering food in fast-food restaurant chains such as Taco Bell. It behaves differently than normal user apps.

Following are some initial requirements:

[1] It should be automatically launched at boot, and stay in the foreground.

[2] It should not display bottom system buttons such as Recents, Launcher Home, Back.

[3] It should hide the top system bar.

[4] A normal external user should not be able to exit the kiosk mode.

[5] However, implement a secret way of exiting the kiosk mode for internal users. For example, tap one of the 4 corners 10 times quickly. But feel free to implement another better way of exiting the kiosk mode.

[6] There may be other requirements for a kiosk app. Please implement them.

[7] There may be different ways of implementing the kiosk app, such as Device Owner, MDM, etc. Choose one that is the most widely used.

---

## Implementation Overview

### Architecture Choice (`[7]`): Android Enterprise Dedicated Device (Device Owner + Lock Task Mode)
This app implements Android's official, most widely used commercial kiosk architecture: a **Device Owner (mini-DPC) + Lock Task Mode** solution (`KioskDeviceAdminReceiver` + `KioskManager`).

- When provisioned as **Device Owner**, the OS enforces true single-app lockdown (Lock Task Mode, persistent Home launcher, status bar/keyguard blocking, and user restrictions).
- When run on a regular unprovisioned device or emulator during development, the app gracefully runs with immersive full-screen mode, Back/hardware-key interception, keep-screen-on, idle auto-reset, and the full ordering + Admin Console experience (displaying the exact ADB provisioning command inside the Admin Console).

### How Each Requirement Is Implemented

| Req | Implementation |
| --- | --- |
| **[1] Boot Auto-Launch & Stay in Foreground** | `MainActivity` declares a `CATEGORY_HOME` + `CATEGORY_DEFAULT` intent filter and `KioskManager` registers it via `DevicePolicyManager.addPersistentPreferredActivity()`. `BootCompletedReceiver` (`BOOT_COMPLETED` / `MY_PACKAGE_REPLACED`) also re-applies policies and launches `MainActivity` on startup. `launchMode="singleTask"`, `lockTaskMode="if_whitelisted"`, and Lock Task Mode keep the app permanently in the foreground. |
| **[2] Hide Bottom System Buttons (Recents, Home, Back)** | `DevicePolicyManager.setLockTaskFeatures(LOCK_TASK_FEATURE_NONE)` removes Home and Overview/Recents on API 28+, `SystemUiController.hideSystemBars()` hides the navigation bar via `WindowInsetsControllerCompat`, and `OnBackPressedCallback` blocks Back navigation while in kiosk mode. |
| **[3] Hide Top System Bar** | `DevicePolicyManager.setStatusBarDisabled(true)` disables status bar expansion and notification shade, paired with immersive `WindowInsetsCompat.Type.systemBars()` hiding and display-cutout edge-to-edge layout. |
| **[4] Prevent External Users from Exiting** | Full Lock Task Mode (`setLockTaskPackages` allowlisting only this app), `LOCK_TASK_FEATURE_NONE` (also disables the power menu dialog), `DISALLOW_SAFE_BOOT`, `DISALLOW_FACTORY_RESET`, `DISALLOW_ADD_USER`, `DISALLOW_MOUNT_PHYSICAL_MEDIA`, `DISALLOW_CREATE_WINDOWS` (blocks third-party overlays/toasts), and hardware key suppression (`onKeyDown` / `onKeyUp`). |
| **[5] Secret Internal Admin Exit** | **5 rapid taps in the invisible top-left corner** (within 3 seconds, no visual ripple) opens a self-contained **Admin PIN Keypad Dialog** (salted SHA-256 hash + 5-attempt / 30-second brute-force lockout). Default PIN: **`2580`** (changeable inside the Admin Console). Once authenticated, staff can exit kiosk mode, jump to Android Home or System Settings, reboot the device, or re-lock the kiosk. |
| **[6] Additional Kiosk Features** | **Keep Screen Always On** (`FLAG_KEEP_SCREEN_ON` + `STAY_ON_WHILE_PLUGGED_IN`), **Lock Screen / Keyguard Bypass** (`setKeyguardDisabled` + `setShowWhenLocked`/`setTurnScreenOn`), **Crash Auto-Recovery Watchdog** (`KioskUncaughtExceptionHandler` with crash-loop guard + `DISALLOW_SYSTEM_ERROR_DIALOGS`), **Customer Inactivity Auto-Reset** (60s idle timeout → 15s countdown warning → clears cart and returns to Attract Screen), **Screen Burn-In Drift Animation** on the Attract Screen, **Battery/Power Diagnostics**, and an **Adaptive Big-Screen Self-Ordering UI**. |

---

## Provisioning Device Owner (Development & Testing)

1. Install the app on a freshly wiped Android device or emulator with **no Google/user accounts** configured.
2. Run the following ADB command to set this app as Device Owner:
   ```bash
   adb shell dpm set-device-owner com.example.jonathan.testkiosk/.kiosk.KioskDeviceAdminReceiver
   ```
3. Launch **TestKiosk** (or reboot the device). It will automatically enter Lock Task Mode with all system bars hidden.
4. To exit kiosk mode as an administrator:
   - Tap the **top-left corner 5 times rapidly** (within 3 seconds).
   - Enter the Admin PIN (default: **`2580`**).
   - Tap **Exit Kiosk Mode (Unlock Device)**, **Android Home**, or **System Settings**.
5. To remove Device Owner on a debug build during development:
   ```bash
   adb shell dpm remove-active-admin com.example.jonathan.testkiosk/.kiosk.KioskDeviceAdminReceiver
   ```

> **Production Note:** For fleet deployments, provision Device Owner using Android Enterprise QR-code enrollment, Zero-Touch enrollment, or an EMM, and change the default Admin PIN immediately after setup.
