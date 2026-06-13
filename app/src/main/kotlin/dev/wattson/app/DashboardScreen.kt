package dev.wattson.app

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.wattson.dashboard.ChargerMode
import dev.wattson.dashboard.DefaultDashboardGenerator
import dev.wattson.dashboard.PowerFlow
import dev.wattson.dashboard.PowerFlowClassifier
import dev.wattson.dashboard.ReadingFormat
import dev.wattson.dashboard.Staleness
import dev.wattson.dashboard.Tile
import dev.wattson.handler.Reading
import dev.wattson.state.ConnectionPhase
import dev.wattson.state.DeviceFleetStateStore
import dev.wattson.state.DeviceState

// Reading keys that drive span-2 layout decisions.
private const val KEY_BATTERY_SOC = "delta-3-plus:battery_soc"
private const val KEY_NET_POWER = "derived:net_power"
private const val KEY_CHARGE_REMAINING = "delta-3-plus:charge_remaining_minutes"
private const val KEY_DISCHARGE_REMAINING = "delta-3-plus:discharge_remaining_minutes"
private const val KEY_ALTERNATOR_MODE = "alternator-charger:charger_mode"

// One shared radius for every dashboard tile (hero included), per the design.
private val dashboardTileShape = RoundedCornerShape(18.dp)

/**
 * Main dashboard screen. Collects the fleet state, derives the flat reading
 * map and the declarative tile list, and renders the full chrome:
 *   - App top bar (wordmark)
 *   - Connection rail (one chip per device)
 *   - Optional reconnect warning note
 *   - Tile grid, or a scanning state when the fleet is empty
 */
@Composable
fun DashboardScreen(stateStore: DeviceFleetStateStore, expanded: Boolean = false) {
    val colors = LocalWattsonColors.current
    val devices by stateStore.devices.collectAsState()

    // One-second clock so the staleness age on the phone hero climbs live while a
    // reading is frozen. Driven independently of reading updates: the whole point
    // is to advance even when no new reading arrives.
    val nowMillis by produceState(initialValue = System.currentTimeMillis()) {
        while (true) {
            value = System.currentTimeMillis()
            kotlinx.coroutines.delay(1_000L)
        }
    }

    val flatReadings = remember(devices) { DeviceFleetStateStore.flattenReadings(devices) }
    // Keyed on the key SET on purpose: the tile list only changes when a reading
    // appears or disappears, not on every per-second value tick.
    val dashboard = remember(flatReadings.keys) {
        DefaultDashboardGenerator.generate(flatReadings.keys)
    }

    val anyReconnecting = devices.values.any { it.phase == ConnectionPhase.RECONNECTING }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background),
    ) {
        DashboardTopBar()
        ConnectionRail(devices = devices.values.toList())

        if (anyReconnecting) {
            ReconnectNote()
        }

        if (devices.isEmpty()) {
            ScanningState()
        } else if (expanded) {
            ExpandedTileCanvas(
                tiles = dashboard.tiles,
                flatReadings = flatReadings,
                devices = devices,
            )
        } else {
            TileGrid(
                tiles = dashboard.tiles,
                flatReadings = flatReadings,
                devices = devices,
                nowMillis = nowMillis,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// App top bar
// ---------------------------------------------------------------------------

@Composable
private fun DashboardTopBar() {
    val colors = LocalWattsonColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // "W" mark: gradient square with rounded corners
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(
                    Brush.linearGradient(
                        colors = listOf(colors.accent, colors.markGradientEnd),
                    ),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "W",
                style = TextStyle(
                    fontFamily = WattsonMono,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    color = colors.accentInk,
                ),
            )
        }

        Spacer(modifier = Modifier.width(8.dp))

        Text(
            text = "Wattson",
            style = TextStyle(
                fontFamily = FontFamily.Default,
                fontWeight = FontWeight.SemiBold,
                fontSize = 17.sp,
                letterSpacing = (-0.01).sp,
                color = colors.foregroundStrong,
            ),
        )
    }
}

// ---------------------------------------------------------------------------
// Connection rail
// ---------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConnectionRail(devices: List<DeviceState>) {
    // FlowRow, not Row: on narrower screens the two chips do not fit side by
    // side, and a Row squeezed them until the state text wrapped letter by letter.
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        devices.forEach { device ->
            DeviceChip(device)
        }
    }
}

