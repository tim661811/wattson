# Phase 2: Phone/Tablet App v1 (Read-Only) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Read-only phone/tablet v1: both devices (Delta 3 Plus + Alternator Charger) decoded live, onboarding/login with encrypted User ID storage, a foreground service owning BLE, and a responsive Compose dashboard rendered from the declarative Dashboard/Tile model.

**Architecture:** Formalize the L3 handler registry in `:protocol` and add the Alternator handler. Introduce a new pure-JVM `:core` module for everything JVM-testable: the Dashboard/Tile model + tile-type and derived-reading registries, the EcoFlow login client, the device-fleet state store, and reconnect backoff. `:app` keeps only Android-bound code: Keystore storage, the foreground service, the per-device BLE coordinators, and Compose UI.

**Tech Stack:** Kotlin 2.0.21, Gradle 8.10.2, AGP 8.7.3, Compose (BOM 2024.09.03), kotlinx.serialization 1.7.3, kotlinx-coroutines, BouncyCastle (existing), minSdk 33 / compileSdk 35.

---

## Context for an engineer with zero prior exposure

Read first: `docs/design/2026-06-03-architecture.md` (approved design), `docs/design/phase-1-progress.md` (what exists), `docs/design/phase-2-handoff.md` (Phase 2 specifics), repo `CLAUDE.md` (conventions; they are hard rules).

What already exists and works (do not re-derive it):

- `:protocol` (pure JVM): the full EcoFlow BLE V2 handshake (`Handshake`, `Session`), frame reassembly (`FrameReader`), crypto, `Packet` (inner application frame with src/dst/cmdSet/cmdId routing), and `ProtobufReader` (reads top-level varint + fixed32 scalars by field number, no codegen). 31/31 tests green via `./gradlew :protocol:test`.
- `Delta3PlusHandler` in `dev.wattson.handler` decodes the Delta 3 Plus heartbeat (src 0x02 / cmdSet 0xFE / cmdId 0x15, XOR-masked payload) into `Reading`s. Golden-tested against real captured fixtures.
- `:app`: a Phase 1 spike. `BleConnection` (L1 GATT transport, device-agnostic, keep it), `WattsonViewModel` + `SpikeScreen` (single-device scan/connect/decode driven from the Activity; this plan replaces them), `BleUuids` (keep).
- Real captured fixtures at `tests/fixtures/protocol/{delta3plus,alternator}/payload-NNNN.hex`, already on the `:protocol` test classpath as `/protocol/<device>/payload-NNNN.hex`. Hex-encoded full packet frames, decrypted and scrubbed.

Protocol facts verified during planning (decoded the committed alternator fixtures with the dc009 field map from rabits/ha-ef-ble; field numbers are facts, no schema files copied):

