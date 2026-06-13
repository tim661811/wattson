# Phase 3: Android Auto Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking. Pair with `parallel-subagent-implementation` (batch the independent tasks, main agent commits, reviews stay mandatory).

**Goal:** Add the Android Auto car surface to Wattson: a read-only `GridTemplate` of five cells rendering the existing `DeviceFleetStateStore`, after refreshing the build toolchain to AGP 9.x and adding per-device reading timestamps so both the car and the phone hero can show staleness.

**Architecture:** The car surface is a second window onto the same running state, not a new app. A `CarAppService` / `Session` / `Screen` collects the same `devices: StateFlow` the phone collects and maps it through a new pure-`:core` `CarDashboard.build(...)` that returns plain cell descriptors. All cell-selection, formatting, charger-mode-label, and staleness logic lives in `:core` (JVM-unit-tested); the Android `Screen` only renders the descriptors into Car App Library templates. No new state layer, no second BLE path: `WattsonService` already owns the radio.

**Tech Stack:** Kotlin, Gradle multi-module (`:protocol` JVM, `:core` JVM, `:app` Android), AGP 9.x, androidx.car.app (Car App Library, projected), kotlinx.coroutines `StateFlow`, JUnit (JVM suites).

---

## Scope decisions locked with Tim (2026-06-13)

- **Toolchain:** jump to the latest AGP 9.x line (structural migration), not a conservative 8.x bump.
- **AC-ports cell (design cell 03):** deferred to Phase 4. No handler parses the Delta's AC-inverter on/off state today, and adding it needs a real captured fixture plus the Phase 4 toggle anyway. Phase 3 ships **five** read-only cells, not six.
- **Staleness:** add per-device reading timestamps to `DeviceState` now, consume them on the car cells **and** wire the phone hero's "Ns STALE" treatment (closes the Phase 2 commented omission so the new infra is not half-used).

## The five car cells (from `docs/design/UI/android-auto.html`)

| Slot | Primary (example) | Secondary | Bound reading | Placeholder (device absent) |
|------|-------------------|-----------|---------------|------------------------------|
| BATTERY | `98 %` | `Delta 3 Plus` | `delta-3-plus:battery_soc` | `—` / `Finding Delta 3 Plus` |
| ALTERNATOR_STATE | `Charging` / `Idle` / `Maintenance` / `Reverse` | `Alternator` | `alternator-charger:charger_mode` | `—` / `Finding alternator` |
| NET_FLOW | `+245 W` / `-180 W` / `0 W` | `Net flow` | `derived:net_power` | `—` / `Net flow` |
| TIME_REMAINING | `3 h 20 min` / `99+ h` | `To full` (charging) / `To empty` (else) | `delta-3-plus:charge_remaining_minutes` or `:discharge_remaining_minutes` | `—` / `Battery time` |
| CAR_BATTERY | `12.6 V` | `Car battery` | `alternator-charger:car_battery_voltage` | `— V` / `Finding alternator` |

Cells 02 (alternator) and 03 (AC ports) are drawn as Phase 4 toggles in the design; in Phase 3 cell 02 renders read-only and the AC-ports cell does not ship. The car uses **short** charger labels (`Maintenance`, `Reverse`) where the phone uses long ones (`Battery maintenance`, `Reverse charging`); both come from one `:core` source (Task 2).

## File structure

Created:
- `core/src/main/kotlin/dev/wattson/dashboard/ChargerMode.kt` — single source of charger-mode labels (long + short).
- `core/src/main/kotlin/dev/wattson/dashboard/Staleness.kt` — staleness threshold + age helper.
- `core/src/main/kotlin/dev/wattson/dashboard/CarDashboard.kt` — pure builder of the five `CarCell` descriptors.
- `core/src/test/kotlin/dev/wattson/dashboard/ChargerModeTest.kt`, `CarDashboardTest.kt`
- `core/src/test/kotlin/dev/wattson/state/DeviceFleetStateStoreTimestampTest.kt`
- `app/src/main/kotlin/dev/wattson/app/car/WattsonCarAppService.kt`, `WattsonSession.kt`, `WattsonCarScreen.kt`
- `app/src/main/res/xml/automotive_app_desc.xml`
- `app/src/main/res/drawable/ic_car_battery.xml`, `ic_car_alternator.xml`, `ic_car_netflow.xml`, `ic_car_time.xml`, `ic_car_voltage.xml`

Modified:
- `gradle/wrapper/gradle-wrapper.properties`, root `build.gradle.kts`, `app/build.gradle.kts`, `gradle.properties` (toolchain).
- `core/.../state/DeviceFleetStateStore.kt` (clock + `lastReadingAt`).
- `core/.../dashboard/DefaultDashboardGenerator.kt` (charger labels from `ChargerMode`).
- `core/.../dashboard/ReadingFormat.kt` (`signedWatts`).
- `app/.../DashboardScreen.kt` (charger label via `ChargerMode`; hero staleness).
- `app/src/main/AndroidManifest.xml` (CarAppService, car metadata).

---

## Task 1: Toolchain refresh to AGP 9.x

**Execute this task as the main agent with live build feedback, not a blind subagent.** AGP 9 is a structural migration (built-in Kotlin, removed `kotlinOptions`, raised minimums); exact version interplay between AGP's built-in Kotlin, the Compose plugin, and Gradle must be confirmed against real error output. Adjust the pinned versions below if the build reports an incompatibility, then re-run the gates.