@Composable
private fun DeviceChip(device: DeviceState) {
    val colors = LocalWattsonColors.current

    val dotColor = when (device.phase) {
        ConnectionPhase.AUTHENTICATED -> colors.positive
        ConnectionPhase.RECONNECTING -> colors.warning
        ConnectionPhase.CONNECTING, ConnectionPhase.HANDSHAKING, ConnectionPhase.DISCOVERED -> colors.accent
        ConnectionPhase.DISCONNECTED -> colors.subtle
    }

    val stateText = when (device.phase) {
        ConnectionPhase.AUTHENTICATED -> "Connected"
        ConnectionPhase.RECONNECTING -> "Reconnecting"
        ConnectionPhase.CONNECTING -> "Connecting"
        ConnectionPhase.HANDSHAKING -> "Handshaking"
        ConnectionPhase.DISCOVERED -> "Discovered"
        ConnectionPhase.DISCONNECTED -> "Disconnected"
    }

    val stateTextColor = when (device.phase) {
        ConnectionPhase.AUTHENTICATED -> colors.positive
        ConnectionPhase.RECONNECTING -> colors.warning
        ConnectionPhase.CONNECTING, ConnectionPhase.HANDSHAKING, ConnectionPhase.DISCOVERED -> colors.accent
        ConnectionPhase.DISCONNECTED -> colors.muted
    }

    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(colors.surface2)
            .border(1.dp, colors.border, RoundedCornerShape(999.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier.size(14.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (device.phase != ConnectionPhase.DISCONNECTED) {
                // The design gives every active-state dot a soft glow ring.
                Box(
                    modifier = Modifier
                        .size(14.dp)
                        .clip(CircleShape)
                        .background(dotColor.copy(alpha = 0.18f)),
                )
            }
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
        }

        Text(
            text = device.displayName,
            maxLines = 1,
            softWrap = false,
            style = TextStyle(
                fontFamily = FontFamily.Default,
                fontWeight = FontWeight.Medium,
                fontSize = 12.sp,
                color = colors.foreground,
            ),
        )

        Text(
            text = stateText.uppercase(),
            maxLines = 1,
            softWrap = false,
            style = TextStyle(
                fontFamily = WattsonMono,
                fontWeight = FontWeight.Normal,
                fontSize = 10.sp,
                letterSpacing = 1.4.sp,
                color = stateTextColor,
            ),
        )
    }
}

// ---------------------------------------------------------------------------
// Reconnect note (frame 03)
// ---------------------------------------------------------------------------

@Composable
private fun ReconnectNote() {
    val colors = LocalWattsonColors.current
    // The design's note background is the warning-dim token at reduced opacity.
    val warningBackground = colors.warningDim.copy(alpha = 0.45f)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(warningBackground)
            .border(1.dp, colors.warningDim, RoundedCornerShape(14.dp))
            .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        // Warning icon circle
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(CircleShape)
                .background(colors.warningDim),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "!",
                style = TextStyle(
                    fontFamily = WattsonMono,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp,
                    color = colors.warning,
                ),
            )
        }

        Column {
            Text(
                text = "Another app may be holding the link.",
                style = TextStyle(
                    fontFamily = FontFamily.Default,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.5.sp,
                    color = colors.warning,
                ),
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "EcoFlow devices accept only one connection at a time. If the EcoFlow app is open, close it. Wattson will reconnect within a few seconds.",
                style = TextStyle(
                    fontFamily = FontFamily.Default,
                    fontWeight = FontWeight.Normal,
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp,
                    color = colors.foreground.copy(alpha = 0.75f),
                ),
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Tile grid (frames 01-03)
// ---------------------------------------------------------------------------

/**
 * Determines which device state applies to a given tile based on the namespace
 * prefix of its first bound reading key (e.g. "delta-3-plus:battery_soc"
 * belongs to device with deviceId "delta-3-plus"). Derived readings (prefix
 * "derived:") are associated with the Delta 3 Plus device since net power
 * depends on it.
 */
private fun deviceForTile(tile: Tile, devices: Map<String, DeviceState>): DeviceState? {
    val boundKey = tile.boundReadingKeys.firstOrNull() ?: return null
    val deviceId = if (boundKey.startsWith("derived:")) {
        "delta-3-plus"
    } else {
        boundKey.substringBefore(":")
    }
    return devices.values.firstOrNull { it.deviceId == deviceId }
}

/** A tile spans 2 columns when it is a status tile, or carries a battery/net-power/remaining-time key. */
private fun tileSpans2(tile: Tile): Boolean {
    if (tile.type == "status") return true
    val boundKey = tile.boundReadingKeys.firstOrNull() ?: return false
    return boundKey in setOf(KEY_BATTERY_SOC, KEY_NET_POWER, KEY_CHARGE_REMAINING, KEY_DISCHARGE_REMAINING)
}

/**
 * Time-to-full shows only while charging, time-to-empty only while draining;
 * when the flow is STEADY (net ~0) neither is meaningful, so both are dropped.
 * Absent net power keeps time-to-full as the harmless default.
 */
private fun filterContextualRemainingTime(
    tiles: List<Tile>,
    flatReadings: Map<String, Reading>,
): List<Tile> {
    val netPower = flatReadings[KEY_NET_POWER]?.value
    val flow = netPower?.let { PowerFlowClassifier.classify(it) }
    return tiles.filter { tile ->
        when (tile.boundReadingKeys.firstOrNull()) {
            KEY_CHARGE_REMAINING -> flow == null || flow == PowerFlow.CHARGING
            KEY_DISCHARGE_REMAINING -> flow == PowerFlow.DRAINING
            else -> true
        }
    }
}

@Composable
private fun TileGrid(
    tiles: List<Tile>,
    flatReadings: Map<String, Reading>,
    devices: Map<String, DeviceState>,
    nowMillis: Long,
) {
    val filteredTiles = filterContextualRemainingTime(tiles, flatReadings)

    // The hero marks the Delta's reading stale once it freezes past the threshold
    // while the link stays nominally up. Computed here (not inside the lazy item)
    // so the "Ns STALE" counter recomposes with each clock tick.
    val deltaState = devices.values.find { device -> device.deviceId == "delta-3-plus" }
    val deltaStale = Staleness.isStale(deltaState?.lastReadingAt, nowMillis)
    val deltaAgeSeconds = Staleness.ageSeconds(deltaState?.lastReadingAt, nowMillis)

    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(
            items = filteredTiles,
            key = { tile -> tile.boundReadingKeys.firstOrNull() ?: tile.toString() },
            span = { tile -> if (tileSpans2(tile)) GridItemSpan(2) else GridItemSpan(1) },
        ) { tile ->
            val deviceStateForTile = deviceForTile(tile, devices)
            val isHero = tile.boundReadingKeys.firstOrNull() == KEY_BATTERY_SOC

            if (isHero) {
                HeroTile(
                    flatReadings = flatReadings,
                    deviceState = deviceStateForTile,
                    isStale = deltaStale,
                    staleAgeSeconds = deltaAgeSeconds,
                )
            } else if (tile.boundReadingKeys.firstOrNull() == KEY_NET_POWER) {
                NetPowerTile(flatReadings = flatReadings, deviceState = deviceStateForTile)
            } else {
                RenderTile(
                    tile = tile,
                    readingsByKey = flatReadings,
                    deviceStateForTile = deviceStateForTile,
                    labelTag = remainingTimeTag(tile, flatReadings),
                )
            }
        }
    }
}

/** The design tags the remaining-time tile with the rate it is based on: "@ 245 W". */
private fun remainingTimeTag(tile: Tile, flatReadings: Map<String, Reading>): String? {
    val boundKey = tile.boundReadingKeys.firstOrNull()
    if (boundKey != KEY_CHARGE_REMAINING && boundKey != KEY_DISCHARGE_REMAINING) return null
    val netPower = flatReadings[KEY_NET_POWER] ?: return null
    return "@ ${ReadingFormat.value(kotlin.math.abs(netPower.value))} W"
}

// ---------------------------------------------------------------------------
// Expanded canvas (tablet design frame 01: landscape wall dashboard)
// ---------------------------------------------------------------------------

/**
 * The tablet composition, hand-matched to the wall-mount design (frame 01), not a
 * scaled phone grid. Left column (1.35x): the giant SoC hero with the charging
 * status and time-to-full beneath it, then the net-power bar gauge. Right column:
 * the alternator state, a grouped input/output throughput tile, and an
 * alternator-DC / car-battery pair. The design's control toggles (alternator,
 * USB/AC) are Phase 4 and intentionally absent.
 *
 * Deliberately not scrollable: "expanded" means the wall-mounted camper tablet
 * the design targets, where everything must be visible at once.
 */
@Composable
private fun ExpandedTileCanvas(
    tiles: List<Tile>,
    flatReadings: Map<String, Reading>,
    devices: Map<String, DeviceState>,
) {
    val deltaReconnecting = devices.values
        .firstOrNull { it.deviceId == "delta-3-plus" }?.phase == ConnectionPhase.RECONNECTING
    val alternatorReconnecting = devices.values
        .firstOrNull { it.deviceId == "alternator-charger" }?.phase == ConnectionPhase.RECONNECTING
    val chargerModeTile = tiles.firstOrNull { it.boundReadingKeys.firstOrNull() == KEY_ALTERNATOR_MODE }

    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 22.dp, vertical = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(
            modifier = Modifier
                .weight(1.35f)
                .fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            TabletHeroPane(
                flatReadings = flatReadings,
                isReconnecting = deltaReconnecting,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            )
            TabletNetPowerBar(
                flatReadings = flatReadings,
                isReconnecting = deltaReconnecting,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            TabletStatusTile(
                label = "ALTERNATOR CHARGER",
                tag = "STATE",
                value = chargerModeValue(chargerModeTile, flatReadings),
                isReconnecting = alternatorReconnecting,
                modifier = Modifier.fillMaxWidth(),
            )
            TabletThroughputTile(
                flatReadings = flatReadings,
                isReconnecting = deltaReconnecting,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                TabletMetricTile(
                    label = "ALTERNATOR DC",
                    reading = flatReadings["alternator-charger:dc_power"],
                    isReconnecting = alternatorReconnecting,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                )
                TabletMetricTile(
                    label = "CAR BATTERY",
                    reading = flatReadings["alternator-charger:car_battery_voltage"],
                    isReconnecting = alternatorReconnecting,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                )
            }
        }
    }
}

/** Resolve the charger-mode reading to its display label. */
private fun chargerModeValue(tile: Tile?, flatReadings: Map<String, Reading>): String? {
    val reading = flatReadings[KEY_ALTERNATOR_MODE] ?: return null
    val code = reading.value.toInt()
    // A tile's explicit valueLabel wins (a shared/imported dashboard may carry custom
    // wording); ChargerMode is the sensible default when a tile binds the reading without
    // labels, and the raw number is the last resort for an unknown mode code.
    return tile?.options?.get("valueLabel.$code")
        ?: ChargerMode.fromCode(code)?.longLabel
        ?: ReadingFormat.value(reading.value)
}

@Composable
private fun TabletHeroPane(
    flatReadings: Map<String, Reading>,
    isReconnecting: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = LocalWattsonColors.current
    val soc = flatReadings[KEY_BATTERY_SOC]
    val isCharging = flatReadings[KEY_ALTERNATOR_MODE]?.value == 1.0
    val chargeRemaining = flatReadings[KEY_CHARGE_REMAINING]
    val dischargeRemaining = flatReadings[KEY_DISCHARGE_REMAINING]
    val netPower = flatReadings[KEY_NET_POWER]
    val flow = netPower?.let { PowerFlowClassifier.classify(it.value) }
    val heroGradient = Brush.linearGradient(listOf(Color(0xFF060C10), Color(0xFF020405)))

    Box(
        modifier = modifier
            .clip(dashboardTileShape)
            .background(heroGradient)
            .border(1.dp, colors.border2, dashboardTileShape)
            .padding(28.dp),
    ) {
        Column(modifier = Modifier.fillMaxHeight()) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TabletLabel(if (isReconnecting) "DELTA 3 PLUS · BATTERY" else "DELTA 3 PLUS · BATTERY STATE OF CHARGE")
                Spacer(modifier = Modifier.weight(1f))
                if (isReconnecting) TabletLabel("STALE", color = colors.warning)
            }

            Spacer(modifier = Modifier.weight(1f))

            if (soc == null) {
                SkeletonBlock(width = 280, height = 120)
            } else {
                MonoValue(
                    value = ReadingFormat.value(soc.value),
                    valueFontSize = 200.sp,
                    valueColor = if (isReconnecting) colors.muted else colors.foregroundStrong,
                    unit = "%",
                    unitFontSize = 56.sp,
                    letterSpacing = (-8).sp,
                )
            }

            Spacer(modifier = Modifier.weight(1f))

            Row(verticalAlignment = Alignment.Bottom) {
                HeroCap(isReconnecting = isReconnecting, flow = flow, fromAlternator = isCharging)
                Spacer(modifier = Modifier.weight(1f))
                // The left column carries the remaining-time block, but only while it
                // is meaningful (charging -> to full, draining -> to empty; steady has none).
                val remainingTime = when (flow) {
                    PowerFlow.CHARGING -> "TIME TO FULL" to chargeRemaining
                    PowerFlow.DRAINING -> "TIME TO EMPTY" to dischargeRemaining
                    else -> null
                }
                if (remainingTime != null && remainingTime.second != null) {
                    val (timeLabel, remaining) = remainingTime
                    Column(horizontalAlignment = Alignment.End) {
                        val rate = netPower?.let { " @ ${ReadingFormat.value(kotlin.math.abs(it.value))} W" } ?: ""
                        TabletLabel("$timeLabel$rate")
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = ReadingFormat.minutes(remaining!!.value),
                            style = TextStyle(
                                fontFamily = WattsonMono,
                                fontWeight = FontWeight.Medium,
                                fontSize = 36.sp,
                                color = if (isReconnecting) colors.subtle else colors.foregroundStrong,
                            ),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TabletNetPowerBar(
    flatReadings: Map<String, Reading>,
    isReconnecting: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = LocalWattsonColors.current
    val netPower = flatReadings[KEY_NET_POWER]
    val value = netPower?.value ?: 0.0
    val flow = netFlowVisual(value, colors)
    // The gauge fill is neutral (no segment) when steady; reconnecting greys it.
    val isSteady = PowerFlowClassifier.classify(value) == PowerFlow.STEADY
    val gaugeColor = if (isReconnecting) colors.subtle else flow.color

    TabletCard(modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.width(160.dp)) {
                TabletLabel("NET POWER")
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = when {
                        netPower == null -> "--"
                        isReconnecting -> "Paused"
                        else -> flow.caption
                    },
                    style = TextStyle(
                        fontFamily = FontFamily.Default,
                        fontWeight = FontWeight.Medium,
                        fontSize = 18.sp,
                        color = colors.foreground,
                    ),
                )
            }
            // Center-origin bar gauge: -1500 W .. 0 .. +1500 W. Steady shows no fill.
            NetPowerGauge(
                value = if (isSteady) 0.0 else value.coerceIn(-1500.0, 1500.0),
                fillColor = gaugeColor,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 20.dp),
            )
            MonoValue(
                value = if (netPower == null || isReconnecting) "--" else flow.signedValue,
                valueFontSize = 52.sp,
                valueColor = if (isReconnecting) colors.subtle else flow.color,
                unit = "W",
                unitFontSize = 20.sp,
            )
        }
    }
}

@Composable
private fun NetPowerGauge(value: Double, fillColor: Color, modifier: Modifier = Modifier) {
    val colors = LocalWattsonColors.current
    val fraction = (kotlin.math.abs(value) / 1500.0).toFloat().coerceIn(0f, 1f)
    Column(modifier = modifier) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(10.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(colors.surface3),
        ) {
            // Left half holds drain fill (grows leftward from center), right half charge fill.
            Row(modifier = Modifier.fillMaxSize()) {
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                    if (value < 0.0 && fraction > 0f) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(fraction)
                                .height(10.dp)
                                .clip(RoundedCornerShape(5.dp))
                                .background(fillColor),
                        )
                    }
                }
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (value >= 0.0 && fraction > 0f) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(fraction)
                                .height(10.dp)
                                .clip(RoundedCornerShape(5.dp))
                                .background(fillColor),
                        )
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Row(modifier = Modifier.fillMaxWidth()) {
            TabletScaleLabel("-1500 W")
            Spacer(modifier = Modifier.weight(1f))
            TabletScaleLabel("0")
            Spacer(modifier = Modifier.weight(1f))
            TabletScaleLabel("+1500 W")
        }
    }
}