- Alternator heartbeat: src **0x14** / cmdSet 0xFE / cmdId 0x15, version 19, payload XOR-masked with `seq[0]` exactly like the Delta 3. One heartbeat carries ALL fields (not split across messages like the Delta 3).
- Alternator `DisplayPropertyUpload` fields (all top-level scalars, so `ProtobufReader` needs NO extension): 3 `pow_in_sum_w` float, 4 `pow_out_sum_w` float, 102 `cms_batt_temp` int32, 105 `pow_get_dc_bidi` float, 139 `sp_charger_car_batt_vol` float, 262 `cms_batt_soc` float, 268 `cms_dsg_rem_time` uint32, 269 `cms_chg_rem_time` uint32, 581 `sp_charger_chg_mode` enum (0 idle / 1 charge / 2 battery maintenance / 3 reverse charge), 597 `sp_charger_chg_open` bool.
- Golden values from fixture `alternator/payload-0005.hex`: soc 99.0, dc_bidi 0.0, car battery 12.5695 V, mode 1, open 1, dsg_rem 3959, chg_rem 143999, temp 19.
- Serial prefixes (ha-ef-ble `alternator_charger.py` SN_PREFIX): `F371`, `F372` (800W), `DC01` (500W; Tim's unit).
- The alternator DOES send the time request: fixture `alternator/payload-0003.hex` is src 0x35 / cmdSet 0x01 / cmdId 0x52 with empty payload. ha-ef-ble replies with three packets (`sendUtcTime`, `sendRTCRespond`, `sendRTCCheck`); the Phase 0 capture had those replies in play, so we implement them (Task 4) rather than risk a quiet device.
- ha-ef-ble's V3 `Packet.to_bytes` never XORs outgoing payloads (XOR is a V4-only path), and our Kotlin `Packet.toBytes()` already matches it byte-for-byte, so outgoing time packets need no new serialization beyond a 1-field protobuf writer.

## Decisions locked in this plan (raise with Tim before deviating)

- **`commands()` is deferred to Phase 4.** The handoff says "formalize matches/parse/commands", but with no command/ack machinery a `commands()` returning an empty list of a memberless type is dead code. The `DeviceHandler` KDoc names it as the Phase 4 extension instead.
- **`Reading` stays as-is** (key/label/unit/value). The `controllable` flag arrives with control in Phase 4.
- **Reading keys are namespaced by handler `deviceId`** (`"delta-3-plus:battery_soc"`), not by serial. Exported dashboards must be shareable; serials are per-account identifiers and must not end up in shared JSON. Known limitation: two devices of the same model would collide (Tim has one of each; revisit when it matters).
- **No `EncryptedSharedPreferences`** (Jetpack security-crypto is deprecated). The User ID is encrypted with an Android Keystore AES/GCM key and the ciphertext stored in plain SharedPreferences.
- **Status-tile value labels** live in `Tile.options` as `"valueLabel.<n>" -> "<label>"` entries. Presentation stays in the declarative dashboard document, `Reading` stays numeric.
- **Continuous low-power scan** while the service runs, deduped by serial. Reconnects go straight to the retained `BluetoothDevice` (no rescan needed). Simple and adequate for a plugged-in camper hub.
- **Locale**: all reading values format with `Locale.ROOT` (fixes the "98,6 %" spike shortcut).
- **No BLE-hub designation setting in v1** (the design's open question). Phone and tablet each run the full app; whichever connects first holds a device's link and the other surfaces the one-connection state. An explicit hub setting is deferred until real usage shows it is needed.

## UI design gates (design doc §UI workflow)

Task 1 writes prompts for Tim's "open design" tool and hands them off. Tasks 2-13 do not need the designs. Tasks 14-16 (onboarding UI, phone dashboard UI, tablet layout) are **GATED**: before starting each, confirm the returned design exists; if it does not, STOP and ask Tim rather than inventing visuals. Each gated task builds the full functional screen with a plain baseline layout, then restyles to the returned design.

## File structure

```
protocol/src/main/kotlin/dev/wattson/handler/
  DeviceHandler.kt              (new: L3 interface)
  DeviceHandlerRegistry.kt      (new: the extension point)
  Delta3PlusHandler.kt          (modify: implement interface, parse(ByteArray))
  AlternatorChargerHandler.kt   (new)
protocol/src/main/kotlin/dev/wattson/protocol/
  ProtobufWriter.kt             (new: minimal varint-field writer)
  TimeSync.kt                   (new: time-request detection + 3 reply packets)
core/                           (new module, pure JVM)
  src/main/kotlin/dev/wattson/dashboard/
    Dashboard.kt                (Dashboard, Tile, DashboardJson)
    TileTypeRegistry.kt         (descriptors + validation)
    DerivedReadings.kt          (provider interface, NetPowerProvider, registry)
    DefaultDashboardGenerator.kt
    ReadingFormat.kt            (Locale.ROOT value + minutes formatting)
  src/main/kotlin/dev/wattson/login/
    EcoFlowLoginClient.kt       (body build, response parse, host fallback)
  src/main/kotlin/dev/wattson/state/
    DeviceFleetStateStore.kt    (per-device phase + readings, flatten helper)
    ReconnectBackoff.kt
app/src/main/kotlin/dev/wattson/app/
  WattsonApplication.kt         (new: app-scoped store instances)
  UserIdStore.kt                (new: Keystore-encrypted persistence)
  WattsonService.kt             (new: foreground service, owns FleetCoordinator)
  FleetCoordinator.kt           (new: scan + one DeviceCoordinator per device)
  DeviceCoordinator.kt          (new: per-device connect/handshake/decode/reconnect)
  HttpJsonPoster.kt             (new: HttpURLConnection POST for login)
  OnboardingScreen.kt           (new, design-gated)
  DashboardScreen.kt            (new, design-gated)
  TileRenderers.kt              (new, design-gated: composable per tile type)
  MainActivity.kt               (modify: onboarding/dashboard switch)
  WattsonViewModel.kt           (DELETE in Task 13; logic moves to coordinators/store)
```

Tests mirror sources: `protocol/src/test/kotlin/dev/wattson/{handler,protocol}/...`, `core/src/test/kotlin/dev/wattson/{dashboard,login,state}/...`. `:app` deliberately has no unit tests (L1/L5 are on-device verified; all logic lives in `:protocol`/`:core`).

Run tests with `./gradlew :protocol:test :core:test`; build the APK with `./gradlew :app:assembleDebug`.

---

### Task 1: Write the UI design prompts and hand off to Tim

No code. Produces the three design-tool prompts so the designs come back while Tasks 2-13 proceed.

**Files:**
- Create: `docs/design/ui-prompts/2026-06-03-onboarding-login.md`
- Create: `docs/design/ui-prompts/2026-06-03-phone-dashboard.md`
- Create: `docs/design/ui-prompts/2026-06-03-tablet-dashboard.md`

- [ ] **Step 1: Write the three prompts**

Each prompt must describe, for Tim's "open design" tool: the screen's purpose, every element it must contain, the data it shows (use the real reading set), and the platform (Android, Jetpack Compose, Material 3, dark-friendly for camper night use). Content requirements per screen:

1. *Onboarding/login*: app name + one-line purpose; EcoFlow email/phone + password fields; a "log in" action; an expandable "enter User ID directly" fallback (single text field + save); error display for failed login; a note that login happens once and everything afterwards is offline; notification-permission rationale step.
2. *Phone dashboard*: per-device connection status row (device name, state: connecting / connected / reconnecting / waiting, plus an info hint that a device already connected to the official EcoFlow app cannot be reached); a tile grid showing: Delta 3 battery % (hero tile), alternator charger status (idle/charging/maintenance/reverse), net power W, input W, output W, alternator DC power W, time-to-full, time-to-empty, car battery voltage; values update live; loading/empty states for not-yet-connected devices.
3. *Tablet dashboard*: same content as phone on a Samsung Tab S11 Ultra (landscape, large canvas, mounted in a camper as a wall dashboard); roomier multi-column layout; readable from a distance.

- [ ] **Step 2: Commit and hand off**

```bash
git add docs/design/ui-prompts/
git commit -m "Phase 2: UI design prompts for the open-design handoff"
```

Tell Tim the three prompts are ready and continue with Task 2; Tasks 14-16 wait on the returned designs.

---

### Task 2: L3 `DeviceHandler` interface + registry; refactor `Delta3PlusHandler`

**Files:**
- Create: `protocol/src/main/kotlin/dev/wattson/handler/DeviceHandler.kt`
- Create: `protocol/src/main/kotlin/dev/wattson/handler/DeviceHandlerRegistry.kt`
- Modify: `protocol/src/main/kotlin/dev/wattson/handler/Delta3PlusHandler.kt`
- Modify: `protocol/src/test/kotlin/dev/wattson/handler/Delta3PlusHandlerTest.kt`
- Create: `protocol/src/test/kotlin/dev/wattson/handler/DeviceHandlerRegistryTest.kt`
- Modify: `app/src/main/kotlin/dev/wattson/app/WattsonViewModel.kt` (call-site only, keeps the spike building)

The key interface change: handlers take the **decrypted frame bytes**, not a pre-parsed `Packet`, because per-device XOR unmasking is an L3 concern (`Packet.fromBytes(bytes, isXor = ...)` belongs inside the handler).

- [ ] **Step 1: Write the failing registry test**

```kotlin
// protocol/src/test/kotlin/dev/wattson/handler/DeviceHandlerRegistryTest.kt
package dev.wattson.handler

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DeviceHandlerRegistryTest {
    @Test
    fun resolvesTheDelta3PlusBySerialPrefix() {
        val handler = DeviceHandlerRegistry.handlerFor("P351ZEB4ZEAL0001")

        assertEquals("delta-3-plus", handler?.deviceId)
        assertEquals("Delta 3 Plus", handler?.displayName)
    }

    @Test
    fun returnsNullForAnUnknownSerial() {
        assertNull(DeviceHandlerRegistry.handlerFor("X999UNKNOWN00001"))
    }
}
```

- [ ] **Step 2: Update `Delta3PlusHandlerTest` to the frame-bytes interface**

Replace the two decode tests' packet construction and the negative test (the rest of the file stays):

```kotlin
    @Test
    fun decodesBatteryAndRemainingTimeFromARealHeartbeat() {
        // Real Delta 3 Plus heartbeat captured in Phase 0 (battery was ~98.8% at capture).
        // The version-19 payload is XOR-masked with seq[0]; the handler owns undoing it.
        val readings = handler.parse(loadFixture("payload-0010.hex")).associateBy { it.key }

        assertEquals(98.77, readings.getValue("battery_soc").value, 0.01)
        assertEquals("%", readings.getValue("battery_soc").unit)
        assertEquals(12927.0, readings.getValue("charge_remaining_minutes").value, 0.0)
        assertEquals(3959.0, readings.getValue("discharge_remaining_minutes").value, 0.0)
    }

    @Test
    fun decodesThroughputPowerFromARealHeartbeat() {
        val readings = handler.parse(loadFixture("payload-0007.hex")).associateBy { it.key }

        assertEquals(0.0, readings.getValue("input_power").value, 0.01)
        assertEquals(0.0, readings.getValue("output_power").value, 0.01)
    }

    @Test
    fun ignoresNonHeartbeatFrames() {
        val unrelated = Packet(src = 0x35, dst = 0x21, cmdSet = 0x01, cmdId = 0x52)

        assertTrue(handler.parse(unrelated.toBytes()).isEmpty())
    }
```

- [ ] **Step 3: Run the suite to verify it fails**

Run: `./gradlew :protocol:test --tests "dev.wattson.handler.*"`
Expected: FAIL: `DeviceHandlerRegistry` does not exist; `parse` has the wrong signature.

- [ ] **Step 4: Create the interface**

```kotlin
// protocol/src/main/kotlin/dev/wattson/handler/DeviceHandler.kt
package dev.wattson.handler

/**
 * L3 extension point: one self-contained handler per supported EcoFlow device model.
 *
 * A handler owns everything model-specific: which serial prefixes are "its" devices,
 * which routed commands carry telemetry, the protobuf field map, and per-device quirks
 * such as XOR-masked payloads (which is why [parse] takes the raw decrypted frame
 * bytes from `Session.receiveRaw`, not a pre-parsed `Packet`).
 *
 * Adding a new device = one implementation of this interface registered in
 * [DeviceHandlerRegistry]. L1/L2/L4/L5 do not change.
 *
 * Phase 4 (control) extends this contract with `commands()`: the controllable
 * actions a device exposes, with packet builders. Deliberately absent until the
 * command/ack machinery exists.
 */
interface DeviceHandler {
    /** Stable identifier that namespaces this device's readings, e.g. "delta-3-plus". */
    val deviceId: String

    /** Human-readable model name for the UI, e.g. "Delta 3 Plus". */
    val displayName: String

    /** Does this handler own the device advertising this serial number? */
    fun matches(serial: String): Boolean

    /**
     * Decode one decrypted application frame into typed readings.
     * Frames this handler does not recognize decode to an empty list.
     */
    fun parse(frame: ByteArray): List<Reading>
}
```

- [ ] **Step 5: Create the registry**

```kotlin
// protocol/src/main/kotlin/dev/wattson/handler/DeviceHandlerRegistry.kt
package dev.wattson.handler

/**
 * The registered [DeviceHandler]s. This list is the contributor-facing extension
 * point from the design: support for a new EcoFlow device is one new handler class
 * plus one entry here.
 */
object DeviceHandlerRegistry {
    private val handlers: List<DeviceHandler> = listOf(
        Delta3PlusHandler(),
    )

    fun handlerFor(serial: String): DeviceHandler? = handlers.firstOrNull { it.matches(serial) }

    val all: List<DeviceHandler> get() = handlers
}
```

- [ ] **Step 6: Refactor `Delta3PlusHandler` to implement the interface**

Replace the class declaration and `parse`; the companion's constants stay unchanged:

```kotlin
class Delta3PlusHandler : DeviceHandler {
    override val deviceId = "delta-3-plus"
    override val displayName = "Delta 3 Plus"

    override fun matches(serial: String): Boolean = SERIAL_PREFIXES.any { serial.startsWith(it) }

    override fun parse(frame: ByteArray): List<Reading> {
        // The version-19 heartbeat payload is XOR-masked with seq[0]; fromBytes undoes it.
        val packet = Packet.fromBytes(frame, isXor = true) ?: return emptyList()
        if (packet.src != HEARTBEAT_SRC || packet.cmdSet != HEARTBEAT_CMD_SET || packet.cmdId != HEARTBEAT_CMD_ID) {
            return emptyList()
        }
        val fields = ProtobufReader(packet.payload)
        val readings = mutableListOf<Reading>()
        fields.float(FIELD_BATTERY_SOC)?.let {
            readings += Reading("battery_soc", "Battery", "%", it.toDouble())
        }
        fields.float(FIELD_INPUT_POWER)?.let {
            readings += Reading("input_power", "Input", "W", it.toDouble())
        }
        fields.float(FIELD_OUTPUT_POWER)?.let {
            readings += Reading("output_power", "Output", "W", it.toDouble())
        }
        fields.uint32(FIELD_CHARGE_REMAINING_MINUTES)?.let {
            readings += Reading("charge_remaining_minutes", "Time to full", "min", it.toDouble())
        }
        fields.uint32(FIELD_DISCHARGE_REMAINING_MINUTES)?.let {
            readings += Reading("discharge_remaining_minutes", "Time to empty", "min", it.toDouble())
        }
        return readings
    }
    // companion object unchanged
}
```

Also update the class KDoc's first paragraph: it now receives raw decrypted frame bytes and owns the XOR unmasking (drop the "the caller runs Packet.fromBytes" sentence).

- [ ] **Step 7: Fix the spike call site so `:app` still builds**

In `WattsonViewModel.displayDecryptedFrames`, the handler now takes frames directly; `Packet.fromBytes` remains only for the log rendering:

```kotlin
    private fun displayDecryptedFrames(decryptedFrames: List<ByteArray>) {
        val newReadings = decryptedFrames.flatMap(delta3Handler::parse)
        // For the raw-frame log only; the handler owns the XOR quirk for decoding.
        val packets = decryptedFrames.mapNotNull { Packet.fromBytes(it, isXor = true) }
        if (packets.isEmpty() && newReadings.isEmpty()) return
        val rendered = packets.map(::renderPacket)
        state.update { current ->
            current.copy(
                readings = mergeReadings(current.readings, newReadings),
                packetLog = (rendered + current.packetLog).take(MAX_LOG_LINES),
            )
        }
    }
```

- [ ] **Step 8: Run tests and the app build**

Run: `./gradlew :protocol:test :app:assembleDebug`
Expected: all tests PASS (33 total: 31 existing + 2 registry), APK builds.

- [ ] **Step 9: Commit**

```bash
git add protocol/src app/src/main/kotlin/dev/wattson/app/WattsonViewModel.kt
git commit -m "Formalize the L3 device-handler interface and registry"
```

---

### Task 3: `AlternatorChargerHandler` + golden-vector tests

**Files:**
- Create: `protocol/src/main/kotlin/dev/wattson/handler/AlternatorChargerHandler.kt`
- Create: `protocol/src/test/kotlin/dev/wattson/handler/AlternatorChargerHandlerTest.kt`
- Modify: `protocol/src/main/kotlin/dev/wattson/handler/DeviceHandlerRegistry.kt` (one line)

- [ ] **Step 1: Write the failing golden test**

```kotlin
// protocol/src/test/kotlin/dev/wattson/handler/AlternatorChargerHandlerTest.kt
package dev.wattson.handler

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AlternatorChargerHandlerTest {
    private fun loadFixture(name: String): ByteArray {
        val hex = AlternatorChargerHandlerTest::class.java
            .getResourceAsStream("/protocol/alternator/$name")!!
            .use { it.readBytes() }
            .toString(Charsets.US_ASCII)
            .filter { !it.isWhitespace() }
        return hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    }

    private val handler = AlternatorChargerHandler()

    @Test
    fun matchesAlternatorSerialPrefixes() {
        assertTrue(handler.matches("DC01ZEB4ZEAL0001")) // 500W
        assertTrue(handler.matches("F371ZEB4ZEAL0001")) // 800W
        assertTrue(handler.matches("F372ZEB4ZEAL0001")) // 800W
        assertTrue(!handler.matches("P351ZEB4ZEAL0001")) // Delta 3 Plus
    }

    @Test
    fun decodesAFullRealHeartbeat() {
        // Real Alternator Charger heartbeat captured in Phase 0. Unlike the Delta 3,
        // one heartbeat carries every field (battery, charger, and car-battery blocks).
        val readings = handler.parse(loadFixture("payload-0005.hex")).associateBy { it.key }

        assertEquals(99.0, readings.getValue("battery_soc").value, 0.01)
        assertEquals("%", readings.getValue("battery_soc").unit)
        assertEquals(0.0, readings.getValue("dc_power").value, 0.01)
        assertEquals("W", readings.getValue("dc_power").unit)
        assertEquals(12.57, readings.getValue("car_battery_voltage").value, 0.01)
        assertEquals("V", readings.getValue("car_battery_voltage").unit)
        assertEquals(1.0, readings.getValue("charger_enabled").value, 0.0)
        assertEquals(1.0, readings.getValue("charger_mode").value, 0.0) // 1 = charge
        assertEquals(143999.0, readings.getValue("charge_remaining_minutes").value, 0.0)
        assertEquals(3959.0, readings.getValue("discharge_remaining_minutes").value, 0.0)
        assertEquals(19.0, readings.getValue("battery_temperature").value, 0.0)
    }

    @Test
    fun ignoresNonHeartbeatFrames() {
        // payload-0001 is a real captured auth-status frame (src 0x35), not telemetry.
        assertTrue(handler.parse(loadFixture("payload-0001.hex")).isEmpty())
    }
}
```

- [ ] **Step 2: Run it to verify it fails**

Run: `./gradlew :protocol:test --tests "dev.wattson.handler.AlternatorChargerHandlerTest"`
Expected: FAIL: `AlternatorChargerHandler` does not exist.

- [ ] **Step 3: Implement the handler**

```kotlin
// protocol/src/main/kotlin/dev/wattson/handler/AlternatorChargerHandler.kt
package dev.wattson.handler

import dev.wattson.protocol.Packet
import dev.wattson.protocol.ProtobufReader

/**
 * L3 device handler for the EcoFlow Alternator Charger (500W and 800W).
 *
 * Decodes the `DisplayPropertyUpload` heartbeat (routed src 0x14 / cmdSet 0xFE /
 * cmdId 0x15, XOR-masked payload like the Delta 3's). The protobuf field numbers
 * come from rabits/ha-ef-ble's `dc009_apl_comm` definitions and its
 * `alternator_charger` field map (Apache-2.0; see NOTICE) and are validated
 * against real Phase 0 captures in `AlternatorChargerHandlerTest`.
 *
 * Unlike the Delta 3 (which splits telemetry across heartbeats), one Alternator
 * heartbeat carries the full field set.
 */
class AlternatorChargerHandler : DeviceHandler {
    override val deviceId = "alternator-charger"
    override val displayName = "Alternator Charger"

    override fun matches(serial: String): Boolean = SERIAL_PREFIXES.any { serial.startsWith(it) }

    override fun parse(frame: ByteArray): List<Reading> {
        val packet = Packet.fromBytes(frame, isXor = true) ?: return emptyList()
        if (packet.src != HEARTBEAT_SRC || packet.cmdSet != HEARTBEAT_CMD_SET || packet.cmdId != HEARTBEAT_CMD_ID) {
            return emptyList()
        }
        val fields = ProtobufReader(packet.payload)
        val readings = mutableListOf<Reading>()
        fields.float(FIELD_BATTERY_SOC)?.let {
            readings += Reading("battery_soc", "Battery", "%", it.toDouble())
        }
        fields.float(FIELD_DC_POWER)?.let {
            readings += Reading("dc_power", "DC power", "W", it.toDouble())
        }
        fields.float(FIELD_CAR_BATTERY_VOLTAGE)?.let {
            readings += Reading("car_battery_voltage", "Car battery", "V", it.toDouble())
        }
        fields.uint32(FIELD_CHARGER_ENABLED)?.let {
            readings += Reading("charger_enabled", "Charging enabled", "", it.toDouble())
        }
        fields.uint32(FIELD_CHARGER_MODE)?.let {
            // 0 idle, 1 charge, 2 battery maintenance, 3 reverse charge (dc009 enum).
            readings += Reading("charger_mode", "Charger mode", "", it.toDouble())
        }
        fields.uint32(FIELD_CHARGE_REMAINING_MINUTES)?.let {
            readings += Reading("charge_remaining_minutes", "Time to full", "min", it.toDouble())
        }
        fields.uint32(FIELD_DISCHARGE_REMAINING_MINUTES)?.let {
            readings += Reading("discharge_remaining_minutes", "Time to empty", "min", it.toDouble())
        }
        fields.uint32(FIELD_BATTERY_TEMPERATURE)?.let {
            readings += Reading("battery_temperature", "Battery temp", "°C", it.toDouble())
        }
        return readings
    }

    private companion object {
        // ha-ef-ble alternator_charger SN_PREFIX: F371/F372 (800W), DC01 (500W).
        val SERIAL_PREFIXES = listOf("F371", "F372", "DC01")

        const val HEARTBEAT_SRC = 0x14
        const val HEARTBEAT_CMD_SET = 0xFE
        const val HEARTBEAT_CMD_ID = 0x15

        // dc009_apl_comm.DisplayPropertyUpload field numbers (rabits/ha-ef-ble).
        const val FIELD_BATTERY_TEMPERATURE = 102 // cms_batt_temp
        const val FIELD_DC_POWER = 105 // pow_get_dc_bidi
        const val FIELD_CAR_BATTERY_VOLTAGE = 139 // sp_charger_car_batt_vol
        const val FIELD_BATTERY_SOC = 262 // cms_batt_soc
        const val FIELD_DISCHARGE_REMAINING_MINUTES = 268 // cms_dsg_rem_time
        const val FIELD_CHARGE_REMAINING_MINUTES = 269 // cms_chg_rem_time
        const val FIELD_CHARGER_MODE = 581 // sp_charger_chg_mode
        const val FIELD_CHARGER_ENABLED = 597 // sp_charger_chg_open
    }
}
```

- [ ] **Step 4: Register it**

In `DeviceHandlerRegistry`, the handlers list becomes:

```kotlin
    private val handlers: List<DeviceHandler> = listOf(
        Delta3PlusHandler(),
        AlternatorChargerHandler(),
    )
```

Add a registry test asserting the new mapping (in `DeviceHandlerRegistryTest`):

```kotlin
    @Test
    fun resolvesTheAlternatorChargerBySerialPrefix() {
        assertEquals("alternator-charger", DeviceHandlerRegistry.handlerFor("DC01ZEB4ZEAL0001")?.deviceId)
    }
```

- [ ] **Step 5: Run the suite**

Run: `./gradlew :protocol:test`
Expected: PASS (all tests, including the three new alternator tests and the registry addition).

- [ ] **Step 6: Commit**

```bash
git add protocol/src
git commit -m "Add the Alternator Charger handler, golden-tested against Phase 0 captures"
```

---

### Task 4: `ProtobufWriter` + `TimeSync` (the device's time request gets a reply)

The alternator asks the host for the time after auth (real fixture `alternator/payload-0003.hex`: src 0x35 / cmdSet 0x01 / cmdId 0x52, empty payload). ha-ef-ble answers with three packets; the Phase 0 capture had those replies in play, so the device may go quiet without them. Port the three builders. They are pure packet construction, fully unit-testable.

**Files:**
- Create: `protocol/src/main/kotlin/dev/wattson/protocol/ProtobufWriter.kt`
- Create: `protocol/src/main/kotlin/dev/wattson/protocol/TimeSync.kt`
- Create: `protocol/src/test/kotlin/dev/wattson/protocol/ProtobufWriterTest.kt`
- Create: `protocol/src/test/kotlin/dev/wattson/protocol/TimeSyncTest.kt`

- [ ] **Step 1: Write the failing writer test**

```kotlin
// protocol/src/test/kotlin/dev/wattson/protocol/ProtobufWriterTest.kt
package dev.wattson.protocol

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class ProtobufWriterTest {
    @Test
    fun encodesAVarintFieldWithTheCanonicalWireBytes() {
        // The protobuf documentation's worked example: field 1, value 300 -> 08 AC 02.
        val bytes = ProtobufWriter().varint(1, 300).toBytes()

        assertContentEquals(byteArrayOf(0x08, 0xAC.toByte(), 0x02), bytes)
    }

    @Test
    fun roundTripsThroughProtobufReader() {
        val bytes = ProtobufWriter().varint(1, 1_700_000_000L).toBytes()

        assertEquals(1_700_000_000, ProtobufReader(bytes).uint32(1))
    }
}
```

- [ ] **Step 2: Write the failing TimeSync test**

```kotlin
// protocol/src/test/kotlin/dev/wattson/protocol/TimeSyncTest.kt
package dev.wattson.protocol

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TimeSyncTest {
    private fun loadFixture(name: String): ByteArray {
        val hex = TimeSyncTest::class.java
            .getResourceAsStream("/protocol/alternator/$name")!!
            .use { it.readBytes() }
            .toString(Charsets.US_ASCII)
            .filter { !it.isWhitespace() }
        return hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    }

    @Test
    fun recognizesTheRealCapturedTimeRequest() {
        // payload-0003 is the Alternator's actual time request from the Phase 0 capture.
        val packet = Packet.fromBytes(loadFixture("payload-0003.hex"))!!

        assertTrue(TimeSync.isTimeRequest(packet))
    }

    @Test
    fun doesNotMistakeAHeartbeatForATimeRequest() {
        val heartbeat = Packet.fromBytes(loadFixture("payload-0005.hex"))!!

        assertTrue(!TimeSync.isTimeRequest(heartbeat))
    }

    @Test
    fun buildsTheUtcTimePacket() {
        val packet = TimeSync.utcTimePacket(epochSeconds = 1_700_000_000L)

        assertEquals(0x21, packet.src)
        assertEquals(0x0B, packet.dst)
        assertEquals(0x01, packet.cmdSet)
        assertEquals(0x55, packet.cmdId)
        assertEquals(0x13, packet.version)
        // SysUTCSync { sys_utc_time = 1: varint } (utc_sys proto, field number is a fact).
        assertEquals(1_700_000_000, ProtobufReader(packet.payload).uint32(1))
    }

    @Test
    fun buildsTheRtcRespondPacketWithLittleEndianTimeAndSignedTimezone() {
        val packet = TimeSync.rtcRespondPacket(epochSeconds = 1_700_000_000L, timezoneOffsetHours = 2.0)

        assertEquals(0x21, packet.src)
        assertEquals(0x35, packet.dst)
        assertEquals(0x01, packet.cmdSet)
        assertEquals(0x52, packet.cmdId)
        assertEquals(0x03, packet.version)
        // 1_700_000_000 = 0x6553F100 little-endian, then tzMajor=+2, tzMinor=0.
        assertContentEquals(
            byteArrayOf(0x00, 0xF1.toByte(), 0x53, 0x65, 0x02, 0x00),
            packet.payload,
        )
    }

    @Test
    fun encodesNegativeHalfHourTimezonesLikeThePythonReference() {
        val packet = TimeSync.rtcRespondPacket(epochSeconds = 1_700_000_000L, timezoneOffsetHours = -3.5)

        // struct.pack("<b", -3) + struct.pack("<b", -50) in the ha-ef-ble reference.
        assertContentEquals(
            byteArrayOf(0x00, 0xF1.toByte(), 0x53, 0x65, 0xFD.toByte(), 0xCE.toByte()),
            packet.payload,
        )
    }

    @Test
    fun buildsTheRtcCheckPacket() {
        val packet = TimeSync.rtcCheckPacket(epochSeconds = 1_700_000_000L, timezoneOffsetHours = 2.0)

        assertEquals(0x53, packet.cmdId)
        assertEquals(0x35, packet.dst)
    }
}
```

- [ ] **Step 3: Run both to verify they fail**

Run: `./gradlew :protocol:test --tests "dev.wattson.protocol.ProtobufWriterTest" --tests "dev.wattson.protocol.TimeSyncTest"`
Expected: FAIL: neither class exists.

- [ ] **Step 4: Implement `ProtobufWriter`**

```kotlin
// protocol/src/main/kotlin/dev/wattson/protocol/ProtobufWriter.kt
package dev.wattson.protocol

import java.io.ByteArrayOutputStream

/**
 * A minimal protobuf wire-format writer, the encode counterpart of [ProtobufReader].
 * Only varint fields so far: that is all the outgoing time-sync messages need.
 * Phase 4 (control writes) extends this with the field types its commands require.
 */
class ProtobufWriter {
    private val output = ByteArrayOutputStream()

    fun varint(fieldNumber: Int, value: Long): ProtobufWriter {
        writeVarint((fieldNumber.toLong() shl 3) or WIRE_VARINT)
        writeVarint(value)
        return this
    }

    fun toBytes(): ByteArray = output.toByteArray()

    private fun writeVarint(value: Long) {
        var remaining = value
        while (true) {
            val sevenBits = (remaining and 0x7F).toInt()
            remaining = remaining ushr 7
            if (remaining == 0L) {
                output.write(sevenBits)
                return
            }
            output.write(sevenBits or 0x80)
        }
    }

    private companion object {
        const val WIRE_VARINT = 0L
    }
}
```

- [ ] **Step 5: Implement `TimeSync`**

```kotlin
// protocol/src/main/kotlin/dev/wattson/protocol/TimeSync.kt
package dev.wattson.protocol

import java.io.ByteArrayOutputStream

/**
 * The device-initiated time synchronization exchange (ported from rabits/ha-ef-ble
 * `TimeCommands`, Apache-2.0; see NOTICE).
 *
 * After auth, a device may ask the host for the time with an empty-payload
 * src 0x35 / cmdSet 0x01 / cmdId 0x52 packet (the Alternator does; see the real
 * captured fixture in `TimeSyncTest`). The reference replies with all three
 * packets below; callers should do the same via [replyPackets].
 */
object TimeSync {
    private const val CMD_SET_TIME = 0x52 // NET_BLE_COMMAND_CMD_SET_RET_TIME
    private const val CMD_CHECK_TIME = 0x53 // NET_BLE_COMMAND_CMD_CHECK_RET_TIME

    fun isTimeRequest(packet: Packet): Boolean =
        packet.src == 0x35 && packet.cmdSet == 0x01 && packet.cmdId == CMD_SET_TIME &&
            packet.payload.isEmpty()

    fun replyPackets(epochSeconds: Long, timezoneOffsetHours: Double): List<Packet> = listOf(
        utcTimePacket(epochSeconds),
        rtcRespondPacket(epochSeconds, timezoneOffsetHours),
        rtcCheckPacket(epochSeconds, timezoneOffsetHours),
    )

    /** UTC time as a one-field protobuf (utc_sys SysUTCSync { sys_utc_time = 1 }). */
    fun utcTimePacket(epochSeconds: Long): Packet = Packet(
        src = 0x21,
        dst = 0x0B,
        cmdSet = 0x01,
        cmdId = 0x55,
        payload = ProtobufWriter().varint(1, epochSeconds).toBytes(),
        version = 0x13,
    )

    /** RTC respond: uint32-LE epoch seconds + signed timezone major/minor bytes. */
    fun rtcRespondPacket(epochSeconds: Long, timezoneOffsetHours: Double): Packet = Packet(
        src = 0x21,
        dst = 0x35,
        cmdSet = 0x01,
        cmdId = CMD_SET_TIME,
        payload = rtcPayload(epochSeconds, timezoneOffsetHours),
        version = 0x03,
    )

    /** RTC check: same payload as the respond, different command id. */
    fun rtcCheckPacket(epochSeconds: Long, timezoneOffsetHours: Double): Packet = Packet(
        src = 0x21,
        dst = 0x35,
        cmdSet = 0x01,
        cmdId = CMD_CHECK_TIME,
        payload = rtcPayload(epochSeconds, timezoneOffsetHours),
        version = 0x03,
    )

    private fun rtcPayload(epochSeconds: Long, timezoneOffsetHours: Double): ByteArray {
        // Matches the Python reference: tz_maj = int(offset), tz_min = int((offset - tz_maj) * 100).
        val timezoneMajor = timezoneOffsetHours.toInt()
        val timezoneMinor = ((timezoneOffsetHours - timezoneMajor) * 100).toInt()
        val output = ByteArrayOutputStream()
        writeUInt16LE(output, (epochSeconds and 0xFFFF).toInt())
        writeUInt16LE(output, ((epochSeconds ushr 16) and 0xFFFF).toInt())
        output.write(timezoneMajor and 0xFF)
        output.write(timezoneMinor and 0xFF)
        return output.toByteArray()
    }
}
```

- [ ] **Step 6: Run the suite**

Run: `./gradlew :protocol:test`
Expected: PASS.

- [ ] **Step 7: Commit**

```bash
git add protocol/src
git commit -m "Add ProtobufWriter and the TimeSync reply packets the Alternator requests"
```

---

### Task 5: `:core` module scaffold + Dashboard/Tile model

**Files:**
- Modify: `settings.gradle.kts`
- Modify: `build.gradle.kts` (root)
- Create: `core/build.gradle.kts`
- Create: `core/src/main/kotlin/dev/wattson/dashboard/Dashboard.kt`
- Create: `core/src/test/kotlin/dev/wattson/dashboard/DashboardJsonTest.kt`

- [ ] **Step 1: Wire the module**

`settings.gradle.kts`: add below `include(":protocol")`:

```kotlin
include(":core")
```

Root `build.gradle.kts`: add to the plugins block:

```kotlin
    id("org.jetbrains.kotlin.plugin.serialization") version "2.0.21" apply false
```

Create `core/build.gradle.kts`:

```kotlin
plugins {
    kotlin("jvm")
    kotlin("plugin.serialization")
}

dependencies {
    // Reading is the protocol layer's output type; the dashboard binds against it.
    api(project(":protocol"))
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
    testImplementation(kotlin("test"))
}

kotlin {
    jvmToolchain(17)
}

tasks.test {
    useJUnitPlatform()
}
```

- [ ] **Step 2: Write the failing JSON round-trip test**

```kotlin
// core/src/test/kotlin/dev/wattson/dashboard/DashboardJsonTest.kt
package dev.wattson.dashboard

import kotlin.test.Test
import kotlin.test.assertEquals

class DashboardJsonTest {
    private val dashboard = Dashboard(
        name = "Camper",
        tiles = listOf(
            Tile(type = "number", boundReadingKeys = listOf("delta-3-plus:battery_soc")),
            Tile(
                type = "status",
                boundReadingKeys = listOf("alternator-charger:charger_mode"),
                options = mapOf("valueLabel.0" to "Idle", "valueLabel.1" to "Charging"),
            ),
        ),
    )

    @Test
    fun roundTripsThroughJson() {
        assertEquals(dashboard, DashboardJson.decode(DashboardJson.encode(dashboard)))
    }

    @Test
    fun decodingToleratesUnknownKeysFromNewerVersions() {
        // A shared dashboard exported by a future Wattson must still import here.
        val json = """{"name":"Future","futureField":true,"tiles":[
            {"type":"number","boundReadingKeys":["delta-3-plus:battery_soc"],"newTileField":1}
        ]}"""

        val decoded = DashboardJson.decode(json)

        assertEquals("Future", decoded.name)
        assertEquals(1, decoded.tiles.size)
    }

    @Test
    fun optionsDefaultToEmptyWhenAbsent() {
        val json = """{"name":"Minimal","tiles":[{"type":"number","boundReadingKeys":["a:b"]}]}"""

        assertEquals(emptyMap(), DashboardJson.decode(json).tiles.single().options)
    }
}
```

- [ ] **Step 3: Run it to verify it fails**

Run: `./gradlew :core:test`
Expected: FAIL (compilation: `Dashboard` does not exist).

- [ ] **Step 4: Implement the model**

```kotlin
// core/src/main/kotlin/dev/wattson/dashboard/Dashboard.kt
package dev.wattson.dashboard

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The declarative dashboard document (design L5): an ordered list of tiles,
 * serializable so dashboards can be stored on-device and exported/imported as
 * JSON for community sharing. Phase 2 only auto-generates it
 * ([DefaultDashboardGenerator]); the editing UI is Phase 6, the model is final
 * from day one.
 */
@Serializable
data class Dashboard(
    val name: String,
    val tiles: List<Tile>,
)

/**
 * One dashboard cell: a tile type from the [TileTypeRegistry] bound to reading
 * keys in the namespaced `"deviceId:readingKey"` space (deviceId, not serial, so
 * exported dashboards carry no account identifiers), plus type-specific options.
 *
 * Option conventions so far:
 * - status tiles: `"valueLabel.<n>"` maps reading value n to a display label.
 */
@Serializable
data class Tile(
    val type: String,
    val boundReadingKeys: List<String>,
    val options: Map<String, String> = emptyMap(),
)

object DashboardJson {
    private val json = Json {
        prettyPrint = true
        // Forward compatibility: dashboards shared by newer versions must still import.
        ignoreUnknownKeys = true
    }

    fun encode(dashboard: Dashboard): String = json.encodeToString(Dashboard.serializer(), dashboard)

    fun decode(text: String): Dashboard = json.decodeFromString(Dashboard.serializer(), text)
}
```

- [ ] **Step 5: Run the tests**

Run: `./gradlew :core:test`
Expected: PASS (3 tests).

- [ ] **Step 6: Commit**

```bash
git add settings.gradle.kts build.gradle.kts core/
git commit -m "Add the :core module with the declarative Dashboard/Tile model"
```

---

### Task 6: Tile-type registry + dashboard validation

**Files:**
- Create: `core/src/main/kotlin/dev/wattson/dashboard/TileTypeRegistry.kt`
- Create: `core/src/test/kotlin/dev/wattson/dashboard/TileTypeRegistryTest.kt`

- [ ] **Step 1: Write the failing test**

```kotlin
// core/src/test/kotlin/dev/wattson/dashboard/TileTypeRegistryTest.kt
package dev.wattson.dashboard

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TileTypeRegistryTest {
    @Test
    fun knowsTheBuiltInTypes() {
        assertEquals("Number", TileTypeRegistry.byId("number")?.displayName)
        assertEquals("Status", TileTypeRegistry.byId("status")?.displayName)
        assertNull(TileTypeRegistry.byId("hologram"))
    }

    @Test
    fun aValidDashboardProducesNoProblems() {
        val dashboard = Dashboard(
            name = "Valid",
            tiles = listOf(Tile("number", listOf("delta-3-plus:battery_soc"))),
        )

        assertTrue(TileTypeRegistry.validate(dashboard).isEmpty())
    }

    @Test
    fun reportsUnknownTileTypes() {
        val dashboard = Dashboard(name = "Bad", tiles = listOf(Tile("hologram", listOf("a:b"))))

        val problems = TileTypeRegistry.validate(dashboard)

        assertEquals(1, problems.size)
        assertTrue("hologram" in problems.single())
    }

    @Test
    fun reportsWrongBindingCounts() {
        val dashboard = Dashboard(name = "Bad", tiles = listOf(Tile("number", emptyList())))

        assertEquals(1, TileTypeRegistry.validate(dashboard).size)
    }
}
```

- [ ] **Step 2: Run it to verify it fails**

Run: `./gradlew :core:test --tests "dev.wattson.dashboard.TileTypeRegistryTest"`
Expected: FAIL (compilation).

- [ ] **Step 3: Implement**

```kotlin
// core/src/main/kotlin/dev/wattson/dashboard/TileTypeRegistry.kt
package dev.wattson.dashboard

/**
 * One renderable tile kind. The descriptor is the platform-neutral half (id,
 * binding arity, display name); the Compose renderer for each id lives in :app's
 * TileRenderers. Contributors adding a visualization add a descriptor here and a
 * renderer there.
 */
data class TileTypeDescriptor(
    val id: String,
    val displayName: String,
    val boundReadingCount: IntRange,
)

/**
 * The registered tile types (design L5 extension registry). Phase 2 ships the
 * two the auto-generated default dashboard needs; gauge/sparkline/charge-flow
 * arrive with the dashboard editor work.
 */
object TileTypeRegistry {
    private val types = listOf(
        TileTypeDescriptor(id = "number", displayName = "Number", boundReadingCount = 1..1),
        TileTypeDescriptor(id = "status", displayName = "Status", boundReadingCount = 1..1),
    )

    fun byId(id: String): TileTypeDescriptor? = types.firstOrNull { it.id == id }

    val all: List<TileTypeDescriptor> get() = types

    /** Human-readable problems that would make [dashboard] unrenderable; empty when valid. */
    fun validate(dashboard: Dashboard): List<String> = dashboard.tiles.flatMap { tile ->
        val descriptor = byId(tile.type)
        when {
            descriptor == null -> listOf("unknown tile type '${tile.type}'")
            tile.boundReadingKeys.size !in descriptor.boundReadingCount -> listOf(
                "tile '${tile.type}' binds ${tile.boundReadingKeys.size} readings, expects ${descriptor.boundReadingCount}",
            )
            else -> emptyList()
        }
    }
}
```

- [ ] **Step 4: Run the tests**

Run: `./gradlew :core:test`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add core/src
git commit -m "Add the tile-type registry with dashboard validation"
```

---

### Task 7: Derived-reading registry + net-power provider

**Files:**
- Create: `core/src/main/kotlin/dev/wattson/dashboard/DerivedReadings.kt`
- Create: `core/src/test/kotlin/dev/wattson/dashboard/DerivedReadingsTest.kt`

- [ ] **Step 1: Write the failing test**

```kotlin
// core/src/test/kotlin/dev/wattson/dashboard/DerivedReadingsTest.kt
package dev.wattson.dashboard

import dev.wattson.handler.Reading
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DerivedReadingsTest {
    @Test
    fun netPowerIsInputMinusOutput() {
        val raw = mapOf(
            "delta-3-plus:input_power" to Reading("input_power", "Input", "W", 250.0),
            "delta-3-plus:output_power" to Reading("output_power", "Output", "W", 80.0),
        )

        val all = DerivedReadingRegistry.applyAll(raw)

        assertEquals(170.0, all.getValue("derived:net_power").value, 0.01)
        assertEquals("W", all.getValue("derived:net_power").unit)
        // The raw readings pass through untouched.
        assertEquals(250.0, all.getValue("delta-3-plus:input_power").value, 0.01)
    }

    @Test
    fun netPowerIsAbsentWhenItsInputsAreMissing() {
        val raw = mapOf(
            "delta-3-plus:input_power" to Reading("input_power", "Input", "W", 250.0),
        )

        assertNull(DerivedReadingRegistry.applyAll(raw)["derived:net_power"])
    }
}
```

- [ ] **Step 2: Run it to verify it fails**

Run: `./gradlew :core:test --tests "dev.wattson.dashboard.DerivedReadingsTest"`
Expected: FAIL (compilation).

- [ ] **Step 3: Implement**

```kotlin
// core/src/main/kotlin/dev/wattson/dashboard/DerivedReadings.kt
package dev.wattson.dashboard

import dev.wattson.handler.Reading

/**
 * Computes new readings from existing ones (design L5 extension registry).
 * Providers receive the flattened `"deviceId:readingKey"` map and return new
 * entries in the `"derived:<key>"` namespace; the UI binds them like any other
 * reading. A provider whose inputs are absent returns an empty map.
 */
interface DerivedReadingProvider {
    val providerId: String

    fun derive(readingsByKey: Map<String, Reading>): Map<String, Reading>
}

/** Net battery flow for the Delta 3: positive = charging, negative = draining. */
class NetPowerProvider : DerivedReadingProvider {
    override val providerId = "net-power"

    override fun derive(readingsByKey: Map<String, Reading>): Map<String, Reading> {
        val inputPower = readingsByKey["delta-3-plus:input_power"] ?: return emptyMap()
        val outputPower = readingsByKey["delta-3-plus:output_power"] ?: return emptyMap()
        return mapOf(
            "derived:net_power" to Reading("net_power", "Net power", "W", inputPower.value - outputPower.value),
        )
    }
}

/** The registered providers; contributors add a provider class and an entry here. */
object DerivedReadingRegistry {
    private val providers: List<DerivedReadingProvider> = listOf(
        NetPowerProvider(),
    )

    /**
     * The input map plus every provider's derived entries. Providers are applied in
     * registration order over the accumulated map, so later providers may build on
     * earlier providers' outputs.
     */
    fun applyAll(readingsByKey: Map<String, Reading>): Map<String, Reading> =
        providers.fold(readingsByKey) { accumulated, provider -> accumulated + provider.derive(accumulated) }
}
```

- [ ] **Step 4: Run the tests**

Run: `./gradlew :core:test`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add core/src
git commit -m "Add the derived-reading registry with a net-power provider"
```

---

### Task 8: Default dashboard generator + reading formatting

**Files:**
- Create: `core/src/main/kotlin/dev/wattson/dashboard/DefaultDashboardGenerator.kt`
- Create: `core/src/main/kotlin/dev/wattson/dashboard/ReadingFormat.kt`
- Create: `core/src/test/kotlin/dev/wattson/dashboard/DefaultDashboardGeneratorTest.kt`
- Create: `core/src/test/kotlin/dev/wattson/dashboard/ReadingFormatTest.kt`

- [ ] **Step 1: Write the failing generator test**

```kotlin
// core/src/test/kotlin/dev/wattson/dashboard/DefaultDashboardGeneratorTest.kt
package dev.wattson.dashboard

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DefaultDashboardGeneratorTest {
    private val allKeys = setOf(
        "delta-3-plus:battery_soc",
        "delta-3-plus:input_power",
        "delta-3-plus:output_power",
        "delta-3-plus:charge_remaining_minutes",
        "delta-3-plus:discharge_remaining_minutes",
        "alternator-charger:charger_mode",
        "alternator-charger:dc_power",
        "alternator-charger:car_battery_voltage",
        "derived:net_power",
    )

    @Test
    fun generatesTheFullDashboardInPriorityOrder() {
        val dashboard = DefaultDashboardGenerator.generate(allKeys)

        assertEquals(
            listOf(
                "delta-3-plus:battery_soc",
                "alternator-charger:charger_mode",
                "derived:net_power",
                "delta-3-plus:input_power",
                "delta-3-plus:output_power",
                "alternator-charger:dc_power",
                "delta-3-plus:charge_remaining_minutes",
                "delta-3-plus:discharge_remaining_minutes",
                "alternator-charger:car_battery_voltage",
            ),
            dashboard.tiles.map { it.boundReadingKeys.single() },
        )
        assertTrue(TileTypeRegistry.validate(dashboard).isEmpty())
    }

    @Test
    fun skipsTilesWhoseReadingsAreAbsent() {
        val deltaOnly = allKeys.filter { it.startsWith("delta-3-plus:") }.toSet()

        val dashboard = DefaultDashboardGenerator.generate(deltaOnly)

        assertTrue(dashboard.tiles.none { tile -> tile.boundReadingKeys.any { it.startsWith("alternator-charger:") } })
        assertTrue(dashboard.tiles.none { tile -> "derived:net_power" in tile.boundReadingKeys })
    }

    @Test
    fun chargerModeBecomesAStatusTileWithAllFourLabels() {
        val tile = DefaultDashboardGenerator.generate(allKeys)
            .tiles.single { "alternator-charger:charger_mode" in it.boundReadingKeys }

        assertEquals("status", tile.type)
        assertEquals("Idle", tile.options["valueLabel.0"])
        assertEquals("Charging", tile.options["valueLabel.1"])
        assertEquals("Battery maintenance", tile.options["valueLabel.2"])
        assertEquals("Reverse charging", tile.options["valueLabel.3"])
    }
}
```

- [ ] **Step 2: Write the failing format test**

```kotlin
// core/src/test/kotlin/dev/wattson/dashboard/ReadingFormatTest.kt
package dev.wattson.dashboard

import kotlin.test.Test
import kotlin.test.assertEquals

class ReadingFormatTest {
    @Test
    fun wholeValuesDropTheDecimals() {
        assertEquals("100", ReadingFormat.value(100.0))
    }

    @Test
    fun fractionalValuesUseADotRegardlessOfDeviceLocale() {
        // The Phase 1 spike showed "98,6" on a Dutch device; Locale.ROOT fixes that.
        assertEquals("98.6", ReadingFormat.value(98.6))
    }

    @Test
    fun minutesRenderAsHoursAndMinutes() {
        assertEquals("45 min", ReadingFormat.minutes(45.0))
        assertEquals("3 h 20 min", ReadingFormat.minutes(200.0))
        assertEquals("99+ h", ReadingFormat.minutes(143999.0)) // the device's "not applicable" sentinel range
    }
}
```

- [ ] **Step 3: Run both to verify they fail**

Run: `./gradlew :core:test --tests "dev.wattson.dashboard.DefaultDashboardGeneratorTest" --tests "dev.wattson.dashboard.ReadingFormatTest"`
Expected: FAIL (compilation).

- [ ] **Step 4: Implement the generator**

```kotlin
// core/src/main/kotlin/dev/wattson/dashboard/DefaultDashboardGenerator.kt
package dev.wattson.dashboard

/**
 * Builds the zero-configuration dashboard from whatever readings are available
 * (design: "v1 ships an auto-generated default dashboard built from whatever
 * devices are connected"). Fixed priority order, headline metrics first; tiles
 * whose readings are absent are skipped, so a Delta-3-only setup still renders.
 */
object DefaultDashboardGenerator {
    private val candidates = listOf(
        numberTile("delta-3-plus:battery_soc"),
        Tile(
            type = "status",
            boundReadingKeys = listOf("alternator-charger:charger_mode"),
            options = mapOf(
                "valueLabel.0" to "Idle",
                "valueLabel.1" to "Charging",
                "valueLabel.2" to "Battery maintenance",
                "valueLabel.3" to "Reverse charging",
            ),
        ),
        numberTile("derived:net_power"),
        numberTile("delta-3-plus:input_power"),
        numberTile("delta-3-plus:output_power"),
        numberTile("alternator-charger:dc_power"),
        numberTile("delta-3-plus:charge_remaining_minutes"),
        numberTile("delta-3-plus:discharge_remaining_minutes"),
        numberTile("alternator-charger:car_battery_voltage"),
    )

    fun generate(availableReadingKeys: Set<String>): Dashboard = Dashboard(
        name = "Default",
        tiles = candidates.filter { tile -> tile.boundReadingKeys.all(availableReadingKeys::contains) },
    )

    private fun numberTile(readingKey: String): Tile = Tile(type = "number", boundReadingKeys = listOf(readingKey))
}
```

- [ ] **Step 5: Implement the formatter**

```kotlin
// core/src/main/kotlin/dev/wattson/dashboard/ReadingFormat.kt
package dev.wattson.dashboard

import java.util.Locale

/**
 * Display formatting for reading values. Locale.ROOT on purpose: the Phase 1
 * spike formatted with the device locale and produced "98,6 %" on a Dutch
 * phone; dashboard values use a decimal point everywhere.
 */
object ReadingFormat {
    /** Above this many minutes the device is reporting "effectively never". */
    private const val MINUTES_CAP = 99 * 60

    fun value(rawValue: Double): String =
        if (rawValue == rawValue.toLong().toDouble()) {
            rawValue.toLong().toString()
        } else {
            String.format(Locale.ROOT, "%.1f", rawValue)
        }

    fun minutes(rawMinutes: Double): String {
        val totalMinutes = rawMinutes.toLong()
        if (totalMinutes >= MINUTES_CAP) return "99+ h"
        val hours = totalMinutes / 60
        val minutesPart = totalMinutes % 60
        return if (hours == 0L) "$minutesPart min" else "$hours h $minutesPart min"
    }
}
```

- [ ] **Step 6: Run the tests**

Run: `./gradlew :core:test`
Expected: PASS.

- [ ] **Step 7: Commit**

```bash
git add core/src
git commit -m "Add the default dashboard generator and locale-safe reading formatting"
```

---

### Task 9: EcoFlow login client (pure logic, injectable HTTP)

Port of `tools/phase0/fetch_user_id.py` (itself ported from ha-ef-ble `login.py`). The HTTP transport is an injected function so every branch is JVM-testable; the real `HttpURLConnection` poster is 20 lines in `:app` (Task 14).

**Files:**
- Create: `core/src/main/kotlin/dev/wattson/login/EcoFlowLoginClient.kt`
- Create: `core/src/test/kotlin/dev/wattson/login/EcoFlowLoginClientTest.kt`

- [ ] **Step 1: Write the failing test**

```kotlin
// core/src/test/kotlin/dev/wattson/login/EcoFlowLoginClientTest.kt
package dev.wattson.login

import java.io.IOException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class EcoFlowLoginClientTest {
    private val successResponse = """{"data":{"user":{"userId":"1234567890123456789"}}}"""

    @Test
    fun theBodyCarriesABase64PasswordAndRoutesEmailVsPhone()  {
        val emailBody = Json.parseToJsonElement(
            EcoFlowLoginClient.buildLoginBody("tim@example.com", "hunter2"),
        ).jsonObject
        val phoneBody = Json.parseToJsonElement(
            EcoFlowLoginClient.buildLoginBody("0612345678", "hunter2"),
        ).jsonObject

        assertEquals("aHVudGVyMg==", emailBody.getValue("password").jsonPrimitive.content)
        assertEquals("tim@example.com", emailBody.getValue("email").jsonPrimitive.content)
        assertEquals("IOT_APP", emailBody.getValue("scene").jsonPrimitive.content)
        assertEquals("0612345678", phoneBody.getValue("phone").jsonPrimitive.content)
        assertTrue("email" !in phoneBody)
    }

    @Test
    fun aSuccessfulLoginReturnsTheUserId() {
        val client = EcoFlowLoginClient { _, _ -> successResponse }

        val result = client.login("tim@example.com", "hunter2")

        assertEquals(LoginResult.Success("1234567890123456789"), result)
    }

    @Test
    fun fallsBackToTheGlobalHostWhenTheEuHostIsUnreachable() {
        val urlsTried = mutableListOf<String>()
        val client = EcoFlowLoginClient { url, _ ->
            urlsTried += url
            if ("api-e." in url) throw IOException("unreachable") else successResponse
        }

        val result = client.login("tim@example.com", "hunter2")

        assertEquals(LoginResult.Success("1234567890123456789"), result)
        assertEquals(
            listOf("https://api-e.ecoflow.com/auth/login", "https://api.ecoflow.com/auth/login"),
            urlsTried,
        )
    }

    @Test
    fun surfacesTheServersMessageOnRejectedCredentials() {
        val client = EcoFlowLoginClient { _, _ -> """{"message":"Password error"}""" }

        val result = client.login("tim@example.com", "wrong")

        assertTrue(result is LoginResult.Failure)
        assertTrue("Password error" in result.reason)
    }

    @Test
    fun survivesNonJsonResponses() {
        val client = EcoFlowLoginClient { _, _ -> "<html>gateway timeout</html>" }

        assertTrue(client.login("tim@example.com", "hunter2") is LoginResult.Failure)
    }
}
```

- [ ] **Step 2: Run it to verify it fails**

Run: `./gradlew :core:test --tests "dev.wattson.login.EcoFlowLoginClientTest"`
Expected: FAIL (compilation).

- [ ] **Step 3: Implement**

```kotlin
// core/src/main/kotlin/dev/wattson/login/EcoFlowLoginClient.kt
package dev.wattson.login

import java.io.IOException
import java.util.Base64
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

sealed interface LoginResult {
    data class Success(val userId: String) : LoginResult

    data class Failure(val reason: String) : LoginResult
}

/**
 * The one-time EcoFlow login that yields the account User ID (the only cloud
 * interaction Wattson ever performs; everything after it is offline BLE).
 * Ported from ha-ef-ble's login flow via tools/phase0/fetch_user_id.py.
 *
 * [postJson] performs one HTTPS POST and returns the response body; it is
 * injected so the protocol logic is JVM-testable and the Android side only
 * supplies a thin HttpURLConnection implementation.
 */
class EcoFlowLoginClient(
    private val postJson: (url: String, body: String) -> String,
) {
    fun login(identifier: String, password: String): LoginResult {
        val body = buildLoginBody(identifier, password)
        var lastFailure: LoginResult.Failure? = null
        for (host in LOGIN_HOSTS) {
            val responseText = try {
                postJson("https://$host/auth/login", body)
            } catch (networkError: IOException) {
                lastFailure = LoginResult.Failure("Could not reach $host: ${networkError.message}")
                continue
            }
            when (val result = parseLoginResponse(responseText)) {
                is LoginResult.Success -> return result
                is LoginResult.Failure -> lastFailure = result
            }
        }
        return lastFailure ?: LoginResult.Failure("No login hosts configured")
    }

    companion object {
        /** EU host first (the account's region); the global host is the fallback. */
        private val LOGIN_HOSTS = listOf("api-e.ecoflow.com", "api.ecoflow.com")

        fun buildLoginBody(identifier: String, password: String): String {
            val encodedPassword = Base64.getEncoder().encodeToString(password.toByteArray(Charsets.UTF_8))
            val body = buildJsonObject {
                put("scene", "IOT_APP")
                put("appVersion", "1.0.0")
                put("password", encodedPassword)
                putJsonObject("oauth") { put("bundleId", "com.ef.EcoFlow") }
                put("userType", "ECOFLOW")
                if ("@" in identifier) put("email", identifier) else put("phone", identifier)
            }
            return body.toString()
        }

        fun parseLoginResponse(responseText: String): LoginResult {
            val root = try {
                Json.parseToJsonElement(responseText).jsonObject
            } catch (parseError: SerializationException) {
                return LoginResult.Failure("Unexpected response from EcoFlow (not JSON)")
            } catch (parseError: IllegalArgumentException) {
                return LoginResult.Failure("Unexpected response from EcoFlow (not JSON)")
            }
            val userId = root["data"]?.jsonObject?.get("user")?.jsonObject
                ?.get("userId")?.jsonPrimitive?.content
            if (userId != null) return LoginResult.Success(userId)
            val serverMessage = root["message"]?.jsonPrimitive?.content
            return LoginResult.Failure(serverMessage ?: "Login response carried no userId")
        }
    }
}
```

- [ ] **Step 4: Run the tests**

Run: `./gradlew :core:test`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add core/src
git commit -m "Add the EcoFlow login client with injectable HTTP transport"
```

---

### Task 10: `DeviceFleetStateStore` + `ReconnectBackoff` (the L4 state core)

The single source of truth both UI surfaces consume (and Android Auto joins in Phase 3). Pure JVM: the Android service feeds it events; Compose collects its `StateFlow`.

**Files:**
- Create: `core/src/main/kotlin/dev/wattson/state/DeviceFleetStateStore.kt`
- Create: `core/src/main/kotlin/dev/wattson/state/ReconnectBackoff.kt`
- Create: `core/src/test/kotlin/dev/wattson/state/DeviceFleetStateStoreTest.kt`
- Create: `core/src/test/kotlin/dev/wattson/state/ReconnectBackoffTest.kt`

- [ ] **Step 1: Write the failing store test**

```kotlin
// core/src/test/kotlin/dev/wattson/state/DeviceFleetStateStoreTest.kt
package dev.wattson.state

import dev.wattson.handler.Reading
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DeviceFleetStateStoreTest {
    private val store = DeviceFleetStateStore()

    private fun discoverBoth() {
        store.onDiscovered(serial = "P351TEST", deviceId = "delta-3-plus", displayName = "Delta 3 Plus")
        store.onDiscovered(serial = "DC01TEST", deviceId = "alternator-charger", displayName = "Alternator Charger")
    }

    @Test
    fun discoveryCreatesADeviceInTheDiscoveredPhase() {
        discoverBoth()

        val device = store.devices.value.getValue("P351TEST")

        assertEquals(ConnectionPhase.DISCOVERED, device.phase)
        assertEquals("Delta 3 Plus", device.displayName)
    }

    @Test
    fun phaseUpdatesKeepTheReadings() {
        discoverBoth()
        store.onReadings("P351TEST", listOf(Reading("battery_soc", "Battery", "%", 98.6)))

        store.onPhase("P351TEST", ConnectionPhase.RECONNECTING, "disconnected (status 8)")

        val device = store.devices.value.getValue("P351TEST")
        assertEquals(ConnectionPhase.RECONNECTING, device.phase)
        assertEquals("disconnected (status 8)", device.statusMessage)
        assertEquals(98.6, device.readings.getValue("battery_soc").value, 0.01)
    }

    @Test
    fun readingsMergeLatestPerKey() {
        discoverBoth()
        store.onReadings("P351TEST", listOf(Reading("battery_soc", "Battery", "%", 98.6)))

        store.onReadings(
            "P351TEST",
            listOf(Reading("battery_soc", "Battery", "%", 98.4), Reading("input_power", "Input", "W", 120.0)),
        )

        val readings = store.devices.value.getValue("P351TEST").readings
        assertEquals(98.4, readings.getValue("battery_soc").value, 0.01)
        assertEquals(120.0, readings.getValue("input_power").value, 0.01)
    }

    @Test
    fun eventsForUnknownSerialsAreIgnored() {
        store.onPhase("GHOST", ConnectionPhase.AUTHENTICATED)
        store.onReadings("GHOST", listOf(Reading("battery_soc", "Battery", "%", 1.0)))

        assertTrue(store.devices.value.isEmpty())
    }

    @Test
    fun flattenNamespacesByDeviceIdAndAppliesDerivedReadings() {
        discoverBoth()
        store.onReadings(
            "P351TEST",
            listOf(Reading("input_power", "Input", "W", 250.0), Reading("output_power", "Output", "W", 80.0)),
        )
        store.onReadings("DC01TEST", listOf(Reading("dc_power", "DC power", "W", 0.0)))

        val flattened = DeviceFleetStateStore.flattenReadings(store.devices.value)

        assertEquals(250.0, flattened.getValue("delta-3-plus:input_power").value, 0.01)
        assertEquals(0.0, flattened.getValue("alternator-charger:dc_power").value, 0.01)
        assertEquals(170.0, flattened.getValue("derived:net_power").value, 0.01)
        assertNull(flattened["battery_soc"]) // never un-namespaced
    }
}
```

- [ ] **Step 2: Write the failing backoff test**

```kotlin
// core/src/test/kotlin/dev/wattson/state/ReconnectBackoffTest.kt
package dev.wattson.state

import kotlin.test.Test
import kotlin.test.assertEquals

class ReconnectBackoffTest {
    @Test
    fun doublesUpToTheCapAndStaysThere() {
        val backoff = ReconnectBackoff()

        val delays = (1..7).map { backoff.nextDelayMillis() }

        assertEquals(listOf(1_000L, 2_000L, 4_000L, 8_000L, 16_000L, 30_000L, 30_000L), delays)
    }

    @Test
    fun resetStartsTheSequenceOver() {
        val backoff = ReconnectBackoff()
        backoff.nextDelayMillis()
        backoff.nextDelayMillis()

        backoff.reset()

        assertEquals(1_000L, backoff.nextDelayMillis())
    }
}
```

- [ ] **Step 3: Run both to verify they fail**

Run: `./gradlew :core:test --tests "dev.wattson.state.*"`
Expected: FAIL (compilation).

- [ ] **Step 4: Implement the store**

```kotlin
// core/src/main/kotlin/dev/wattson/state/DeviceFleetStateStore.kt
package dev.wattson.state

import dev.wattson.dashboard.DerivedReadingRegistry
import dev.wattson.handler.Reading
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class ConnectionPhase {
    DISCOVERED,
    CONNECTING,
    HANDSHAKING,
    AUTHENTICATED,
    RECONNECTING,
    DISCONNECTED,
}

data class DeviceState(
    val serial: String,
    val deviceId: String,
    val displayName: String,
    val phase: ConnectionPhase,
    val statusMessage: String? = null,
    /** Latest value per reading key; heartbeats carry different subsets, so merge. */
    val readings: Map<String, Reading> = emptyMap(),
)

/**
 * L4: the single source of truth for every connected device's state. The
 * foreground service's coordinators write to it from BLE callback threads
 * (all mutation goes through StateFlow.update, which is atomic); the phone,
 * tablet, and (Phase 3) Android Auto surfaces all collect from it, so they
 * can never disagree.
 */
class DeviceFleetStateStore {
    private val devicesFlow = MutableStateFlow<Map<String, DeviceState>>(emptyMap())

    val devices: StateFlow<Map<String, DeviceState>> = devicesFlow.asStateFlow()

    fun onDiscovered(serial: String, deviceId: String, displayName: String) {
        devicesFlow.update { current ->
            if (serial in current) {
                current
            } else {
                current + (serial to DeviceState(serial, deviceId, displayName, ConnectionPhase.DISCOVERED))
            }
        }
    }

    fun onPhase(serial: String, phase: ConnectionPhase, statusMessage: String? = null) {
        devicesFlow.update { current ->
            val device = current[serial] ?: return@update current
            current + (serial to device.copy(phase = phase, statusMessage = statusMessage))
        }
    }

    fun onReadings(serial: String, incoming: List<Reading>) {
        if (incoming.isEmpty()) return
        devicesFlow.update { current ->
            val device = current[serial] ?: return@update current
            current + (serial to device.copy(readings = device.readings + incoming.associateBy { it.key }))
        }
    }

    companion object {
        /**
         * The flattened `"deviceId:readingKey"` map the dashboard binds tiles
         * against, with derived readings applied. Pure so UIs can map the
         * [devices] flow through it without a coroutine scope here.
         */
        fun flattenReadings(devices: Map<String, DeviceState>): Map<String, Reading> {
            val namespaced = devices.values
                .flatMap { device -> device.readings.map { (key, reading) -> "${device.deviceId}:$key" to reading } }
                .toMap()
            return DerivedReadingRegistry.applyAll(namespaced)
        }
    }
}
```

- [ ] **Step 5: Implement the backoff**

```kotlin
// core/src/main/kotlin/dev/wattson/state/ReconnectBackoff.kt
package dev.wattson.state

/**
 * Exponential reconnect backoff: 1s, 2s, 4s, 8s, 16s, then capped at 30s.
 * Reset on a successful authentication. Not thread-safe; each device's
 * coordinator owns one instance and drives it from its own reconnect loop.
 */
class ReconnectBackoff(
    private val initialDelayMillis: Long = 1_000,
    private val maxDelayMillis: Long = 30_000,
) {
    private var attempt = 0

    fun nextDelayMillis(): Long {
        val delayMillis = (initialDelayMillis shl attempt).coerceAtMost(maxDelayMillis)
        if (delayMillis < maxDelayMillis) attempt += 1
        return delayMillis
    }

    fun reset() {
        attempt = 0
    }
}
```

- [ ] **Step 6: Run the tests**

Run: `./gradlew :core:test`
Expected: PASS.

- [ ] **Step 7: Commit**

```bash
git add core/src
git commit -m "Add the device-fleet state store and reconnect backoff"
```

---

### Task 11: `UserIdStore` (Keystore-encrypted persistence) + `WattsonApplication`

Android-bound; no JVM test (Android Keystore does not exist off-device). Verified on-device in Task 17.

**Files:**
- Create: `app/src/main/kotlin/dev/wattson/app/UserIdStore.kt`
- Create: `app/src/main/kotlin/dev/wattson/app/WattsonApplication.kt`
- Modify: `app/build.gradle.kts` (add the `:core` dependency)
- Modify: `app/src/main/AndroidManifest.xml` (register the Application class)

- [ ] **Step 1: Add the `:core` dependency**

In `app/build.gradle.kts` dependencies, below `implementation(project(":protocol"))`:

```kotlin
    implementation(project(":core"))
```

- [ ] **Step 2: Implement `UserIdStore`**

```kotlin
// app/src/main/kotlin/dev/wattson/app/UserIdStore.kt
package dev.wattson.app

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Persists the EcoFlow User ID encrypted at rest (design: secrets live only
 * on-device, encrypted). The AES-256/GCM key lives in the Android Keystore and
 * never leaves secure hardware; SharedPreferences holds only the ciphertext and
 * IV. Jetpack's EncryptedSharedPreferences is deprecated, hence this direct
 * Keystore implementation.
 */
class UserIdStore(context: Context) {
    private val preferences = context.getSharedPreferences("wattson_secrets", Context.MODE_PRIVATE)

    fun save(userId: String) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, keystoreKey())
        val ciphertext = cipher.doFinal(userId.toByteArray(Charsets.UTF_8))
        preferences.edit()
            .putString(KEY_INITIALIZATION_VECTOR, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .putString(KEY_CIPHERTEXT, Base64.encodeToString(ciphertext, Base64.NO_WRAP))
            .apply()
    }

    fun load(): String? {
        val initializationVector = preferences.getString(KEY_INITIALIZATION_VECTOR, null) ?: return null
        val ciphertext = preferences.getString(KEY_CIPHERTEXT, null) ?: return null
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE,
                keystoreKey(),
                GCMParameterSpec(GCM_TAG_BITS, Base64.decode(initializationVector, Base64.NO_WRAP)),
            )
            cipher.doFinal(Base64.decode(ciphertext, Base64.NO_WRAP)).toString(Charsets.UTF_8)
        } catch (decryptionError: java.security.GeneralSecurityException) {
            // The keystore key was rotated/invalidated (e.g. OS restore to a new device);
            // treat it as "not onboarded" so the user logs in again.
            clear()
            null
        }
    }

    fun clear() {
        preferences.edit().remove(KEY_INITIALIZATION_VECTOR).remove(KEY_CIPHERTEXT).apply()
    }

    private fun keystoreKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "wattson-user-id"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val GCM_TAG_BITS = 128
        const val KEY_INITIALIZATION_VECTOR = "user_id_iv"
        const val KEY_CIPHERTEXT = "user_id_ciphertext"
    }
}
```

- [ ] **Step 3: Implement `WattsonApplication` and register it**

```kotlin
// app/src/main/kotlin/dev/wattson/app/WattsonApplication.kt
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
```

In `AndroidManifest.xml`, add to the `<application>` element:

```xml
        android:name=".WattsonApplication"