**Target versions (starting point):**
- Gradle `9.5.1` (latest stable; satisfies AGP 9.2's min Gradle 9.4.1)
- AGP `9.2.0` (latest stable)
- Kotlin `2.3.21` for the Compose/serialization plugins and the app's built-in-Kotlin override. (`2.3.21` is the version the AGP 9.2 docs pair; `2.4.0` is latest overall but lags AGP validation. Try `2.3.21` first; bump to `2.4.0` only if the Compose plugin at `2.4.0` resolves and both suites stay green.)
- `compileSdk` / `targetSdk` `36`, Build Tools `36.0.0` (AGP 9 default). minSdk stays `33`. JDK stays 17.

**Files:**
- Modify: `gradle/wrapper/gradle-wrapper.properties:3`
- Modify: `build.gradle.kts` (root)
- Modify: `app/build.gradle.kts`
- Modify: `gradle.properties`

- [ ] **Step 1: Bump the Gradle wrapper**

In `gradle/wrapper/gradle-wrapper.properties` set:
```
distributionUrl=https\://services.gradle.org/distributions/gradle-9.5.1-bin.zip
```

- [ ] **Step 2: Update the root build script**

AGP 9 has a runtime dependency on the Kotlin Gradle Plugin and supplies built-in Kotlin for Android modules, so the app no longer applies `org.jetbrains.kotlin.android`. The JVM modules (`:core`, `:protocol`) still apply `kotlin("jvm")` normally. Pin the app's built-in Kotlin to match the Compose plugin via a `buildscript` classpath override. Replace `build.gradle.kts` with:

```kotlin
// Root build script: declares plugin versions once so the modules apply them without versions.
buildscript {
    dependencies {
        // AGP 9 ships built-in Kotlin (KGP 2.2.10 by default). Pin it up to the version
        // the Compose compiler plugin below uses, so the app's Kotlin compiler and the
        // Compose plugin agree. Without this the app fails with a compiler-version mismatch.
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.3.21")
    }
}

plugins {
    id("com.android.application") version "9.2.0" apply false
    id("org.jetbrains.kotlin.jvm") version "2.3.21" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.3.21" apply false
    id("org.jetbrains.kotlin.plugin.serialization") version "2.3.21" apply false
}
```

Note: `org.jetbrains.kotlin.android` is intentionally gone (app uses AGP built-in Kotlin).

- [ ] **Step 3: Update the app build script**

In `app/build.gradle.kts`: drop the `org.jetbrains.kotlin.android` plugin, replace the removed `kotlinOptions` block with a top-level `kotlin { jvmToolchain(17) }`, and bump `compileSdk`/`targetSdk` to 36. Keep the `packaging` exclude and `buildFeatures { compose = true }`. Result (dependencies block unchanged from current, Car App Library is added in Task 5):

```kotlin
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "dev.wattson.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "dev.wattson"
        minSdk = 33 // Android 13: clean value-param BLE GATT APIs (no pre-33 deprecated variants); target hardware is new
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0-phase1"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    packaging {
        resources {
            // BouncyCastle and jspecify both ship this OSGi manifest; it has no
            // meaning in an APK, so drop it instead of failing the merge.
            excludes += "META-INF/versions/9/OSGI-INF/MANIFEST.MF"
        }
    }
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    implementation(project(":protocol"))
    implementation(project(":core"))

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-service:2.8.7")

    val composeBom = platform("androidx.compose:compose-bom:2026.05.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material3:material3-window-size-class")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
```

- [ ] **Step 4: Confirm gradle.properties has the AGP 9 defaults**

Read `gradle.properties`. AGP 9 flips several defaults; ensure these are present (add any that are missing, do not remove existing entries):
```
android.useAndroidX=true
org.gradle.jvmargs=-Xmx2048m -Dfile.encoding=UTF-8
```
If `android.enableJetifier=true` is present, it can be removed (no support libraries here). Leave everything else untouched.

- [ ] **Step 5: Build all three modules**

Run: `./gradlew clean :protocol:assemble :core:assemble :app:assembleDebug`
Expected: BUILD SUCCESSFUL. If it fails on a Kotlin/Compose compiler-version mismatch, re-confirm the three Kotlin versions and the `buildscript` classpath pin are identical, then re-run. If AGP rejects `compileSdk = 36`, install the SDK 36 platform / Build Tools 36 and retry.

- [ ] **Step 6: Run both JVM suites**

Run: `./gradlew :protocol:test :core:test`
Expected: all green (baseline is 46 `:protocol` + 28 `:core`). The toolchain bump must not change test counts or results.

- [ ] **Step 7: Sideload once and smoke-test**

Build and install the debug APK on a real device (`./gradlew :app:installDebug` or sideload `app/build/outputs/apk/debug/app-debug.apk`). Confirm onboarding, scan, and the live dashboard still work exactly as before. This is the regression gate the handoff requires before any Android Auto work.

- [ ] **Step 8: Commit**

```bash
git add gradle/wrapper/gradle-wrapper.properties build.gradle.kts app/build.gradle.kts gradle.properties
git commit -m "Refresh build toolchain to AGP 9.2 / Gradle 9.5.1 / Kotlin 2.3.21"
```

---

## Task 2: Single source for charger-mode labels (`:core`)

Lift the `valueLabel.<n>` charger-mode map out of `DefaultDashboardGenerator` and `DashboardScreen` into one `ChargerMode` enum carrying both the phone's long labels and the car's short labels. Kills the duplicated 0-3 mapping (handoff: "lift that mapping into `:core` rather than duplicating it").

**Files:**
- Create: `core/src/main/kotlin/dev/wattson/dashboard/ChargerMode.kt`
- Create: `core/src/test/kotlin/dev/wattson/dashboard/ChargerModeTest.kt`
- Modify: `core/src/main/kotlin/dev/wattson/dashboard/DefaultDashboardGenerator.kt:12-23`
- Modify: `app/src/main/kotlin/dev/wattson/app/DashboardScreen.kt:543-546`

- [ ] **Step 1: Write the failing test**

`core/src/test/kotlin/dev/wattson/dashboard/ChargerModeTest.kt`:
```kotlin
package dev.wattson.dashboard

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ChargerModeTest {
    @Test
    fun `maps device codes to long and short labels`() {
        assertEquals("Idle", ChargerMode.fromCode(0)?.longLabel)
        assertEquals("Charging", ChargerMode.fromCode(1)?.shortLabel)
        assertEquals("Battery maintenance", ChargerMode.fromCode(2)?.longLabel)
        assertEquals("Maintenance", ChargerMode.fromCode(2)?.shortLabel)
        assertEquals("Reverse charging", ChargerMode.fromCode(3)?.longLabel)
        assertEquals("Reverse", ChargerMode.fromCode(3)?.shortLabel)
    }

    @Test
    fun `unknown code is null`() {
        assertNull(ChargerMode.fromCode(7))
    }

    @Test
    fun `only idle is inactive`() {
        assertEquals(false, ChargerMode.IDLE.isActive)
        assertEquals(true, ChargerMode.CHARGING.isActive)
        assertEquals(true, ChargerMode.BATTERY_MAINTENANCE.isActive)
        assertEquals(true, ChargerMode.REVERSE_CHARGING.isActive)
    }
}
```

- [ ] **Step 2: Run it to verify it fails**

Run: `./gradlew :core:test --tests "dev.wattson.dashboard.ChargerModeTest"`
Expected: FAIL (unresolved reference `ChargerMode`).

- [ ] **Step 3: Write the enum**

`core/src/main/kotlin/dev/wattson/dashboard/ChargerMode.kt`:
```kotlin
package dev.wattson.dashboard

/**
 * The alternator charger's mode, as reported by `alternator-charger:charger_mode`.
 * Single source of the labels for every surface: the phone/tablet dashboard uses
 * [longLabel] (the design titles the status tile with the full words), the Android
 * Auto cell uses [shortLabel] (a one-second glance wants the shortest honest word).
 */
enum class ChargerMode(val code: Int, val longLabel: String, val shortLabel: String) {
    IDLE(0, "Idle", "Idle"),
    CHARGING(1, "Charging", "Charging"),
    BATTERY_MAINTENANCE(2, "Battery maintenance", "Maintenance"),
    REVERSE_CHARGING(3, "Reverse charging", "Reverse");

    /** Idle means the charger is off; every other mode is actively moving power. */
    val isActive: Boolean get() = this != IDLE

    companion object {
        fun fromCode(code: Int): ChargerMode? = entries.find { it.code == code }
    }
}
```

- [ ] **Step 4: Run it to verify it passes**

Run: `./gradlew :core:test --tests "dev.wattson.dashboard.ChargerModeTest"`
Expected: PASS.

- [ ] **Step 5: Route `DefaultDashboardGenerator` through the enum**

In `core/src/main/kotlin/dev/wattson/dashboard/DefaultDashboardGenerator.kt`, replace the hardcoded `valueLabel.*` options (lines 12-23) so the labels come from `ChargerMode`:
```kotlin
        Tile(
            type = "status",
            boundReadingKeys = listOf("alternator-charger:charger_mode"),
            options = buildMap {
                // The design titles this tile by the device, not by the reading.
                put("label", "Alternator charger")
                // valueLabel.<code> options come from the one ChargerMode source so the
                // phone and the car can never drift on what mode 2 or 3 means.
                ChargerMode.entries.forEach { mode -> put("valueLabel.${mode.code}", mode.longLabel) }
            },
        ),
```

- [ ] **Step 6: Route `DashboardScreen.chargerModeValue` through the enum**

In `app/src/main/kotlin/dev/wattson/app/DashboardScreen.kt`, change `chargerModeValue` (lines 543-546) to resolve the label from `ChargerMode` first, keeping the tile-option lookup and numeric fallback as the existing behaviour:
```kotlin
private fun chargerModeValue(tile: Tile?, flatReadings: Map<String, Reading>): String? {
    val reading = flatReadings[KEY_ALTERNATOR_MODE] ?: return null
    val code = reading.value.toInt()
    return ChargerMode.fromCode(code)?.longLabel
        ?: tile?.options?.get("valueLabel.$code")
        ?: ReadingFormat.value(reading.value)
}
```
Add the import `import dev.wattson.dashboard.ChargerMode` if not already present.

- [ ] **Step 7: Run the full core suite**

Run: `./gradlew :core:test`
Expected: all green (28 existing + 3 new `ChargerModeTest`). Any `DefaultDashboardGenerator` test asserting the four `valueLabel.*` strings still passes because the long labels are unchanged.

- [ ] **Step 8: Commit**

```bash
git add core/src/main/kotlin/dev/wattson/dashboard/ChargerMode.kt core/src/test/kotlin/dev/wattson/dashboard/ChargerModeTest.kt core/src/main/kotlin/dev/wattson/dashboard/DefaultDashboardGenerator.kt app/src/main/kotlin/dev/wattson/app/DashboardScreen.kt
git commit -m "Lift charger-mode labels into a shared ChargerMode enum"
```

---

## Task 3: Per-device reading timestamps + staleness helper (`:core`)

Add a `lastReadingAt` epoch-millis stamp to `DeviceState`, set it in `onReadings` via an injectable clock (so tests are deterministic), and add a `Staleness` helper. The app constructs the store with no args, so the clock must default to the real one.

**Files:**
- Create: `core/src/main/kotlin/dev/wattson/dashboard/Staleness.kt`
- Modify: `core/src/main/kotlin/dev/wattson/state/DeviceFleetStateStore.kt`
- Create: `core/src/test/kotlin/dev/wattson/state/DeviceFleetStateStoreTimestampTest.kt`

- [ ] **Step 1: Write the failing test**

`core/src/test/kotlin/dev/wattson/state/DeviceFleetStateStoreTimestampTest.kt`:
```kotlin
package dev.wattson.state

import dev.wattson.dashboard.Staleness
import dev.wattson.handler.Reading
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DeviceFleetStateStoreTimestampTest {
    private fun reading(value: Double) = Reading("battery_soc", "Battery", "%", value)

    @Test
    fun `lastReadingAt is null before any reading and stamped on readings`() {
        var clock = 1_000L
        val store = DeviceFleetStateStore（now = { clock }）
        store.onDiscovered("AA:BB:CC:00:00:01", "delta-3-plus", "Delta 3 Plus")
        assertNull(store.devices.value.getValue("AA:BB:CC:00:00:01").lastReadingAt)

        clock = 5_000L
        store.onReadings("AA:BB:CC:00:00:01", listOf(reading(80.0)))
        assertEquals(5_000L, store.devices.value.getValue("AA:BB:CC:00:00:01").lastReadingAt)
    }

    @Test
    fun `staleness compares reading age against the threshold`() {
        val fresh = 10_000L
        assertFalse(Staleness.isStale(lastReadingAt = fresh, nowMillis = fresh + Staleness.STALE_THRESHOLD_MILLIS - 1))
        assertTrue(Staleness.isStale(lastReadingAt = fresh, nowMillis = fresh + Staleness.STALE_THRESHOLD_MILLIS + 1))
        assertFalse(Staleness.isStale(lastReadingAt = null, nowMillis = 99_999L))
    }
}
```
Note: replace the full-width parentheses `（ ）` above with ASCII `( )` when typing the file (they are shown wide only so this code block stays unambiguous).

- [ ] **Step 2: Run it to verify it fails**

Run: `./gradlew :core:test --tests "dev.wattson.state.DeviceFleetStateStoreTimestampTest"`
Expected: FAIL (no `now` constructor param; no `lastReadingAt`; no `Staleness`).

- [ ] **Step 3: Add the `Staleness` helper**

`core/src/main/kotlin/dev/wattson/dashboard/Staleness.kt`:
```kotlin
package dev.wattson.dashboard

/**
 * Reading freshness. A device that holds an open link but stops emitting (a frozen
 * reading) is dangerous in the car, where the driver trusts a number that may be
 * minutes old. Both the car cells and the phone hero mark a reading stale once it
 * passes [STALE_THRESHOLD_MILLIS].
 */
object Staleness {
    const val STALE_THRESHOLD_MILLIS = 15_000L

    fun isStale(lastReadingAt: Long?, nowMillis: Long): Boolean {
        if (lastReadingAt == null) return false
        return nowMillis - lastReadingAt > STALE_THRESHOLD_MILLIS
    }

    /** Whole-second age for the "Ns STALE" counter; null when no reading has arrived. */
    fun ageSeconds(lastReadingAt: Long?, nowMillis: Long): Long? {
        if (lastReadingAt == null) return null
        return ((nowMillis - lastReadingAt).coerceAtLeast(0L)) / 1000L
    }
}
```

- [ ] **Step 4: Add the clock and `lastReadingAt`**

In `core/src/main/kotlin/dev/wattson/state/DeviceFleetStateStore.kt`:

Add `lastReadingAt` to `DeviceState` (after `readings`):
```kotlin
data class DeviceState(
    val serial: String,
    val deviceId: String,
    val displayName: String,
    val phase: ConnectionPhase,
    val statusMessage: String? = null,
    /** Latest value per reading key; heartbeats carry different subsets, so merge. */
    val readings: Map<String, Reading> = emptyMap(),
    /** Epoch millis of the most recent [onReadings]; null until the first reading. */
    val lastReadingAt: Long? = null,
)
```

Add the injectable clock to the class and stamp it in `onReadings`:
```kotlin
class DeviceFleetStateStore(private val now: () -> Long = System::currentTimeMillis) {
```
```kotlin
    fun onReadings(serial: String, incoming: List<Reading>) {
        if (incoming.isEmpty()) return
        val stampedAt = now()
        devicesFlow.update { current ->
            val device = current[serial] ?: return@update current
            current + (serial to device.copy(
                readings = device.readings + incoming.associateBy { it.key },
                lastReadingAt = stampedAt,
            ))
        }
    }
```

- [ ] **Step 5: Run it to verify it passes**

Run: `./gradlew :core:test --tests "dev.wattson.state.DeviceFleetStateStoreTimestampTest"`
Expected: PASS.

- [ ] **Step 6: Run the full core suite and fix any equality assertions**

Run: `./gradlew :core:test`
Expected: all green. If an existing `onReadings` test builds an expected `DeviceState` and compares the whole object, it now differs by `lastReadingAt`. Fix those tests by constructing the store with a fixed clock (`DeviceFleetStateStore(now = { 0L })`) and including `lastReadingAt = 0L` in the expected state, or by asserting on `.readings` rather than the whole `DeviceState`. Do not weaken the assertion beyond what the timestamp forced.

- [ ] **Step 7: Commit**

```bash
git add core/src/main/kotlin/dev/wattson/state/DeviceFleetStateStore.kt core/src/main/kotlin/dev/wattson/dashboard/Staleness.kt core/src/test/kotlin/dev/wattson/state/DeviceFleetStateStoreTimestampTest.kt
git commit -m "Add per-device reading timestamps and a staleness helper"
```

---

## Task 4: The car-cell builder `CarDashboard` (`:core`)

A pure function that turns the `devices` map (carrying phases and `lastReadingAt`) plus a clock into the five ordered `CarCell` descriptors, including placeholder selection, contextual time-to-full/empty, signed net watts, charger-mode short labels, tint hints, and per-cell staleness. This is where all car content logic lives and is unit-tested; the Android `Screen` (Task 7) only renders these.

**Files:**
- Modify: `core/src/main/kotlin/dev/wattson/dashboard/ReadingFormat.kt` (add `signedWatts`)
- Create: `core/src/main/kotlin/dev/wattson/dashboard/CarDashboard.kt`
- Create: `core/src/test/kotlin/dev/wattson/dashboard/CarDashboardTest.kt`

- [ ] **Step 1: Write the failing test for `signedWatts`**

Add to a new `core/src/test/kotlin/dev/wattson/dashboard/ReadingFormatSignedTest.kt`:
```kotlin
package dev.wattson.dashboard

import kotlin.test.Test
import kotlin.test.assertEquals

class ReadingFormatSignedTest {
    @Test
    fun `signed watts carry an explicit plus, a minus, or neither at zero`() {
        assertEquals("+245 W", ReadingFormat.signedWatts(245.0))
        assertEquals("-180 W", ReadingFormat.signedWatts(-180.0))
        assertEquals("0 W", ReadingFormat.signedWatts(0.0))
        assertEquals("+3 W", ReadingFormat.signedWatts(2.6))
    }
}
```

- [ ] **Step 2: Run it to verify it fails**

Run: `./gradlew :core:test --tests "dev.wattson.dashboard.ReadingFormatSignedTest"`
Expected: FAIL (unresolved `signedWatts`).

- [ ] **Step 3: Add `signedWatts`**

In `core/src/main/kotlin/dev/wattson/dashboard/ReadingFormat.kt`, add inside the object (and `import kotlin.math.abs`, `import kotlin.math.roundToLong` at the top):
```kotlin
    /** Net flow on the car: whole watts with an explicit sign, neither sign at zero. */
    fun signedWatts(rawValue: Double): String {
        val whole = rawValue.roundToLong()
        val sign = when {
            whole > 0 -> "+"
            whole < 0 -> "-"
            else -> ""
        }
        return "$sign${abs(whole)} W"
    }
```

- [ ] **Step 4: Run it to verify it passes**

Run: `./gradlew :core:test --tests "dev.wattson.dashboard.ReadingFormatSignedTest"`
Expected: PASS.

- [ ] **Step 5: Write the failing `CarDashboard` test**

`core/src/test/kotlin/dev/wattson/dashboard/CarDashboardTest.kt`:
```kotlin
package dev.wattson.dashboard

import dev.wattson.handler.Reading
import dev.wattson.state.ConnectionPhase
import dev.wattson.state.DeviceState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CarDashboardTest {
    private fun reading(key: String, value: Double) = Reading(key, key, "", value)

    private fun delta(
        phase: ConnectionPhase = ConnectionPhase.AUTHENTICATED,
        lastReadingAt: Long? = 1_000L,
        readings: List<Reading> = listOf(
            reading("battery_soc", 98.0),
            reading("input_power", 300.0),
            reading("output_power", 55.0),
            reading("charge_remaining_minutes", 200.0),
            reading("discharge_remaining_minutes", 760.0),
        ),
    ) = DeviceState("AA:BB:CC:00:00:01", "delta-3-plus", "Delta 3 Plus", phase, null, readings.associateBy { it.key }, lastReadingAt)

    private fun alternator(
        phase: ConnectionPhase = ConnectionPhase.AUTHENTICATED,
        lastReadingAt: Long? = 1_000L,
        mode: Double = 1.0,
    ) = DeviceState(
        "AA:BB:CC:00:00:02", "alternator-charger", "Alternator Charger", phase, null,
        listOf(reading("charger_mode", mode), reading("car_battery_voltage", 12.57)).associateBy { it.key },
        lastReadingAt,
    )

    private fun cell(cells: List<CarCell>, slot: CarCellSlot) = cells.first { it.slot == slot }

    @Test
    fun `connected charging fleet renders all five cells`() {
        val devices = mapOf("AA:BB:CC:00:00:01" to delta(), "AA:BB:CC:00:00:02" to alternator(mode = 1.0))
        val cells = CarDashboard.build(devices, nowMillis = 1_500L)

        assertEquals(5, cells.size)
        with(cell(cells, CarCellSlot.BATTERY)) { assertEquals("98 %", primary); assertEquals("Delta 3 Plus", secondary); assertFalse(isStale) }
        with(cell(cells, CarCellSlot.ALTERNATOR_STATE)) { assertEquals("Charging", primary); assertEquals("Alternator", secondary); assertEquals(CarCellTint.CHARGING, tint) }
        with(cell(cells, CarCellSlot.NET_FLOW)) { assertEquals("+245 W", primary); assertEquals(CarCellTint.POSITIVE, tint) }
        with(cell(cells, CarCellSlot.TIME_REMAINING)) { assertEquals("3 h 20 min", primary); assertEquals("To full", secondary) }
        with(cell(cells, CarCellSlot.CAR_BATTERY)) { assertEquals("12.6 V", primary); assertEquals("Car battery", secondary) }
    }

    @Test
    fun `draining flips the time cell to time-to-empty and tints net flow negative`() {
        val drainingDelta = delta(readings = listOf(
            reading("battery_soc", 87.0),
            reading("input_power", 0.0),
            reading("output_power", 65.0),
            reading("charge_remaining_minutes", 200.0),
            reading("discharge_remaining_minutes", 760.0),
        ))
        val cells = CarDashboard.build(mapOf("AA:BB:CC:00:00:01" to drainingDelta), nowMillis = 1_500L)
        with(cell(cells, CarCellSlot.NET_FLOW)) { assertEquals("-65 W", primary); assertEquals(CarCellTint.NEGATIVE, tint) }
        with(cell(cells, CarCellSlot.TIME_REMAINING)) { assertEquals("12 h 40 min", primary); assertEquals("To empty", secondary) }
    }

    @Test
    fun `missing alternator shows placeholders for its two cells only`() {
        val cells = CarDashboard.build(mapOf("AA:BB:CC:00:00:01" to delta()), nowMillis = 1_500L)
        with(cell(cells, CarCellSlot.ALTERNATOR_STATE)) { assertTrue(isPlaceholder); assertEquals("—", primary); assertEquals("Finding alternator", secondary) }
        with(cell(cells, CarCellSlot.CAR_BATTERY)) { assertTrue(isPlaceholder); assertEquals("— V", primary); assertEquals("Finding alternator", secondary) }
        assertFalse(cell(cells, CarCellSlot.BATTERY).isPlaceholder)
    }

    @Test
    fun `a reading older than the threshold marks its cells stale but keeps the last value`() {
        val devices = mapOf("AA:BB:CC:00:00:01" to delta(lastReadingAt = 1_000L), "AA:BB:CC:00:00:02" to alternator(lastReadingAt = 1_000L))
        val cells = CarDashboard.build(devices, nowMillis = 1_000L + Staleness.STALE_THRESHOLD_MILLIS + 1)
        assertTrue(cell(cells, CarCellSlot.BATTERY).isStale)
        assertEquals("98 %", cell(cells, CarCellSlot.BATTERY).primary)
        assertTrue(cell(cells, CarCellSlot.ALTERNATOR_STATE).isStale)
    }

    @Test
    fun `reconnecting device with prior data shows its last value as stale, not a placeholder`() {
        val devices = mapOf("AA:BB:CC:00:00:01" to delta(phase = ConnectionPhase.RECONNECTING, lastReadingAt = 1_000L))
        val cells = CarDashboard.build(devices, nowMillis = 1_200L)
        with(cell(cells, CarCellSlot.BATTERY)) { assertFalse(isPlaceholder); assertTrue(isStale); assertEquals("98 %", primary) }
    }

    @Test
    fun `idle alternator is not tinted as active`() {
        val devices = mapOf("AA:BB:CC:00:00:01" to delta(), "AA:BB:CC:00:00:02" to alternator(mode = 0.0))
        with(cell(CarDashboard.build(devices, 1_500L), CarCellSlot.ALTERNATOR_STATE)) {
            assertEquals("Idle", primary); assertEquals(CarCellTint.NEUTRAL, tint)
        }
    }
}
```

- [ ] **Step 6: Run it to verify it fails**

Run: `./gradlew :core:test --tests "dev.wattson.dashboard.CarDashboardTest"`
Expected: FAIL (unresolved `CarDashboard`, `CarCell`, `CarCellSlot`, `CarCellTint`).

- [ ] **Step 7: Implement `CarDashboard`**

`core/src/main/kotlin/dev/wattson/dashboard/CarDashboard.kt`:
```kotlin
package dev.wattson.dashboard

import dev.wattson.handler.Reading
import dev.wattson.state.ConnectionPhase
import dev.wattson.state.DeviceFleetStateStore
import dev.wattson.state.DeviceState

/** The five fixed car cells, in grid order. AC ports (design cell 03) is Phase 4. */
enum class CarCellSlot { BATTERY, ALTERNATOR_STATE, NET_FLOW, TIME_REMAINING, CAR_BATTERY }

/**
 * A tint hint for a cell. The Android Auto host owns the final color, so this is
 * best-effort: the renderer maps it onto a CarColor where the template allows.
 */
enum class CarCellTint { NEUTRAL, POSITIVE, NEGATIVE, CHARGING, MUTED }

/** A rendered car cell: plain data the Android Screen turns into a GridItem. */
data class CarCell(
    val slot: CarCellSlot,
    val primary: String,
    val secondary: String,
    val tint: CarCellTint,
    val isStale: Boolean,
    val isPlaceholder: Boolean,
)

/**
 * Builds the Android Auto grid from the same fleet state the phone renders. Pure
 * and JVM-tested: the car Screen calls this on every state emission (and on a 1 s
 * tick, so a frozen device crosses the staleness threshold without a new reading).
 */
object CarDashboard {
    private const val DELTA_ID = "delta-3-plus"
    private const val ALTERNATOR_ID = "alternator-charger"

    private const val KEY_BATTERY_SOC = "delta-3-plus:battery_soc"
    private const val KEY_NET_POWER = "derived:net_power"
    private const val KEY_CHARGE_REMAINING = "delta-3-plus:charge_remaining_minutes"
    private const val KEY_DISCHARGE_REMAINING = "delta-3-plus:discharge_remaining_minutes"
    private const val KEY_CHARGER_MODE = "alternator-charger:charger_mode"
    private const val KEY_CAR_BATTERY_VOLTAGE = "alternator-charger:car_battery_voltage"

    private enum class SourceState { PLACEHOLDER, FRESH, STALE }

    fun build(devices: Map<String, DeviceState>, nowMillis: Long): List<CarCell> {
        val flat = DeviceFleetStateStore.flattenReadings(devices)
        val delta = devices.values.find { it.deviceId == DELTA_ID }
        val alternator = devices.values.find { it.deviceId == ALTERNATOR_ID }
        return listOf(
            batteryCell(delta, flat, nowMillis),
            alternatorStateCell(alternator, flat, nowMillis),
            netFlowCell(delta, flat, nowMillis),
            timeRemainingCell(delta, flat, nowMillis),
            carBatteryCell(alternator, flat, nowMillis),
        )
    }

    private fun sourceState(device: DeviceState?, nowMillis: Long): SourceState {
        val lastReadingAt = device?.lastReadingAt ?: return SourceState.PLACEHOLDER
        val stale = device.phase != ConnectionPhase.AUTHENTICATED ||
            Staleness.isStale(lastReadingAt, nowMillis)
        return if (stale) SourceState.STALE else SourceState.FRESH
    }

    private fun batteryCell(delta: DeviceState?, flat: Map<String, Reading>, nowMillis: Long): CarCell {
        val state = sourceState(delta, nowMillis)
        val reading = flat[KEY_BATTERY_SOC]
        if (state == SourceState.PLACEHOLDER || reading == null) {
            return placeholder(CarCellSlot.BATTERY, "—", "Finding Delta 3 Plus")
        }
        return CarCell(
            CarCellSlot.BATTERY,
            primary = "${ReadingFormat.value(reading.value)} %",
            secondary = "Delta 3 Plus",
            tint = CarCellTint.NEUTRAL,
            isStale = state == SourceState.STALE,
            isPlaceholder = false,
        )
    }

    private fun alternatorStateCell(alternator: DeviceState?, flat: Map<String, Reading>, nowMillis: Long): CarCell {
        val state = sourceState(alternator, nowMillis)
        val reading = flat[KEY_CHARGER_MODE]
        if (state == SourceState.PLACEHOLDER || reading == null) {
            return placeholder(CarCellSlot.ALTERNATOR_STATE, "—", "Finding alternator")
        }
        val mode = ChargerMode.fromCode(reading.value.toInt())
        return CarCell(
            CarCellSlot.ALTERNATOR_STATE,
            primary = mode?.shortLabel ?: ReadingFormat.value(reading.value),
            secondary = "Alternator",
            tint = if (mode?.isActive == true) CarCellTint.CHARGING else CarCellTint.NEUTRAL,
            isStale = state == SourceState.STALE,
            isPlaceholder = false,
        )
    }

    private fun netFlowCell(delta: DeviceState?, flat: Map<String, Reading>, nowMillis: Long): CarCell {
        val state = sourceState(delta, nowMillis)
        val reading = flat[KEY_NET_POWER]
        if (state == SourceState.PLACEHOLDER || reading == null) {
            return placeholder(CarCellSlot.NET_FLOW, "—", "Net flow")
        }
        val tint = when (PowerFlowClassifier.classify(reading.value)) {
            PowerFlow.CHARGING -> CarCellTint.POSITIVE
            PowerFlow.DRAINING -> CarCellTint.NEGATIVE
            PowerFlow.STEADY -> CarCellTint.NEUTRAL
        }
        return CarCell(
            CarCellSlot.NET_FLOW,
            primary = ReadingFormat.signedWatts(reading.value),
            secondary = "Net flow",
            tint = tint,
            isStale = state == SourceState.STALE,
            isPlaceholder = false,
        )
    }

    private fun timeRemainingCell(delta: DeviceState?, flat: Map<String, Reading>, nowMillis: Long): CarCell {
        val state = sourceState(delta, nowMillis)
        if (state == SourceState.PLACEHOLDER) {
            return placeholder(CarCellSlot.TIME_REMAINING, "—", "Battery time")
        }
        // Charging shows time-to-full; steady and draining show time-to-empty (the
        // camper's "how long will it last"). Mirrors the phone's contextual time tile.
        val charging = flat[KEY_NET_POWER]?.let { PowerFlowClassifier.classify(it.value) } == PowerFlow.CHARGING
        val minutesKey = if (charging) KEY_CHARGE_REMAINING else KEY_DISCHARGE_REMAINING
        val reading = flat[minutesKey]
            ?: return placeholder(CarCellSlot.TIME_REMAINING, "—", "Battery time")
        return CarCell(
            CarCellSlot.TIME_REMAINING,
            primary = ReadingFormat.minutes(reading.value),
            secondary = if (charging) "To full" else "To empty",
            tint = CarCellTint.NEUTRAL,
            isStale = state == SourceState.STALE,
            isPlaceholder = false,
        )
    }

    private fun carBatteryCell(alternator: DeviceState?, flat: Map<String, Reading>, nowMillis: Long): CarCell {
        val state = sourceState(alternator, nowMillis)
        val reading = flat[KEY_CAR_BATTERY_VOLTAGE]
        if (state == SourceState.PLACEHOLDER || reading == null) {
            return placeholder(CarCellSlot.CAR_BATTERY, "— V", "Finding alternator")
        }
        return CarCell(
            CarCellSlot.CAR_BATTERY,
            primary = "${ReadingFormat.value(reading.value)} V",
            secondary = "Car battery",
            tint = CarCellTint.NEUTRAL,
            isStale = state == SourceState.STALE,
            isPlaceholder = false,
        )
    }

    private fun placeholder(slot: CarCellSlot, primary: String, secondary: String) =
        CarCell(slot, primary, secondary, CarCellTint.MUTED, isStale = false, isPlaceholder = true)
}
```

- [ ] **Step 8: Run it to verify it passes**

Run: `./gradlew :core:test --tests "dev.wattson.dashboard.CarDashboardTest"`
Expected: PASS (6 tests). If `+245 W` fails, confirm `net_power` = input(300) - output(55) = 245 and `signedWatts` rounds correctly.

- [ ] **Step 9: Run the full core suite**

Run: `./gradlew :core:test`
Expected: all green.

- [ ] **Step 10: Commit**

```bash
git add core/src/main/kotlin/dev/wattson/dashboard/ReadingFormat.kt core/src/main/kotlin/dev/wattson/dashboard/CarDashboard.kt core/src/test/kotlin/dev/wattson/dashboard/ReadingFormatSignedTest.kt core/src/test/kotlin/dev/wattson/dashboard/CarDashboardTest.kt
git commit -m "Add the pure CarDashboard cell builder for Android Auto"
```

---

## Task 5: Car App Library dependency + manifest plumbing (`:app`)

Add the Car App Library and declare the `CarAppService` so Android Auto can discover and bind Wattson. No Kotlin logic here; verification is "the app still builds and installs, and Wattson appears in the Android Auto app list (developer mode)."

**Files:**
- Modify: `app/build.gradle.kts` (dependencies)
- Modify: `app/src/main/AndroidManifest.xml`
- Create: `app/src/main/res/xml/automotive_app_desc.xml`

- [ ] **Step 1: Add the dependencies**

In `app/build.gradle.kts`, add to the `dependencies` block:
```kotlin
    implementation("androidx.car.app:app:1.7.0")
    implementation("androidx.car.app:app-projected:1.7.0")
```

- [ ] **Step 2: Add the car descriptor resource**

`app/src/main/res/xml/automotive_app_desc.xml`:
```xml
<?xml version="1.0" encoding="utf-8"?>
<automotiveApp>
    <uses name="template" />
</automotiveApp>
```

- [ ] **Step 3: Declare the CarAppService and car metadata**

In `app/src/main/AndroidManifest.xml`, inside `<application>` (alongside the existing `MainActivity` and `WattsonService`), add:
```xml
        <meta-data
            android:name="androidx.car.app.minCarApiLevel"
            android:value="1" />

        <meta-data
            android:name="com.google.android.gms.car.application"
            android:resource="@xml/automotive_app_desc" />

        <service
            android:name=".car.WattsonCarAppService"
            android:exported="true">
            <intent-filter>
                <action android:name="androidx.car.app.CarAppService" />
                <category android:name="androidx.car.app.category.IOT" />
            </intent-filter>
        </service>
```
And above `<application>`, add the host feature declaration:
```xml
    <uses-feature
        android:name="android.software.car.templates_host"
        android:required="false" />
```

- [ ] **Step 4: Build (the service class lands in Task 6, so build only after Task 6)**

This task's manifest references `.car.WattsonCarAppService`, which does not exist yet. Do not run `assembleDebug` until Task 6 adds the class. Lint may warn about the missing class; that is expected and resolved by Task 6.

- [ ] **Step 5: Commit (with Task 6, or after Task 6 builds)**

Defer the commit until Task 6 so the tree never has a manifest pointing at a missing class in a committed state. If committing separately for review, note the dependency in the message.

---

## Task 6: CarAppService + Session (`:app`)

The entry points the host binds. The service validates the host (allow all in debug, since v1 is sideloaded in developer mode) and creates a `Session`; the session hands back the grid screen wired to the app-scoped store, and starts `WattsonService` if BLE permissions are already granted so the car can populate even when launched first. No unit tests (Android framework types); verified on-device.

**Files:**
- Create: `app/src/main/kotlin/dev/wattson/app/car/WattsonCarAppService.kt`
- Create: `app/src/main/kotlin/dev/wattson/app/car/WattsonSession.kt`

- [ ] **Step 1: Write `WattsonCarAppService`**

`app/src/main/kotlin/dev/wattson/app/car/WattsonCarAppService.kt`:
```kotlin
package dev.wattson.app.car

import android.content.pm.ApplicationInfo
import androidx.car.app.CarAppService
import androidx.car.app.Session
import androidx.car.app.validation.HostValidator

/**
 * The Android Auto entry point. v1 is sideloaded in developer mode, so debug
 * builds allow any host; a release build would pin the known Android Auto hosts.
 */
class WattsonCarAppService : CarAppService() {
    override fun createHostValidator(): HostValidator {
        val debuggable = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        return if (debuggable) {
            HostValidator.ALLOW_ALL_HOSTS_VALIDATOR
        } else {
            HostValidator.Builder(applicationContext)
                .addAllowedHosts(androidx.car.app.R.array.hosts_allowlist_sample)
                .build()
        }
    }

    override fun onCreateSession(): Session = WattsonSession()
}
```

- [ ] **Step 2: Write `WattsonSession`**

`app/src/main/kotlin/dev/wattson/app/car/WattsonSession.kt`:
```kotlin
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
        // launched first), start it so the store fills; otherwise the screen shows
        // placeholders until the phone app is opened and permissions are granted.
        if (hasBluetoothConnect()) {
            WattsonService.start(carContext)
        }
        return WattsonCarScreen(carContext, application.stateStore)
    }

    private fun hasBluetoothConnect(): Boolean =
        ContextCompat.checkSelfPermission(carContext, Manifest.permission.BLUETOOTH_CONNECT) ==
            PackageManager.PERMISSION_GRANTED
}
```

- [ ] **Step 3: Build**

Run: `./gradlew :app:assembleDebug`
Expected: BUILD SUCCESSFUL (now that the service class referenced by the manifest exists). `WattsonCarScreen` is added in Task 7; if building before Task 7, temporarily return a `PaneTemplate`/throw is NOT acceptable. Build this task and Task 7 together, or stub `WattsonCarScreen` only if you implement Task 7 in the same sitting. Prefer doing Tasks 5-7 as one reviewed unit.

- [ ] **Step 4: Commit (folded with Tasks 5 and 7)**

```bash
git add app/src/main/AndroidManifest.xml app/build.gradle.kts app/src/main/res/xml/automotive_app_desc.xml app/src/main/kotlin/dev/wattson/app/car/WattsonCarAppService.kt app/src/main/kotlin/dev/wattson/app/car/WattsonSession.kt
git commit -m "Add the Wattson CarAppService and Session for Android Auto"
```

---

## Task 7: The grid screen (`:app`)

Render `CarDashboard.build(...)` into a `GridTemplate`. Collect the store's `devices` flow and re-template on every emission, and tick once a second so a frozen device crosses the staleness threshold without a new reading. Map `CarCellTint` onto a `CarColor` where the template allows. Verified on-device against `docs/design/UI/android-auto.html`.

**Files:**
- Create: `app/src/main/kotlin/dev/wattson/app/car/WattsonCarScreen.kt`
- Create: `app/src/main/res/drawable/ic_car_battery.xml`, `ic_car_alternator.xml`, `ic_car_netflow.xml`, `ic_car_time.xml`, `ic_car_voltage.xml`

- [ ] **Step 1: Add the five vector drawables**

Create one vector drawable per slot in `app/src/main/res/drawable/`, adapting the SVG path data from the matching cell in `docs/design/UI/android-auto.html` (cell 01 battery, 02 alternator bolt, 04 net-flow arrows, 05 clock, 06 car battery). Each is a `24x24` white vector. Example, `ic_car_time.xml` (clock, from cell 05):
```xml
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="24dp" android:height="24dp"
    android:viewportWidth="24" android:viewportHeight="24"
    android:tint="#FFFFFF">
    <path android:fillColor="#FFFFFF"
        android:pathData="M12,2A10,10 0,1 0,22 12,10 10,0 0,0 12,2Zm0,18a8,8 0,1 1,8 -8,8 8,0 0,1 -8,8Zm0.5,-13h-1v6l5.2,3.1 0.5,-0.9 -4.7,-2.8z" />
</vector>
```
For the other four, draw a simple recognizable glyph (battery rect, lightning bolt, up/down arrows, car-battery box with terminals). They must be monochrome and read at a glance; exact geometry is not load-bearing.

- [ ] **Step 2: Write `WattsonCarScreen`**

`app/src/main/kotlin/dev/wattson/app/car/WattsonCarScreen.kt`:
```kotlin
package dev.wattson.app.car

import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.CarColor
import androidx.car.app.model.CarIcon
import androidx.car.app.model.GridItem
import androidx.car.app.model.GridTemplate
import androidx.car.app.model.ItemList
import androidx.car.app.model.Template
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import dev.wattson.app.R
import dev.wattson.dashboard.CarCell
import dev.wattson.dashboard.CarCellSlot
import dev.wattson.dashboard.CarCellTint
import dev.wattson.dashboard.CarDashboard
import dev.wattson.state.DeviceFleetStateStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class WattsonCarScreen(
    carContext: CarContext,
    private val stateStore: DeviceFleetStateStore,
) : Screen(carContext), DefaultLifecycleObserver {

    private var cells: List<CarCell> = CarDashboard.build(emptyMap(), System.currentTimeMillis())

    init {
        lifecycle.addObserver(this)
    }

    override fun onCreate(owner: LifecycleOwner) {
        // New readings re-template immediately...
        lifecycleScope.launch {
            stateStore.devices.collect { devices ->
                cells = CarDashboard.build(devices, System.currentTimeMillis())
                invalidate()
            }
        }
        // ...and a 1 s tick re-evaluates staleness even when a frozen device sends nothing.
        lifecycleScope.launch {
            while (isActive) {
                delay(1_000L)
                cells = CarDashboard.build(stateStore.devices.value, System.currentTimeMillis())
                invalidate()
            }
        }
    }

    override fun onGetTemplate(): Template {
        val itemList = ItemList.Builder()
        cells.forEach { cell -> itemList.addItem(buildGridItem(cell)) }
        return GridTemplate.Builder()
            .setTitle("Wattson")
            .setHeaderAction(Action.APP_ICON)
            .setSingleList(itemList.build())
            .build()
    }

    private fun buildGridItem(cell: CarCell): GridItem {
        val secondary = if (cell.isStale) "${cell.secondary} · stale" else cell.secondary
        val icon = CarIcon.Builder(IconCompat.createWithResource(carContext, iconRes(cell.slot)))
            .setTint(tintColor(cell.tint))
            .build()
        return GridItem.Builder()
            .setImage(icon, GridItem.IMAGE_TYPE_ICON)
            .setTitle(cell.primary)
            .setText(secondary)
            .build()
    }

    private fun iconRes(slot: CarCellSlot): Int = when (slot) {
        CarCellSlot.BATTERY -> R.drawable.ic_car_battery
        CarCellSlot.ALTERNATOR_STATE -> R.drawable.ic_car_alternator
        CarCellSlot.NET_FLOW -> R.drawable.ic_car_netflow
        CarCellSlot.TIME_REMAINING -> R.drawable.ic_car_time
        CarCellSlot.CAR_BATTERY -> R.drawable.ic_car_voltage
    }

    // The host has final say on color; these are honored only where the OEM theme allows.
    private fun tintColor(tint: CarCellTint): CarColor = when (tint) {
        CarCellTint.POSITIVE, CarCellTint.CHARGING -> CarColor.GREEN
        CarCellTint.NEGATIVE -> CarColor.RED
        CarCellTint.NEUTRAL, CarCellTint.MUTED -> CarColor.DEFAULT
    }
}
```
Note: `GridItem.setText` rejects an empty string; every cell here always has a non-empty secondary, so no guard is needed. If a future cell can be blank, fall back to a single space.

- [ ] **Step 3: Build**

Run: `./gradlew :app:assembleDebug`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 4: Verify on-device (Android Auto)**

Sideload, enable Android Auto developer mode, and launch Wattson via the Desktop Head Unit (DHU) or a real head unit with the phone connected and streaming. Confirm against `docs/design/UI/android-auto.html`:
- All five cells in order: Battery %, Alternator state, Net flow, Time, Car battery V.
- Charging fleet: alternator shows "Charging" (green), net flow "+N W" (green), time "To full".
- Draining: net flow "-N W", time "To empty".
- Alternator absent: its two cells show "Finding alternator".
- Freeze a device (e.g. move it out of range without dropping the link) and confirm the cell flips to "· stale" within ~15 s.

Capture photos/screens for the progress doc.

- [ ] **Step 5: Commit (folds Tasks 5-7 into one reviewed unit)**

```bash
git add app/src/main/kotlin/dev/wattson/app/car/WattsonCarScreen.kt app/src/main/res/drawable/ic_car_battery.xml app/src/main/res/drawable/ic_car_alternator.xml app/src/main/res/drawable/ic_car_netflow.xml app/src/main/res/drawable/ic_car_time.xml app/src/main/res/drawable/ic_car_voltage.xml
git commit -m "Render the Android Auto grid screen from CarDashboard"
```

---

## Task 8: Wire the phone hero "Ns STALE" treatment (`:app`)

Consume the new timestamps on the phone so the new infra is not half-used: the dashboard hero shows the live age and a STALE marker once the Delta's reading passes the threshold (the Phase 2 design's frame-03 treatment, previously a commented omission). Verified on-device.

