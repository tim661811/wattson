package dev.wattson.app

import android.Manifest
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Surface
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver

private val REQUIRED_PERMISSIONS = arrayOf(
    Manifest.permission.BLUETOOTH_SCAN,
    Manifest.permission.BLUETOOTH_CONNECT,
    Manifest.permission.POST_NOTIFICATIONS,
)

class MainActivity : ComponentActivity() {
    @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Android 15+ enforces edge-to-edge for targetSdk 35, so opt in explicitly
        // everywhere for one consistent behavior: the dark background extends behind
        // the (transparent, light-iconed) system bars, and the content below pads
        // itself out of them.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        // Dev-build convenience: keep the screen on while poking at live readings.
        // Debuggable-flag gated (not a BuildConfig dependency); release builds sleep
        // normally until keep-screen-on becomes a real setting (wall-tablet use).
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        val application = application as WattsonApplication
        setContent {
            val windowSizeClass = calculateWindowSizeClass(this)
            val isExpanded = windowSizeClass.widthSizeClass == WindowWidthSizeClass.Expanded
            WattsonTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    // Keep all content out of the status bar, navigation bar, display
                    // cutout, and keyboard, while the Surface background still fills
                    // the whole window behind them.
                    Box(modifier = Modifier.safeDrawingPadding()) {
                        WattsonNavigation(application, isExpanded)
                    }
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
    ) { _ ->
        // Result intentionally unused: dismissing the system dialog resumes the
        // activity, and the ON_RESUME observer below re-checks and starts the
        // service. One start path, not two.
    }

    fun allPermissionsGranted(): Boolean = REQUIRED_PERMISSIONS.all { permission ->
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    }

    if (onboarded) {
        // Re-checked on EVERY resume, not just once: a user who denied the
        // permissions at onboarding and later granted them in Settings must heal
        // when they return to the app, instead of being stranded on the scanning
        // state until a full relaunch. The system prompt itself fires at most
        // once per activity instance, so the denied path is never a nag loop.
        val lifecycleOwner = LocalLifecycleOwner.current
        var alreadyPrompted by remember { mutableStateOf(false) }
        DisposableEffect(lifecycleOwner) {
            val resumeObserver = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    if (allPermissionsGranted()) {
                        WattsonService.start(context)
                    } else if (!alreadyPrompted) {
                        alreadyPrompted = true
                        permissionLauncher.launch(REQUIRED_PERMISSIONS)
                    }
                }
            }
            lifecycleOwner.lifecycle.addObserver(resumeObserver)
            onDispose { lifecycleOwner.lifecycle.removeObserver(resumeObserver) }
        }
        DashboardScreen(application.stateStore, expanded = isExpanded)
    } else {
        OnboardingScreen(
            userIdStore = application.userIdStore,
            onOnboarded = { onboarded = true },
        )
    }
}