```

- [ ] **Step 4: Build**

Run: `./gradlew :app:assembleDebug`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 5: Commit**

```bash
git add app/build.gradle.kts app/src/main
git commit -m "Persist the User ID encrypted with an Android Keystore key"
```

---

### Task 12: Manifest permissions + foreground `WattsonService`

**Files:**
- Modify: `app/src/main/AndroidManifest.xml`
- Create: `app/src/main/kotlin/dev/wattson/app/WattsonService.kt`

- [ ] **Step 1: Extend the manifest**

Add the new permissions below the existing Bluetooth ones:

```xml
    <!-- One-time EcoFlow login during onboarding; runtime BLE use is fully offline. -->
    <uses-permission android:name="android.permission.INTERNET" />
    <!-- BLE must outlive the activity (design L4): foreground service, connected-device type. -->
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE_CONNECTED_DEVICE" />
    <!-- API 33+: the foreground-service notification needs runtime opt-in. -->
    <uses-permission android:name="android.permission.POST_NOTIFICATIONS" />
```

Add the service declaration inside `<application>`:

```xml
        <service
            android:name=".WattsonService"
            android:exported="false"
            android:foregroundServiceType="connectedDevice" />
```

- [ ] **Step 2: Implement the service**

```kotlin
// app/src/main/kotlin/dev/wattson/app/WattsonService.kt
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
import dev.wattson.state.DeviceFleetStateStore
import dev.wattson.state.DeviceState
import kotlinx.coroutines.launch

