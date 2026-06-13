package dev.wattson.app.car

import android.content.pm.ApplicationInfo
import androidx.car.app.CarAppService
import androidx.car.app.Session
import androidx.car.app.validation.HostValidator

/**
 * The Android Auto entry point. v1 is sideloaded in developer mode, so debug
 * builds allow any host; a release build pins the known Android Auto hosts.
 */
class WattsonCarAppService : CarAppService() {
    override fun createHostValidator(): HostValidator {
        val debuggable = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        return if (debuggable) {
            HostValidator.ALLOW_ALL_HOSTS_VALIDATOR
        } else {
            // TODO (release hardening): replace the library sample allowlist with the real
            // Android Auto host signatures before shipping any non-debuggable build. This
            // branch is dead code in the sideloaded developer-mode v1 (always debuggable).
            HostValidator.Builder(applicationContext)
                .addAllowedHosts(androidx.car.app.R.array.hosts_allowlist_sample)
                .build()
        }
    }

    override fun onCreateSession(): Session = WattsonSession()
}
