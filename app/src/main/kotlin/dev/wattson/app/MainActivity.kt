package dev.wattson.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat

private val REQUIRED_PERMISSIONS = arrayOf(
    Manifest.permission.BLUETOOTH_SCAN,
    Manifest.permission.BLUETOOTH_CONNECT,
    Manifest.permission.POST_NOTIFICATIONS,
)

class MainActivity : ComponentActivity() {
    @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val application = application as WattsonApplication
        setContent {
            val windowSizeClass = calculateWindowSizeClass(this)
            val isExpanded = windowSizeClass.widthSizeClass == WindowWidthSizeClass.Expanded
            WattsonTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    WattsonNavigation(application, isExpanded)
                }
            }
        }
    }
}

@Composable
private fun WattsonNavigation(application: WattsonApplication, isExpanded: Boolean) {
    val context = LocalContext.current
    var onboarded by remember { mutableStateOf(application.userIdStore.load() != null) }

    // All-or-nothing on purpose: a denied notification permission also blocks the
    // start, even though the service could legally run with an invisible
    // notification. Frame 05 of the onboarding design presents both permissions
    // as one set, so the grant is requested as one set too.
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        if (grants.values.all { it }) WattsonService.start(context)
    }

    fun startServiceWithPermissions() {
        val alreadyGranted = REQUIRED_PERMISSIONS.all { permission ->
            ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
        }
        if (alreadyGranted) WattsonService.start(context) else permissionLauncher.launch(REQUIRED_PERMISSIONS)
    }

    if (onboarded) {
        // Covers both the relaunch of an already-onboarded app and the moment
        // onboarding completes (the state flip recomposes into this branch).
        LaunchedEffect(Unit) { startServiceWithPermissions() }
        DashboardScreen(application.stateStore, expanded = isExpanded)
    } else {
        OnboardingScreen(
            userIdStore = application.userIdStore,
            onOnboarded = { onboarded = true },
        )
    }
}

