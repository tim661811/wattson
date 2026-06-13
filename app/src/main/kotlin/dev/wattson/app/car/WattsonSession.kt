package dev.wattson.app.car

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.core.content.ContextCompat
import dev.wattson.app.WattsonApplication
import dev.wattson.app.WattsonService

class WattsonSession : Session() {
    override fun onCreateScreen(intent: Intent): Screen {
        val application = carContext.applicationContext as WattsonApplication
        // The phone owns BLE. If it is already permitted but not yet running (car
        // launched first), start it so the store fills. Starting a foreground service
        // can be denied depending on app state; if so, the screen simply shows
        // placeholders until the phone app is opened, so never let that crash here.
        if (hasBluetoothConnect()) {
            runCatching { WattsonService.start(carContext) }
        }
        return WattsonCarScreen(carContext, application.stateStore)
    }

    private fun hasBluetoothConnect(): Boolean =
        ContextCompat.checkSelfPermission(carContext, Manifest.permission.BLUETOOTH_CONNECT) ==
            PackageManager.PERMISSION_GRANTED
}