**Files:**
- Modify: `app/src/main/kotlin/dev/wattson/app/DashboardScreen.kt`

- [ ] **Step 1: Add a one-second clock tick to the dashboard**

In `DashboardScreen`, near the existing `val devices by stateStore.devices.collectAsState()`, add a ticking now-millis state so staleness updates live:
```kotlin
    val nowMillis by produceState(initialValue = System.currentTimeMillis()) {
        while (true) {
            value = System.currentTimeMillis()
            kotlinx.coroutines.delay(1_000L)
        }
    }
```
Add imports `androidx.compose.runtime.produceState` and `androidx.compose.runtime.getValue` if not present.

- [ ] **Step 2: Compute the Delta's staleness for the hero**

Where the hero battery is rendered, derive staleness from the Delta `DeviceState`:
```kotlin
    val deltaState = devices.values.find { it.deviceId == "delta-3-plus" }
    val deltaStale = dev.wattson.dashboard.Staleness.isStale(deltaState?.lastReadingAt, nowMillis)
    val deltaAgeSeconds = dev.wattson.dashboard.Staleness.ageSeconds(deltaState?.lastReadingAt, nowMillis)
```

- [ ] **Step 3: Render the STALE marker on the hero**

When `deltaStale` is true, show the design's marker near the hero cap, e.g. `"${deltaAgeSeconds}s STALE"`, using the existing stale/dimmed styling already in `DashboardScreen` for the reconnecting frame (reuse that treatment; do not invent a new one). When not stale, render nothing extra. Keep the change scoped to the hero; the per-tile dimming for the reconnecting frame already exists and is unchanged.

