package com.example.lockscreen

import android.content.ComponentName
import android.service.notification.NotificationListenerService
import com.example.data.preferences.ThemePreferencesRepository

/**
 * Keep-alive anchor. This service reads NO notifications. Once the user grants
 * "Notification access", Android itself binds this service (in the :standby process) at boot and
 * re-binds it automatically whenever the process dies, e.g. after the app is swiped away in
 * Recents. Each time it connects we make sure LockScreenService (screen on/off listener) is running.
 */
class StandbyListenerService : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        reviveStandby()
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        if (ThemePreferencesRepository.isLockscreenFlagActive(this)) {
            runCatching {
                requestRebind(ComponentName(this, StandbyListenerService::class.java))
            }
        }
    }

    private fun reviveStandby() {
        if (!ThemePreferencesRepository.isLockscreenFlagActive(this)) return
        StandbyWatchdogJobService.schedule(applicationContext)
        StandbyWatchdogReceiver.schedulePeriodicWatchdog(applicationContext)
        if (!LockScreenService.isRunning) {
            OverlayAnchorManager.startWithAnchorRetry(applicationContext) {
                LockScreenService.start(applicationContext)
            }
        }
    }
}
