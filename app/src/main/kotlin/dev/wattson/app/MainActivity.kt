// app/src/main/kotlin/dev/wattson/app/MainActivity.kt
package dev.wattson.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import dev.wattson.dashboard.ReadingFormat

private val REQUIRED_PERMISSIONS = arrayOf(
    Manifest.permission.BLUETOOTH_SCAN,
    Manifest.permission.BLUETOOTH_CONNECT,
    Manifest.permission.POST_NOTIFICATIONS,
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val application = application as WattsonApplication
        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    FleetStatusScreen(application)
                }
            }
        }
    }
}

/** Temporary pre-design screen: User ID entry + start, and a raw fleet dump. */
@Composable
private fun FleetStatusScreen(application: WattsonApplication) {
    val context = LocalContext.current
    val devices by application.stateStore.devices.collectAsState()
    var userId by remember { mutableStateOf(application.userIdStore.load() ?: "") }

    // All-or-nothing on purpose for this temporary screen: a denied notification
    // permission also blocks the start, even though the service could legally run
    // with an invisible notification. The real onboarding flow refines this.
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        if (grants.values.all { it }) {
            application.userIdStore.save(userId.trim())
            WattsonService.start(context)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Wattson", style = MaterialTheme.typography.titleLarge)

        OutlinedTextField(
            value = userId,
            onValueChange = { userId = it },
            label = { Text("EcoFlow User ID") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        Button(
            onClick = {
                val alreadyGranted = REQUIRED_PERMISSIONS.all {
                    ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
                }
                if (alreadyGranted) {
                    application.userIdStore.save(userId.trim())
                    WattsonService.start(context)
                } else {
                    permissionLauncher.launch(REQUIRED_PERMISSIONS)
                }
            },
            enabled = userId.isNotBlank(),
        ) {
            Text("Start")
        }

        devices.values.forEach { device ->
            Text("${device.displayName}: ${device.phase}${device.statusMessage?.let { " ($it)" } ?: ""}")
            device.readings.values.forEach { reading ->
                Text("  ${reading.label}: ${ReadingFormat.value(reading.value)} ${reading.unit}")
            }
        }
        if (devices.isEmpty()) {
            Text("No devices yet. Start the service and power on the EcoFlow gear.")
        }
    }
}
