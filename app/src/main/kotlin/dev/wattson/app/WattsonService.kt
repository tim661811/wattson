package dev.wattson.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import androidx.core.app.NotificationCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import dev.wattson.state.ConnectionPhase
import dev.wattson.state.DeviceState
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * L4 foreground service: owns the BLE fleet so connections survive the activity
 * being backgrounded (driving with the screen off is the whole point). The
 * notification doubles as the at-a-glance status line.
 */
class WattsonService : LifecycleService() {
    private var fleetCoordinator: FleetCoordinator? = null
    private var notificationUpdateJob: Job? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        val application = application as WattsonApplication
        val userId = application.userIdStore.load()
        if (userId == null) {
            // Not onboarded; nothing to connect with. The UI never starts us in this state.
            stopSelf()
            return START_NOT_STICKY
        }
        createNotificationChannel()
        startForeground(
            NOTIFICATION_ID,
            buildNotification("Connecting to EcoFlow devices"),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
        )
        if (fleetCoordinator == null) {
            // lifecycleScope must stay a main-thread scope: the coordinators rely on it
            // for single-thread confinement of all BLE state transitions.
            fleetCoordinator = FleetCoordinator(this, userId, application.stateStore, lifecycleScope).also { it.start() }
            notificationUpdateJob = lifecycleScope.launch {
                application.stateStore.devices.collect { devices ->
                    notificationManager().notify(NOTIFICATION_ID, buildNotification(summarize(devices)))
                }
            }
        }
        // NOT_STICKY on purpose: a sticky restart after the user dismissed the app
        // (recents swipe kills the process on many OEMs) resurrects the notification
        // they just tried to get rid of. If the user wants monitoring, the app start
        // path brings the service back.
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Swiping the app away in recents means "I am done": stop monitoring and
        // drop the notification. Keep-alive-while-driving is the backgrounded or
        // screen-off app, not a dismissed one.
        stopSelf()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        // Cancel the updater BEFORE tearing the fleet down: teardown emits state
        // changes, and a notify() landing after stopForeground would resurrect the
        // notification as an undismissable orphan.
        notificationUpdateJob?.cancel()
        notificationUpdateJob = null
        fleetCoordinator?.stop()
        fleetCoordinator = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        notificationManager().cancel(NOTIFICATION_ID)
        super.onDestroy()
    }

    private fun summarize(devices: Map<String, DeviceState>): String {
        if (devices.isEmpty()) return "Scanning for EcoFlow devices"
        return devices.values.joinToString(" · ") { device ->
            // battery_soc is the one key both current handlers emit; this is the temporary
            // status line, not fleet-wide logic.
            val battery = device.readings["battery_soc"]?.let { " ${it.value.toInt()}%" } ?: ""
            val phaseLabel = when (device.phase) {
                ConnectionPhase.AUTHENTICATED -> "connected$battery"
                ConnectionPhase.RECONNECTING -> "reconnecting"
                ConnectionPhase.DISCONNECTED -> "disconnected"
                else -> "connecting"
            }
            "${device.displayName}: $phaseLabel"
        }
    }

    private fun buildNotification(contentText: String): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, WattsonService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle("Wattson")
            .setContentText(contentText)
            .setContentIntent(openAppIntent)
            .addAction(0, "Stop", stopIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }

    private fun createNotificationChannel() {
        notificationManager().createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Device connection", NotificationManager.IMPORTANCE_LOW),
        )
    }

    private fun notificationManager(): NotificationManager =
        getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    companion object {
        private const val CHANNEL_ID = "wattson_connection"
        private const val NOTIFICATION_ID = 1
        const val ACTION_STOP = "dev.wattson.app.STOP"

        fun start(context: Context) {
            context.startForegroundService(Intent(context, WattsonService::class.java))
        }
    }
}