- [ ] **Step 4: Build**

Run: `./gradlew :app:assembleDebug`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 5: Verify on-device**

Sideload. With a device streaming, the hero shows no STALE marker. Freeze the Delta's readings (out of range, link held) and confirm the hero shows a rising "Ns STALE" within ~15 s and clears when readings resume. Confirm the steady/draining/charging hero states from Phase 2 are unchanged.

- [ ] **Step 6: Commit**

```bash
git add app/src/main/kotlin/dev/wattson/app/DashboardScreen.kt
git commit -m "Show live staleness on the phone dashboard hero"
```

---

## Task 9: Progress doc + phase wrap

**Files:**
- Create: `docs/design/phase-3-progress.md`
- Modify: `CLAUDE.md` (flip the status line to Phase 3 done-pending-verification, once verified)

- [ ] **Step 1: Write `docs/design/phase-3-progress.md`**

Mirror the structure of `phase-2-progress.md`: what landed (toolchain to AGP 9.x, shared `ChargerMode`, reading timestamps + staleness, `CarDashboard`, the CarAppService/Session/Screen), the JVM test counts (note the new `:core` tests), what was verified on-device (the car grid states, phone hero staleness), scope decisions of record (AC-ports cell deferred to Phase 4, short vs long charger labels, staleness threshold 15 s, car staleness copy "· stale" is a Phase 3 choice not in the committed design and should be reviewed), and the carried follow-ups (drift-guard test still pending a third handler; AC-ports reading + the two car toggles are Phase 4; release-build host allowlist instead of ALLOW_ALL).