@Composable
private fun TabletStatusTile(
    label: String,
    tag: String?,
    value: String?,
    isReconnecting: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = LocalWattsonColors.current
    TabletCard(modifier = modifier) {
        Column {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TabletLabel(label)
                if (tag != null) {
                    Spacer(modifier = Modifier.weight(1f))
                    TabletLabel(tag, color = colors.subtle)
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
            if (value == null) {
                SkeletonBlock(width = 200, height = 30)
            } else {
                Text(
                    text = value,
                    style = TextStyle(
                        fontFamily = FontFamily.Default,
                        fontWeight = FontWeight.Medium,
                        fontSize = 40.sp,
                        letterSpacing = (-0.5).sp,
                        color = if (isReconnecting) colors.subtle else colors.foregroundStrong,
                    ),
                )
            }
        }
    }
}

@Composable
private fun TabletThroughputTile(
    flatReadings: Map<String, Reading>,
    isReconnecting: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = LocalWattsonColors.current
    TabletCard(modifier = modifier) {
        Column {
            TabletLabel("POWER STATION THROUGHPUT")
            Spacer(modifier = Modifier.height(24.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                ThroughputHalf(
                    label = "INPUT",
                    arrow = "▲",
                    reading = flatReadings["delta-3-plus:input_power"],
                    accent = colors.positive,
                    isReconnecting = isReconnecting,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(56.dp)
                        .background(colors.border),
                )
                ThroughputHalf(
                    label = "OUTPUT",
                    arrow = "▼",
                    reading = flatReadings["delta-3-plus:output_power"],
                    accent = colors.negative,
                    isReconnecting = isReconnecting,
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 20.dp),
                )
            }
        }
    }
}

@Composable
private fun ThroughputHalf(
    label: String,
    arrow: String,
    reading: Reading?,
    accent: Color,
    isReconnecting: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = LocalWattsonColors.current
    val valueColor = if (isReconnecting) colors.subtle else accent
    Column(modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TabletLabel(label)
            Spacer(modifier = Modifier.width(6.dp))
            Text(arrow, style = TextStyle(fontFamily = WattsonMono, fontSize = 9.sp, color = valueColor))
        }
        Spacer(modifier = Modifier.height(8.dp))
        MonoValue(
            value = reading?.let { ReadingFormat.value(it.value) } ?: "--",
            valueFontSize = 44.sp,
            valueColor = valueColor,
            unit = "W",
            unitFontSize = 16.sp,
        )
    }
}

