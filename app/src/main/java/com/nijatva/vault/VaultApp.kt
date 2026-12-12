package com.nijatva.vault

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.os.Bundle

/**
 * Locks the vault when the app has been away longer than the user allows.
 *
 * Counting started activities means moving between the vault's own screens is not
 * "leaving the app", while pressing Home, switching apps or locking the phone is.
 */
class VaultApp : Application(), Application.ActivityLifecycleCallbacks {

    private var started = 0
    private var backgroundAt = 0L

    override fun onCreate() {
        super.onCreate()
        registerActivityLifecycleCallbacks(this)
    }

    override fun onActivityStarted(activity: Activity) {
        started++
        if (started == 1) checkAutoLock(activity)
    }

    override fun onActivityStopped(activity: Activity) {
        started--
        if (started <= 0) {
            started = 0
            backgroundAt = System.currentTimeMillis()
        }
    }

    private fun checkAutoLock(current: Activity) {
        val store = Profile.store(this)
        if (!store.isUnlocked() || backgroundAt == 0L || current is UnlockActivity) return

        val seconds = Prefs(this).autoLockSeconds
        val away = System.currentTimeMillis() - backgroundAt
        if (seconds > 0 && away < seconds * 1000L) return

        store.lock()
        Prefs(this).log("Vault locked automatically")
        startActivity(
            Intent(this, UnlockActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
        )
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
    override fun onActivityResumed(activity: Activity) {}
    override fun onActivityPaused(activity: Activity) {}
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
    override fun onActivityDestroyed(activity: Activity) {}
}