/**
 * L4 foreground service: owns the BLE fleet so connections survive the activity
 * being backgrounded (driving with the screen off is the whole point). The
 * notification doubles as the at-a-glance status line.
 */
class WattsonService : LifecycleService() {
    private var fleetCoordinator: FleetCoordinator? = null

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
            fleetCoordinator = FleetCoordinator(this, userId, application.stateStore, lifecycleScope).also { it.start() }
            lifecycleScope.launch {
                application.stateStore.devices.collect { devices ->
                    notificationManager().notify(NOTIFICATION_ID, buildNotification(summarize(devices)))
                }
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        fleetCoordinator?.stop()
        fleetCoordinator = null
        super.onDestroy()
    }

    private fun summarize(devices: Map<String, DeviceState>): String {
        if (devices.isEmpty()) return "Scanning for EcoFlow devices"
        return devices.values.joinToString(" · ") { device ->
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
```

Note: this task does not compile until `FleetCoordinator` exists, so Tasks 12 and 13 land as ONE commit; treat the build/commit steps at the end of Task 13 as covering both. Implementers running task-by-task: do Task 12 and Task 13 back-to-back before building.

---

### Task 13: `DeviceCoordinator` + `FleetCoordinator`; retire the spike ViewModel

The integration heart: scan -> registry match -> per-device connect/handshake/decode/reconnect, all reporting into the state store. Replaces `WattsonViewModel`. A temporary text-only `FleetStatusScreen` keeps the app usable on-device until the designed dashboard lands in Task 15.

> **Implementation note (post-review):** the shipped code diverges from the listings below in one
> deliberate way. Code review found a check-then-act race in `scheduleReconnect` reachable from BLE
> binder threads, so all coordinator state is now main-thread-confined: every BLE callback and scan
> result hops through `scope.launch` before touching state, the `@Volatile` annotations are gone, and
> `FleetCoordinator` uses a plain `LinkedHashMap` plus a `stopped` flag instead of `ConcurrentHashMap`
> with `computeIfAbsent`. See commits 0b4f0d5 and 65f2776 for the authoritative shape.

**Files:**
- Create: `app/src/main/kotlin/dev/wattson/app/DeviceCoordinator.kt`
- Create: `app/src/main/kotlin/dev/wattson/app/FleetCoordinator.kt`
- Modify: `app/src/main/kotlin/dev/wattson/app/MainActivity.kt`
- Delete: `app/src/main/kotlin/dev/wattson/app/WattsonViewModel.kt`

- [ ] **Step 1: Implement `DeviceCoordinator`**

```kotlin
// app/src/main/kotlin/dev/wattson/app/DeviceCoordinator.kt
package dev.wattson.app

import android.bluetooth.BluetoothDevice
import android.content.Context
import android.util.Log
import dev.wattson.handler.DeviceHandler
import dev.wattson.protocol.Handshake
import dev.wattson.protocol.HandshakeResult
import dev.wattson.protocol.Packet
import dev.wattson.protocol.Session
import dev.wattson.protocol.TimeSync
import dev.wattson.state.ConnectionPhase
import dev.wattson.state.DeviceFleetStateStore
import dev.wattson.state.ReconnectBackoff
import java.security.GeneralSecurityException
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Owns one EcoFlow device for the service's lifetime: connect, run the
 * [Handshake], stream heartbeats through this device's [DeviceHandler], answer
 * time requests, and reconnect with backoff when the link drops. All state goes
 * through the [DeviceFleetStateStore]; this class holds no UI-visible state.
 *
 * BLE callbacks arrive on binder threads; the volatile session/handshake
 * references follow the same pattern the Phase 1 spike proved on-device.
 */
class DeviceCoordinator(
    private val context: Context,
    private val device: BluetoothDevice,
    private val serial: String,
    private val handler: DeviceHandler,
    private val userId: String,
    private val stateStore: DeviceFleetStateStore,
    private val scope: CoroutineScope,
) {
    @Volatile private var handshake: Handshake? = null
    @Volatile private var session: Session? = null
    @Volatile private var connection: BleConnection? = null
    @Volatile private var stopped = false
    private val backoff = ReconnectBackoff()
    private var reconnectJob: Job? = null

    fun start() {
        connect(ConnectionPhase.CONNECTING)
    }

    fun stop() {
        stopped = true
        reconnectJob?.cancel()
        connection?.close()
        connection = null
        session = null
        handshake = null
        stateStore.onPhase(serial, ConnectionPhase.DISCONNECTED, "stopped")
    }

    private fun connect(reportedPhase: ConnectionPhase) {
        stateStore.onPhase(serial, reportedPhase)
        session = null
        handshake = Handshake(userId, serial)
        connection = BleConnection(
            context = context,
            device = device,
            onReady = ::onTransportReady,
            onNotify = ::onNotify,
            onClosed = ::onClosed,
        ).also { it.connect() }
    }

    private fun onTransportReady() {
        val activeHandshake = handshake ?: return
        stateStore.onPhase(serial, ConnectionPhase.HANDSHAKING)
        writeOrReconnect(activeHandshake.start())
    }

    private fun onNotify(bytes: ByteArray) {
        val activeSession = session
        if (activeSession != null) {
            // A corrupted frame must not kill the link: drop it and keep streaming.
            val frames = try {
                activeSession.receiveRaw(bytes)
            } catch (decryptError: GeneralSecurityException) {
                Log.w(TAG, "$serial: dropping undecryptable frame: ${decryptError.message}")
                return
            }
            processFrames(frames)
            return
        }

        when (val result = handshake?.onReceive(bytes)) {
            is HandshakeResult.Send -> writeOrReconnect(result.frame)
            is HandshakeResult.Authenticated -> {
                session = result.session
                backoff.reset()
                stateStore.onPhase(serial, ConnectionPhase.AUTHENTICATED)
                // Heartbeats can arrive bundled with the auth reply; don't drop them.
                processFrames(result.pendingFrames)
            }
            is HandshakeResult.Failed -> {
                stateStore.onPhase(serial, ConnectionPhase.RECONNECTING, "handshake failed: ${result.reason}")
                connection?.close()
                scheduleReconnect()
            }
            HandshakeResult.NeedMoreData, null -> Unit
        }
    }

    private fun processFrames(frames: List<ByteArray>) {
        if (frames.isEmpty()) return
        stateStore.onReadings(serial, frames.flatMap(handler::parse))
        // The device may ask the host for the time after auth (the Alternator does);
        // ha-ef-ble answers with three time packets, so we do too. Detection reads
        // routing fields only, so the XOR-masked-payload quirk doesn't matter here.
        if (frames.mapNotNull { Packet.fromBytes(it) }.any(TimeSync::isTimeRequest)) {
            replyWithTime()
        }
    }

    private fun replyWithTime() {
        val activeSession = session ?: return
        val now = Instant.now()
        val timezoneOffsetHours = ZoneId.systemDefault().rules.getOffset(now).totalSeconds / 3600.0
        TimeSync.replyPackets(now.epochSecond, timezoneOffsetHours).forEach { packet ->
            if (connection?.write(activeSession.encrypt(packet)) != true) {
                Log.w(TAG, "$serial: time-sync write failed")
            }
        }
    }

    private fun writeOrReconnect(frame: ByteArray) {
        if (connection?.write(frame) != true) {
            stateStore.onPhase(serial, ConnectionPhase.RECONNECTING, "BLE write failed")
            connection?.close()
            scheduleReconnect()
        }
    }

    private fun onClosed(reason: String) {
        // Release the GATT client even on device-initiated disconnects, or it leaks across retries.
        connection?.close()
        connection = null
        session = null
        if (stopped) return
        stateStore.onPhase(serial, ConnectionPhase.RECONNECTING, reason)
        scheduleReconnect()
    }

    private fun scheduleReconnect() {
        if (stopped || reconnectJob?.isActive == true) return
        reconnectJob = scope.launch {
            delay(backoff.nextDelayMillis())
            if (!stopped) connect(ConnectionPhase.RECONNECTING)
        }
    }

    private companion object {
        const val TAG = "DeviceCoordinator"
    }
}
```

- [ ] **Step 2: Implement `FleetCoordinator`**

```kotlin
// app/src/main/kotlin/dev/wattson/app/FleetCoordinator.kt
package dev.wattson.app

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import dev.wattson.handler.DeviceHandlerRegistry
import dev.wattson.state.DeviceFleetStateStore
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope

/**
 * Scans for EcoFlow advertisements and spins up one [DeviceCoordinator] per
 * recognized device. The scan stays on (low power) for the service's lifetime:
 * recognized serials are deduped, and per-device reconnects go straight to the
 * retained BluetoothDevice rather than back through the scanner.
 *
 * Permission note: BLUETOOTH_SCAN/CONNECT are granted during onboarding, before
 * the service (and therefore this class) ever starts.
 */
@SuppressLint("MissingPermission")
class FleetCoordinator(
    private val context: Context,
    private val userId: String,
    private val stateStore: DeviceFleetStateStore,
    private val scope: CoroutineScope,
) {
    private val bluetoothManager = context.getSystemService(BluetoothManager::class.java)
    private val coordinatorsBySerial = ConcurrentHashMap<String, DeviceCoordinator>()

    fun start() {
        val scanner = bluetoothManager?.adapter?.bluetoothLeScanner ?: return
        val filter = ScanFilter.Builder()
            .setManufacturerData(BleUuids.MANUFACTURER_ID, ByteArray(0))
            .build()
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_POWER)
            .build()
        scanner.startScan(listOf(filter), settings, scanCallback)
    }

    fun stop() {
        bluetoothManager?.adapter?.bluetoothLeScanner?.stopScan(scanCallback)
        coordinatorsBySerial.values.forEach { it.stop() }
        coordinatorsBySerial.clear()
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val manufacturerData = result.scanRecord?.getManufacturerSpecificData(BleUuids.MANUFACTURER_ID) ?: return
            val serial = parseSerial(manufacturerData) ?: return
            val handler = DeviceHandlerRegistry.handlerFor(serial) ?: return
            coordinatorsBySerial.computeIfAbsent(serial) {
                stateStore.onDiscovered(serial, handler.deviceId, handler.displayName)
                DeviceCoordinator(context, result.device, serial, handler, userId, stateStore, scope)
                    .also { it.start() }
            }
        }
    }

    private fun parseSerial(manufacturerData: ByteArray): String? {
        // Layout (rabits/ef-ble-reverse): one leading byte, then the 16-byte ASCII serial.
        if (manufacturerData.size < 17) return null
        return manufacturerData.copyOfRange(1, 17).toString(Charsets.US_ASCII).trim(' ')
    }
}
```

- [ ] **Step 3: Replace the spike screen with a temporary fleet status screen**

Delete `WattsonViewModel.kt`. Rewrite `MainActivity.kt` (the `FleetStatusScreen` here is a placeholder Task 15 replaces with the designed dashboard; the inline User ID entry is a placeholder Task 14 replaces with onboarding):

```kotlin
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
import dev.wattson.state.DeviceFleetStateStore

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
```

- [ ] **Step 4: Build and run all tests**

Run: `./gradlew :protocol:test :core:test :app:assembleDebug`
Expected: all PASS, BUILD SUCCESSFUL.

- [ ] **Step 5: Commit (covers Tasks 12+13)**

```bash
git add app/src
git commit -m "Foreground service with per-device BLE coordinators for both devices"
```

- [ ] **Step 6: On-device smoke test (needs Tim + hardware)**

Sideload `app/build/outputs/apk/debug/app-debug.apk`. Verify: both devices reach AUTHENTICATED with live readings; readings keep updating with the app backgrounded (notification shows status); turning a device off flips it to RECONNECTING and back to connected when it returns. This is the Task 13 exit criterion; flag any failure before continuing.

---

### Task 14: Onboarding/login screens (DESIGN GATE)

**GATE: confirm the returned onboarding design from Task 1 exists before starting. If it does not, STOP and ask Tim.**

**Files:**
- Create: `app/src/main/kotlin/dev/wattson/app/HttpJsonPoster.kt`
- Create: `app/src/main/kotlin/dev/wattson/app/OnboardingScreen.kt`
- Modify: `app/src/main/kotlin/dev/wattson/app/MainActivity.kt`

- [ ] **Step 1: Implement the HTTP poster**

```kotlin
// app/src/main/kotlin/dev/wattson/app/HttpJsonPoster.kt
package dev.wattson.app

import java.net.HttpURLConnection
import java.net.URL

/**
 * The one HTTPS POST in the app (EcoFlowLoginClient's injected transport).
 * HttpURLConnection on purpose: one call does not justify an HTTP client
 * dependency. Reads the error stream too, since EcoFlow returns its failure
 * JSON ("Password error") with non-2xx status codes.
 */
object HttpJsonPoster {
    fun post(url: String, body: String): String {
        val connection = URL(url).openConnection() as HttpURLConnection
        return try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 15_000
            connection.readTimeout = 15_000
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setRequestProperty("Accept", "application/json")
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val stream = if (connection.responseCode in 200..299) connection.inputStream else connection.errorStream
            stream.use { it.readBytes().toString(Charsets.UTF_8) }
        } finally {
            connection.disconnect()
        }
    }
}
```

- [ ] **Step 2: Implement the onboarding screen against the returned design**

Functional requirements (visuals come from the design):

```kotlin
// app/src/main/kotlin/dev/wattson/app/OnboardingScreen.kt
package dev.wattson.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import dev.wattson.login.EcoFlowLoginClient
import dev.wattson.login.LoginResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * One-time EcoFlow login (design §Auth and setup). On success the User ID is
 * stored encrypted and [onOnboarded] fires; everything afterwards is offline.
 * The manual-entry fallback covers a changed/broken login API: the User ID
 * itself is enough, however the user obtained it.
 */