@Composable
private fun TabletMetricTile(
    label: String,
    reading: Reading?,
    isReconnecting: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = LocalWattsonColors.current
    TabletCard(modifier = modifier) {
        // Top-aligned like the design: label, then value just beneath it, space below.
        Column {
            TabletLabel(label)
            Spacer(modifier = Modifier.height(16.dp))
            MonoValue(
                value = reading?.let { ReadingFormat.value(it.value) } ?: "--",
                valueFontSize = 52.sp,
                valueColor = if (isReconnecting) colors.subtle else colors.foregroundStrong,
                unit = reading?.unit?.takeIf { it.isNotBlank() && it != "min" },
                unitFontSize = 18.sp,
            )
        }
    }
}

/** Shared tablet card chrome: surface-1 fill, 1px border, the dashboard radius, 22dp padding. */
@Composable
private fun TabletCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val colors = LocalWattsonColors.current
    Box(
        modifier = modifier
            .clip(dashboardTileShape)
            .background(colors.surface1)
            .border(1.dp, colors.border, dashboardTileShape)
            .padding(22.dp),
    ) {
        content()
    }
}

@Composable
private fun TabletLabel(text: String, color: Color = LocalWattsonColors.current.muted) {
    Text(
        text = text.uppercase(),
        style = TextStyle(
            fontFamily = WattsonMono,
            fontWeight = FontWeight.Normal,
            fontSize = 13.sp,
            letterSpacing = 2.1.sp,
            color = color,
        ),
    )
}

