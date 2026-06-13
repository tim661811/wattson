package dev.wattson.app

import android.app.Application
import dev.wattson.state.DeviceFleetStateStore

/**
 * App-scoped singletons. The foreground service writes into [stateStore]; the
 * UI collects from it. One instance for the whole process keeps both surfaces
 * on the same state (design L4) without a DI framework this app doesn't need.
 */
class WattsonApplication : Application() {
    val stateStore = DeviceFleetStateStore()
    val userIdStore by lazy { UserIdStore(this) }
}