@Composable
fun OnboardingScreen(userIdStore: UserIdStore, onOnboarded: () -> Unit) {
    val scope = rememberCoroutineScope()
    var identifier by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var manualUserId by remember { mutableStateOf("") }
    var manualEntryShown by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    fun completeWith(userId: String) {
        userIdStore.save(userId.trim())
        onOnboarded()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Wattson", style = MaterialTheme.typography.headlineMedium)
        Text(
            "Log in with your EcoFlow account once to fetch your User ID. " +
                "After this, Wattson talks to your devices directly over Bluetooth; no internet needed.",
            style = MaterialTheme.typography.bodyMedium,
        )

        if (!manualEntryShown) {
            OutlinedTextField(
                value = identifier,
                onValueChange = { identifier = it },
                label = { Text("EcoFlow email or phone") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text("Password") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                onClick = {
                    busy = true
                    errorMessage = null
                    scope.launch {
                        val result = withContext(Dispatchers.IO) {
                            EcoFlowLoginClient(HttpJsonPoster::post).login(identifier.trim(), password)
                        }
                        busy = false
                        when (result) {
                            is LoginResult.Success -> completeWith(result.userId)
                            is LoginResult.Failure -> errorMessage = result.reason
                        }
                    }
                },
                enabled = !busy && identifier.isNotBlank() && password.isNotBlank(),
            ) {
                Text("Log in")
            }
            TextButton(onClick = { manualEntryShown = true }) {
                Text("I already know my User ID")
            }
        } else {
            OutlinedTextField(
                value = manualUserId,
                onValueChange = { manualUserId = it },
                label = { Text("EcoFlow User ID") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                onClick = { completeWith(manualUserId) },
                enabled = manualUserId.isNotBlank(),
            ) {
                Text("Save")
            }
            TextButton(onClick = { manualEntryShown = false }) {
                Text("Back to login")
            }
        }

        if (busy) CircularProgressIndicator()
        errorMessage?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
}
```

Restyle the above to the returned design (spacing, typography, imagery, dark theme). Keep the behavior identical.

- [ ] **Step 3: Route onboarding in `MainActivity`**

Replace the `setContent` body: when `userIdStore.load() == null` show `OnboardingScreen`, else the fleet screen; after onboarding, request the runtime permissions (BLUETOOTH_SCAN, BLUETOOTH_CONNECT, POST_NOTIFICATIONS) and call `WattsonService.start(context)`. The permission-request launcher moves from the fleet screen to this routing level, and the temporary User ID field on the fleet screen goes away (the store is the single source now):

```kotlin
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val application = application as WattsonApplication
        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    var onboarded by remember { mutableStateOf(application.userIdStore.load() != null) }
                    if (onboarded) {
                        StartServiceWithPermissions()
                        FleetStatusScreen(application)
                    } else {
                        OnboardingScreen(application.userIdStore) { onboarded = true }
                    }
                }
            }
        }
    }
}