@Composable
private fun TabletScaleLabel(text: String) {
    Text(
        text = text,
        style = TextStyle(
            fontFamily = WattsonMono,
            fontSize = 10.sp,
            color = LocalWattsonColors.current.faint,
        ),
    )
}

// ---------------------------------------------------------------------------
// Hero tile (battery SoC, span-2, large gradient presentation)
// ---------------------------------------------------------------------------

@Composable
private fun HeroTile(
    flatReadings: Map<String, Reading>,
    deviceState: DeviceState?,
    isStale: Boolean,
    staleAgeSeconds: Long?,
) {
    val colors = LocalWattsonColors.current
    val labelScale = TileScale.Phone
    val reading = flatReadings[KEY_BATTERY_SOC]
    val isChargingFromAlternator = flatReadings[KEY_ALTERNATOR_MODE]?.value == 1.0
    val flow = flatReadings[KEY_NET_POWER]?.let { PowerFlowClassifier.classify(it.value) }

    val isReconnecting = deviceState?.phase == ConnectionPhase.RECONNECTING
    // Reconnecting (link dropped) takes precedence over a frozen-reading stale marker
    // (link nominally up): when the link is gone the "AWAITING LINK" wording is the
    // honest state, and a live second-counter would imply the reading is merely aging.
    val showStaleMarker = isStale && !isReconnecting
    val valueColor = if (isReconnecting) colors.muted else colors.foregroundStrong

    // Design gradient colors #060C10 to #020405 (the design angles it at 155
    // degrees; Compose's default diagonal is close enough at these near-black tones).
    val heroGradient = Brush.linearGradient(
        colors = listOf(Color(0xFF060C10), Color(0xFF020405)),
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 158.dp)
            .clip(dashboardTileShape)
            .background(heroGradient)
            .border(1.dp, colors.border2, dashboardTileShape)
            .padding(horizontal = 18.dp, vertical = 16.dp),
    ) {
        Column {
            // Label row: "DELTA 3 PLUS · BATTERY" plus the SOC/STALE right-slot tag.
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "DELTA 3 PLUS · BATTERY",
                    style = TextStyle(
                        fontFamily = WattsonMono,
                        fontWeight = FontWeight.Normal,
                        fontSize = labelScale.labelFontSize,
                        letterSpacing = labelScale.labelLetterSpacing,
                        color = colors.muted,
                    ),
                )
                Spacer(modifier = Modifier.weight(1f))
                // Right slot: the live "Ns STALE" counter when a frozen reading passes
                // the threshold (matches design frame-03's small stale tag), the plain
                // "STALE" while reconnecting, otherwise the resting "SOC" label. Both stale
                // states reuse the warning color the reconnecting tag already established.
                val rightSlotText = when {
                    showStaleMarker -> "${staleAgeSeconds}s STALE"
                    isReconnecting -> "STALE"
                    else -> "SOC"
                }
                Text(
                    text = rightSlotText,
                    style = TextStyle(
                        fontFamily = WattsonMono,
                        fontWeight = FontWeight.Normal,
                        fontSize = labelScale.labelFontSize,
                        letterSpacing = labelScale.labelLetterSpacing,
                        color = if (isReconnecting || showStaleMarker) colors.warning else colors.subtle,
                    ),
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            if (reading == null) {
                SkeletonBlock(width = 160, height = 56)
            } else {
                MonoValue(
                    value = ReadingFormat.value(reading.value),
                    valueFontSize = 78.sp,
                    valueColor = valueColor,
                    unit = "%",
                    unitFontSize = 20.sp,
                    letterSpacing = (-3.5).sp,
                )
            }

            HeroCap(isReconnecting = isReconnecting, flow = flow, fromAlternator = isChargingFromAlternator)
        }
    }
}