- [ ] **Step 2: Run both suites once more as the final gate**

Run: `./gradlew :protocol:test :core:test`
Expected: all green.

- [ ] **Step 3: Post-phase review and merge decision**

Run `post-subagent-phase-review` (whole-branch subagent pass, then main-agent self-review of the diff). Do not merge `phase-3` to `main` without Tim's say-so; pushing the working branch is fine.

---

## Self-review (against the handoff and the design)

- **Handoff task one (toolchain) is Task 1** and is gated by build + both suites + a sideload, as required. It is flagged main-agent-executed because the AGP 9 version interplay needs live error feedback.
- **Android Auto plug-in point** matches the handoff: the car Screen reads the app-scoped `DeviceFleetStateStore` via `(carContext.applicationContext as WattsonApplication).stateStore`, maps through `flattenReadings`, reuses `ReadingFormat`/`PowerFlowClassifier`, and opens no second BLE path (the Session only starts the existing `WattsonService`).
- **Charger-mode mapping is lifted into `:core`** (`ChargerMode`), used by both surfaces, killing the duplication the handoff called out.
- **Five cells, not six:** the AC-ports cell is correctly omitted per Tim's decision; the design's six-cell mock and its toggle flows for cells 02/03 are Phase 4. This is stated as a scope decision so a reviewer comparing to the HTML does not read the missing cell as a bug.
- **Staleness:** timestamps added to `DeviceState` with an injectable clock (deterministic tests), consumed on both the car and the phone hero, with a 1 s tick on each surface so a frozen-but-connected device actually crosses the threshold. The car "· stale" copy is a Phase 3 invention (the committed car design draws no staleness) and is called out for on-device review.
- **Placeholder logic** matches the design's partial state (per-device presence drives "Finding alternator"); a reconnecting device with prior data shows its last value stale rather than a placeholder, which the design's dimmed-stale phone frame supports.
- **Testable logic is in `:core`** (`ChargerMode`, `Staleness`, `CarDashboard`, `signedWatts`) and unit-tested; only the un-unit-testable Android framework glue (manifest, service, session, screen, drawables) is verified on-device, consistent with the project's stated testing boundary.
- **Type consistency:** `CarCell`/`CarCellSlot`/`CarCellTint`, `ChargerMode.shortLabel`/`longLabel`/`isActive`, `Staleness.isStale`/`ageSeconds`/`STALE_THRESHOLD_MILLIS`, and `DeviceFleetStateStore(now = ...)` / `DeviceState.lastReadingAt` are used identically across the tasks that define and consume them.

**Known soft spots a reviewer should weigh:** (1) the AGP 9 + Kotlin version pins are a best-effort starting point and may need adjustment against real build output; (2) the car staleness presentation is not in the committed design and needs Tim's eye on-device; (3) starting `WattsonService` from the car Session is guarded by a permission check but the "car launched first, never onboarded" path still shows placeholders rather than a guided message (acceptable for a sideloaded v1, worth a Phase 4 MessageTemplate).