/** Requests the runtime permissions once, then starts the foreground service. */
@Composable
private fun StartServiceWithPermissions() {
    val context = LocalContext.current
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        if (grants.values.all { it }) WattsonService.start(context)
    }
    LaunchedEffect(Unit) {
        val alreadyGranted = REQUIRED_PERMISSIONS.all {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }
        if (alreadyGranted) WattsonService.start(context) else permissionLauncher.launch(REQUIRED_PERMISSIONS)
    }
}
```

(Add the `LaunchedEffect` import; `FleetStatusScreen` loses its own permission/User ID handling and just renders the fleet.)

- [ ] **Step 4: Build**

Run: `./gradlew :app:assembleDebug`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 5: Commit**

```bash
git add app/src
git commit -m "Onboarding: EcoFlow login with encrypted User ID storage and manual fallback"
```

---

### Task 15: Phone dashboard (DESIGN GATE)

**GATE: confirm the returned phone-dashboard design from Task 1 exists before starting. If it does not, STOP and ask Tim.**

**Files:**
- Create: `app/src/main/kotlin/dev/wattson/app/TileRenderers.kt`
- Create: `app/src/main/kotlin/dev/wattson/app/DashboardScreen.kt`
- Modify: `app/src/main/kotlin/dev/wattson/app/MainActivity.kt` (swap `FleetStatusScreen` for `DashboardScreen`, delete the temporary screen)

- [ ] **Step 1: Implement the tile renderers**

```kotlin
// app/src/main/kotlin/dev/wattson/app/TileRenderers.kt
package dev.wattson.app

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.wattson.dashboard.ReadingFormat
import dev.wattson.dashboard.Tile
import dev.wattson.handler.Reading