/**
 * The hero's status cap, chosen from the connection state and the power flow.
 * Shared by phone and tablet so the steady/charging/reconnecting wording stays
 * identical. Draining shows no cap (the battery simply powering loads is the
 * resting case), matching the design which only ever shows the charging cap.
 */
@Composable
private fun HeroCap(isReconnecting: Boolean, flow: PowerFlow?, fromAlternator: Boolean) {
    val colors = LocalWattsonColors.current
    when {
        isReconnecting -> HeroCapLine("LAST READING · AWAITING LINK", colors.warning, colors.warning)
        flow == PowerFlow.CHARGING && fromAlternator ->
            HeroCapLine("CHARGING FROM ALTERNATOR", colors.positive, colors.positive)
        flow == PowerFlow.CHARGING -> HeroCapLine("CHARGING", colors.positive, colors.positive)
        flow == PowerFlow.STEADY -> HeroCapLine("HOLDING STEADY", colors.muted, colors.muted)
        else -> Unit
    }
}

@Composable
private fun HeroCapLine(
    text: String,
    dotColor: Color,
    textColor: Color,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(top = 6.dp),
    ) {
        // Glowing dot glyph: solid core inside a translucent ring, matching the
        // design's box-shadow glow.
        Box(
            modifier = Modifier.size(20.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(dotColor.copy(alpha = 0.18f)),
            )
            Box(
                modifier = Modifier
                    .size(12.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
        }
        Text(
            text = text,
            style = TextStyle(
                fontFamily = WattsonMono,
                fontWeight = FontWeight.Normal,
                fontSize = 10.5.sp,
                letterSpacing = 1.4.sp,
                color = textColor,
            ),
        )
    }
}

// ---------------------------------------------------------------------------
// Net power flow: one source of truth for sign, color, tag, and caption,
// shared by the phone net-power tile, the tablet bar, and the hero cap line.
// ---------------------------------------------------------------------------

private data class NetFlowVisual(
    val color: Color,
    val signedValue: String,
    val tag: String,
    val caption: String,
)

private fun netFlowVisual(netPowerWatts: Double, colors: WattsonColors): NetFlowVisual =
    when (PowerFlowClassifier.classify(netPowerWatts)) {
        PowerFlow.CHARGING -> NetFlowVisual(
            color = colors.positive,
            signedValue = "+" + ReadingFormat.value(netPowerWatts),
            tag = "FILLING",
            caption = "Battery filling",
        )
        PowerFlow.DRAINING -> NetFlowVisual(
            color = colors.negative,
            signedValue = "-" + ReadingFormat.value(kotlin.math.abs(netPowerWatts)),
            tag = "DRAINING",
            caption = "Battery draining",
        )
        PowerFlow.STEADY -> NetFlowVisual(
            // Neutral: at ~0 W the battery is holding, not charging or draining.
            color = colors.foregroundStrong,
            signedValue = ReadingFormat.value(netPowerWatts),
            tag = "STEADY",
            caption = "Battery steady",
        )
    }

// ---------------------------------------------------------------------------
// Net power tile (span-2, signed value with FILLING / DRAINING / STEADY tag)
// ---------------------------------------------------------------------------

@Composable
private fun NetPowerTile(
    flatReadings: Map<String, Reading>,
    deviceState: DeviceState?,
) {
    val colors = LocalWattsonColors.current
    val scale = TileScale.Phone
    val reading = flatReadings[KEY_NET_POWER]
    val isReconnecting = deviceState?.phase == ConnectionPhase.RECONNECTING

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(dashboardTileShape)
            .background(colors.surface1)
            .border(1.dp, colors.border, dashboardTileShape)
            .padding(scale.tilePadding),
    ) {
        Column {
            TileLabelRow(label = "NET POWER", tag = "BATTERY FLOW", scale = scale)

            Spacer(modifier = Modifier.height(8.dp))

            if (reading == null) {
                SkeletonBlock(width = 100, height = 28)
            } else if (isReconnecting) {
                MonoValue(value = "--", valueFontSize = 38.sp, valueColor = colors.subtle, unit = "W", unitFontSize = 13.sp)
            } else {
                val flow = netFlowVisual(reading.value, colors)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MonoValue(
                        value = flow.signedValue,
                        valueFontSize = 38.sp,
                        valueColor = flow.color,
                        unit = "W",
                        unitFontSize = 13.sp,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = flow.tag,
                        style = TextStyle(
                            fontFamily = WattsonMono,
                            fontWeight = FontWeight.Normal,
                            fontSize = 10.sp,
                            letterSpacing = 1.4.sp,
                            color = flow.color,
                        ),
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(flow.color.copy(alpha = 0.12f))
                            .padding(horizontal = 7.dp, vertical = 3.dp),
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Scanning state (frame 04, fleet empty)
// ---------------------------------------------------------------------------

@Composable
private fun ScanningState() {
    val colors = LocalWattsonColors.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 30.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(22.dp, Alignment.CenterVertically),
    ) {
        ScanRing()

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Looking for your gear",
                style = TextStyle(
                    fontFamily = FontFamily.Default,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 20.sp,
                    letterSpacing = (-0.01).sp,
                    color = colors.foregroundStrong,
                ),
            )
            Text(
                text = "Scanning Bluetooth for a Delta 3 Plus and an alternator charger. Stand within a couple of meters.",
                style = TextStyle(
                    fontFamily = FontFamily.Default,
                    fontWeight = FontWeight.Normal,
                    fontSize = 13.5.sp,
                    lineHeight = 20.sp,
                    color = colors.muted,
                ),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                // The design caps this copy at ~28ch; without a cap it stretches
                // across the full tablet width.
                modifier = Modifier.widthIn(max = 300.dp),
            )
        }

        ScanTips()
    }
}

@Composable
private fun ScanRing() {
    val colors = LocalWattsonColors.current
    val infiniteTransition = rememberInfiniteTransition(label = "scan-rings")

    // Three rings staggered by 0.8 s out of a 2.4 s period.
    val ringAnimations = listOf(0f, 0.8f / 2.4f, 1.6f / 2.4f).map { phaseOffset ->
        infiniteTransition.animateFloat(
            initialValue = phaseOffset,
            targetValue = phaseOffset + 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2400, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "ring-progress-$phaseOffset",
        )
    }

    Box(
        modifier = Modifier.size(168.dp),
        contentAlignment = Alignment.Center,
    ) {
        ringAnimations.forEach { progress ->
            val progressValue by progress
            val wrappedProgress = progressValue % 1f
            // Scale from 0.45 to 1.0; alpha from 0.9 to 0 using fast-out-slow-in feel.
            val ringScale = 0.45f + (1.0f - 0.45f) * wrappedProgress
            val ringAlpha = (1f - wrappedProgress).coerceIn(0f, 1f) * 0.9f

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .scale(ringScale)
                    .alpha(ringAlpha)
                    .clip(CircleShape)
                    .border(1.dp, colors.accentDim, CircleShape),
            )
        }

        // Core gradient circle
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(CircleShape)
                .background(
                    Brush.linearGradient(
                        // Scan-ring core gradient end from the design (oklch(56% 0.18 250)), distinct
                        // from the app-mark gradient end token.
                        colors = listOf(colors.accent, Color(0xFF0076D8)),
                    ),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = WattsonIcons.Bolt,
                contentDescription = null,
                tint = colors.accentInk,
                modifier = Modifier.size(26.dp),
            )
        }
    }
}

@Composable
private fun ScanTips() {
    val colors = LocalWattsonColors.current
    val tips = listOf(
        "01" to "Power on the Delta 3 Plus with a long-press.",
        "02" to "Close the EcoFlow app - only one app can hold each device's link.",
        "03" to "If nothing shows up in 30 s, check that Bluetooth is on.",
    )

    Column(
        // The design caps the tip list width; full-bleed rows on a tablet read wrong.
        modifier = Modifier.widthIn(max = 360.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        tips.forEach { (number, tipText) ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.surface1)
                    .border(1.dp, colors.border, RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Text(
                    text = number,
                    style = TextStyle(
                        fontFamily = WattsonMono,
                        fontWeight = FontWeight.Normal,
                        fontSize = 10.sp,
                        letterSpacing = 1.sp,
                        color = colors.accent,
                    ),
                )
                Text(
                    text = tipText,
                    style = TextStyle(
                        fontFamily = FontFamily.Default,
                        fontWeight = FontWeight.Normal,
                        fontSize = 12.5.sp,
                        lineHeight = 17.sp,
                        color = colors.muted,
                    ),
                )
            }
        }
    }
}