/**
 * The Compose half of the tile-type registry: one renderer per descriptor id in
 * :core's TileTypeRegistry. Contributors adding a tile type add a descriptor
 * there and a renderer branch here.
 */
@Composable
fun RenderTile(tile: Tile, readingsByKey: Map<String, Reading>) {
    val reading = tile.boundReadingKeys.firstNotNullOfOrNull(readingsByKey::get) ?: return
    when (tile.type) {
        "number" -> NumberTile(reading)
        "status" -> StatusTile(tile, reading)
        // Unknown types render nothing rather than crash: an imported dashboard
        // from a newer Wattson must degrade gracefully.
    }
}

@Composable
private fun NumberTile(reading: Reading) {
    TileCard(label = reading.label) {
        val rendered = if (reading.unit == "min") {
            ReadingFormat.minutes(reading.value)
        } else {
            "${ReadingFormat.value(reading.value)} ${reading.unit}".trim()
        }
        Text(rendered, style = MaterialTheme.typography.headlineMedium)
    }
}

@Composable
private fun StatusTile(tile: Tile, reading: Reading) {
    TileCard(label = reading.label) {
        val label = tile.options["valueLabel.${reading.value.toInt()}"] ?: ReadingFormat.value(reading.value)
        Text(label, style = MaterialTheme.typography.headlineMedium)
    }
}

@Composable
private fun TileCard(label: String, content: @Composable () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium)
            content()
        }
    }
}
```

- [ ] **Step 2: Implement the dashboard screen**

```kotlin
// app/src/main/kotlin/dev/wattson/app/DashboardScreen.kt
package dev.wattson.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.wattson.dashboard.DefaultDashboardGenerator
import dev.wattson.state.ConnectionPhase
import dev.wattson.state.DeviceFleetStateStore
import dev.wattson.state.DeviceState

/**
 * The data-driven dashboard (design L5): tiles come from the declarative
 * Dashboard document (Phase 2: always the auto-generated default) bound to the
 * flattened readings map. No reading-specific layout code here; new devices and
 * derived metrics appear by emitting readings.
 */
@Composable
fun DashboardScreen(stateStore: DeviceFleetStateStore) {
    val devices by stateStore.devices.collectAsState()
    val readingsByKey = remember(devices) { DeviceFleetStateStore.flattenReadings(devices) }
    val dashboard = remember(readingsByKey.keys) { DefaultDashboardGenerator.generate(readingsByKey.keys) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        devices.values.forEach { device -> DeviceStatusRow(device) }
        if (devices.isEmpty()) {
            Text("Scanning for EcoFlow devices...", style = MaterialTheme.typography.bodyLarge)
        }

        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 160.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(dashboard.tiles) { tile -> RenderTile(tile, readingsByKey) }
        }
    }
}

@Composable
private fun DeviceStatusRow(device: DeviceState) {
    val statusText = when (device.phase) {
        ConnectionPhase.AUTHENTICATED -> "connected"
        ConnectionPhase.RECONNECTING ->
            // The one-connection constraint, surfaced rather than worked around
            // (design §Constraints): the official app or another Wattson host
            // holding the link is the most common reason we cannot get in.
            "reconnecting (another app or device may be holding its Bluetooth connection)"
        ConnectionPhase.DISCONNECTED -> "disconnected"
        else -> "connecting"
    }
    Text("${device.displayName}: $statusText", style = MaterialTheme.typography.bodyMedium)
}
```

Restyle both files to the returned design (hero battery tile sizing, colors, typography, dark theme, exact status presentation). Keep the data flow identical.

- [ ] **Step 3: Swap it in and delete the temporary screen**

In `MainActivity`, replace `FleetStatusScreen(application)` with `DashboardScreen(application.stateStore)` and delete the `FleetStatusScreen` composable (the temporary screen from Task 13 is now dead code; remove it entirely, including now-unused imports).

- [ ] **Step 4: Build**

Run: `./gradlew :app:assembleDebug`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 5: Commit**

```bash
git add app/src
git commit -m "Dashboard: registry-rendered tiles over the default dashboard"
```

---

### Task 16: Tablet layout (DESIGN GATE)

**GATE: confirm the returned tablet design from Task 1 exists before starting. If it does not, STOP and ask Tim.**

**Files:**
- Modify: `app/build.gradle.kts`
- Modify: `app/src/main/kotlin/dev/wattson/app/DashboardScreen.kt`

- [ ] **Step 1: Add the window-size-class dependency**

In `app/build.gradle.kts` dependencies (inside the Compose BOM section):

```kotlin
    implementation("androidx.compose.material3:material3-window-size-class")
```

- [ ] **Step 2: Apply the tablet design**

`GridCells.Adaptive` already reflows; what the tablet design dictates beyond that (larger type ramp for at-a-distance reading, wider tile minimum, multi-pane arrangement) keys off the window width class. Baseline mechanism, adjust values to the design:

```kotlin
// In DashboardScreen: compute a size class and scale the grid.
val windowSizeClass = calculateWindowSizeClass(activity)
val expanded = windowSizeClass.widthSizeClass == WindowWidthSizeClass.Expanded
val tileMinimumWidth = if (expanded) 240.dp else 160.dp
```

`calculateWindowSizeClass` needs the Activity; pass it from `MainActivity` (`calculateWindowSizeClass(this)`) into `DashboardScreen` as a parameter rather than reaching for the context. Apply the design's tablet-specific typography/spacing inside the tiles via a boolean or a small `TileSizing` value passed to `RenderTile`.

- [ ] **Step 3: Build and verify on the tablet**

Run: `./gradlew :app:assembleDebug`
Expected: BUILD SUCCESSFUL. Sideload on the Tab S11 Ultra; verify the expanded layout matches the design in landscape.

- [ ] **Step 4: Commit**

```bash
git add app/build.gradle.kts app/src
git commit -m "Tablet layout: expanded window size class scales the dashboard"
```

---

### Task 17: Full on-device verification, docs, cleanup

**Files:**
- Create: `docs/design/phase-2-progress.md`
- Modify: `README.md` (status section)
- Modify: `CLAUDE.md` (build/test section: add `:core`)

- [ ] **Step 1: Run the complete JVM suite and build**

Run: `./gradlew :protocol:test :core:test :app:assembleDebug`
Expected: everything green. Record the test counts for the progress doc.

- [ ] **Step 2: Diff hygiene pass**

Per the don't-accumulate-band-aids rule, scan `git log --stat main..HEAD` and the full diff for: dead code from replaced approaches (the spike ViewModel and `FleetStatusScreen` must be gone), leftover TODOs, defensive code whose upstream got fixed. Fix anything found.

- [ ] **Step 3: On-device verification checklist (needs Tim + hardware)**

Sideload the APK on the phone and run through, in order:

1. Fresh install -> onboarding shows. Log in with real EcoFlow credentials -> dashboard appears. (Also exercise the manual-User-ID path once via clear-data.)
2. Both devices discovered and AUTHENTICATED; all default tiles fill in: battery % (no comma decimals), charger status label, net/input/output/DC watts, time-to-full and time-to-empty as "N h M min", car battery voltage.
3. Background the app for 10+ minutes; readings still current on return; notification shows live status.
4. Power-cycle the Delta 3 -> RECONNECTING with backoff -> reconnects by itself.
5. Open the official EcoFlow app while Wattson holds the Delta 3 link -> official app cannot connect (expected); stop Wattson via the notification -> official app can connect; restart Wattson -> it reconnects after the official app releases the device. The dashboard's reconnect hint matches reality.
6. Same APK on the Tab S11 Ultra: expanded layout per the tablet design.

- [ ] **Step 4: Write `docs/design/phase-2-progress.md`**

Same shape as `phase-1-progress.md`: what is done and verified (per layer), test counts, on-device findings (especially: did the Alternator need the TimeSync replies; check whether heartbeats stalled before the reply was sent), shortcuts taken, and a "Next: Phase 3" section pointing at the Android Auto surface reading the same `DeviceFleetStateStore`.

- [ ] **Step 5: Update README status + CLAUDE.md build docs**

README: Phase 2 complete (phone/tablet v1 read-only, both devices). CLAUDE.md: add `:core` to the build/test section (`./gradlew :core:test`), note the spike's runtime-User-ID flow is gone (onboarding/login + encrypted storage now), and remove the "no foreground service yet" caveat.

- [ ] **Step 6: Final commit**

```bash
git add docs/design/phase-2-progress.md README.md CLAUDE.md
git commit -m "Phase 2 complete: progress notes and refreshed status docs"
```

---

## Execution notes

- Tasks 2-10 are independent of the UI designs and of each other in this order; 3 depends on 2, 6/7/8 depend on 5, 10 depends on 7. Tasks 12+13 form one build/commit unit. 14-16 are design-gated.
- Independent tasks suitable for parallel dispatch (superpowers:parallel-subagent-implementation): {3, 4} after 2; {6, 7, 9} after 5; 8 after 6+7.
- On-device steps (13.6, 16.3, 17.3) need Tim and the real hardware; batch them to minimize round-trips, but do not skip them: "tests pass" on the JVM is not the exit criterion, live readings on screen are.
