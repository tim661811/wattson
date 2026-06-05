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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.wattson.dashboard.DefaultDashboardGenerator
import dev.wattson.dashboard.ReadingFormat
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
 * Only one of the two remaining-time tiles is shown, based on the net power sign
 * (time-to-full while filling or unknown, time-to-empty while draining).
 */
private fun filterContextualRemainingTime(
    tiles: List<Tile>,
    flatReadings: Map<String, Reading>,
): List<Tile> {
    val netPower = flatReadings[KEY_NET_POWER]?.value
    return tiles.filter { tile ->
        val boundKey = tile.boundReadingKeys.firstOrNull() ?: return@filter true
        when (boundKey) {
            KEY_CHARGE_REMAINING -> netPower == null || netPower >= 0.0
            KEY_DISCHARGE_REMAINING -> netPower != null && netPower < 0.0
            else -> true
        }
    }
}

@Composable
private fun TileGrid(
    tiles: List<Tile>,
    flatReadings: Map<String, Reading>,
    devices: Map<String, DeviceState>,
) {
    val filteredTiles = filterContextualRemainingTime(tiles, flatReadings)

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
                    tile = tile,
                    flatReadings = flatReadings,
                    deviceState = deviceStateForTile,
                )
            } else if (tile.boundReadingKeys.firstOrNull() == KEY_NET_POWER) {
                NetPowerTile(
                    tile = tile,
                    flatReadings = flatReadings,
                    deviceState = deviceStateForTile,
                )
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
 * The tablet composition: two macro columns per the tablet design (1.35fr / 1fr).
 * The left pane carries the at-a-distance hero battery value with the alternator
 * state and net power beneath it; the right pane stacks the secondary readings.
 * Same tiles, same data flow as the phone grid; only layout and scale differ.
 *
 * Deliberately not scrollable: "expanded" here means the wall-mounted camper
 * tablet the design targets, where everything must be visible at once. A
 * smaller expanded-width device (an unfolded foldable) may clip the bottom
 * tile; that trade-off is accepted for v1.
 */
@Composable
private fun ExpandedTileCanvas(
    tiles: List<Tile>,
    flatReadings: Map<String, Reading>,
    devices: Map<String, DeviceState>,
) {
    val filteredTiles = filterContextualRemainingTime(tiles, flatReadings)
    val heroTile = filteredTiles.firstOrNull { it.boundReadingKeys.firstOrNull() == KEY_BATTERY_SOC }
    val netPowerTile = filteredTiles.firstOrNull { it.boundReadingKeys.firstOrNull() == KEY_NET_POWER }
    val statusTiles = filteredTiles.filter { it.type == "status" }
    val secondaryTiles = filteredTiles.filter { tile ->
        tile !== heroTile && tile !== netPowerTile && tile.type != "status"
    }

    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 22.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Column(
            modifier = Modifier
                .weight(1.35f)
                .fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            heroTile?.let { tile ->
                HeroTile(
                    tile = tile,
                    flatReadings = flatReadings,
                    deviceState = deviceForTile(tile, devices),
                    scale = TileScale.Tablet,
                    valueFontSize = 168.sp,
                    unitFontSize = 40.sp,
                    minHeight = 360.dp,
                    // Stretch: the design's wall canvas fills the full height.
                    modifier = Modifier.weight(1f),
                )
            }
            statusTiles.forEach { tile ->
                RenderTile(
                    tile = tile,
                    readingsByKey = flatReadings,
                    deviceStateForTile = deviceForTile(tile, devices),
                    scale = TileScale.Tablet,
                )
            }
            netPowerTile?.let { tile ->
                NetPowerTile(
                    tile = tile,
                    flatReadings = flatReadings,
                    deviceState = deviceForTile(tile, devices),
                    scale = TileScale.Tablet,
                    valueFontSize = 56.sp,
                )
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            secondaryTiles.forEach { tile ->
                RenderTile(
                    tile = tile,
                    readingsByKey = flatReadings,
                    deviceStateForTile = deviceForTile(tile, devices),
                    scale = TileScale.Tablet,
                    labelTag = remainingTimeTag(tile, flatReadings),
                    // Equal vertical shares: the design's right rail fills the canvas.
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Hero tile (battery SoC, span-2, large gradient presentation)
// ---------------------------------------------------------------------------

@Composable
private fun HeroTile(
    tile: Tile,
    flatReadings: Map<String, Reading>,
    deviceState: DeviceState?,
    scale: TileScale = TileScale.Phone,
    valueFontSize: TextUnit = 78.sp,
    unitFontSize: TextUnit = 20.sp,
    minHeight: Dp = 158.dp,
    modifier: Modifier = Modifier,
) {
    val colors = LocalWattsonColors.current
    val reading = flatReadings[KEY_BATTERY_SOC]
    val isChargingFromAlternator = flatReadings[KEY_ALTERNATOR_MODE]?.value == 1.0

    val isReconnecting = deviceState?.phase == ConnectionPhase.RECONNECTING
    val valueColor = if (isReconnecting) colors.muted else colors.foregroundStrong

    // Design gradient colors #060C10 to #020405 (the design angles it at 155
    // degrees; Compose's default diagonal is close enough at these near-black tones).
    val heroGradient = Brush.linearGradient(
        colors = listOf(Color(0xFF060C10), Color(0xFF020405)),
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = minHeight)
            .clip(dashboardTileShape)
            .background(heroGradient)
            .border(1.dp, colors.border2, dashboardTileShape)
            .padding(horizontal = 18.dp, vertical = 16.dp),
    ) {
        Column {
            // Label row: "DELTA 3 PLUS · BATTERY" plus stale tag when reconnecting
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "DELTA 3 PLUS · BATTERY",
                    style = TextStyle(
                        fontFamily = WattsonMono,
                        fontWeight = FontWeight.Normal,
                        fontSize = scale.labelFontSize,
                        letterSpacing = scale.labelLetterSpacing,
                        color = colors.muted,
                    ),
                )
                Spacer(modifier = Modifier.weight(1f))
                // Right slot per the design: the "SOC" tag normally, STALE while stale.
                Text(
                    text = if (isReconnecting) "STALE" else "SOC",
                    style = TextStyle(
                        fontFamily = WattsonMono,
                        fontWeight = FontWeight.Normal,
                        fontSize = scale.labelFontSize,
                        letterSpacing = scale.labelLetterSpacing,
                        color = if (isReconnecting) colors.warning else colors.subtle,
                    ),
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            if (reading == null) {
                SkeletonBlock(width = 160, height = 56)
            } else {
                val formattedValue = ReadingFormat.value(reading.value)
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = formattedValue,
                        style = TextStyle(
                            fontFamily = WattsonMono,
                            fontWeight = FontWeight.Medium,
                            fontSize = valueFontSize,
                            letterSpacing = (-3.5).sp,
                            color = valueColor,
                        ),
                        modifier = Modifier.alignByBaseline(),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "%",
                        style = TextStyle(
                            fontFamily = WattsonMono,
                            fontWeight = FontWeight.Normal,
                            fontSize = unitFontSize,
                            color = colors.muted,
                        ),
                        modifier = Modifier.alignByBaseline(),
                    )
                }
            }

            // Cap line: charging from alternator or stale reconnect notice
            if (isReconnecting) {
                // v1 omission: no live age counter because the store carries no timestamps.
                HeroCapLine(
                    text = "LAST READING · AWAITING LINK",
                    dotColor = colors.warning,
                    textColor = colors.warning,
                )
            } else if (isChargingFromAlternator) {
                HeroCapLine(
                    text = "CHARGING FROM ALTERNATOR",
                    dotColor = colors.positive,
                    textColor = colors.positive,
                )
            }
        }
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
// Net power tile (span-2, signed value with FILLING / DRAINING tag)
// ---------------------------------------------------------------------------

@Composable
private fun NetPowerTile(
    tile: Tile,
    flatReadings: Map<String, Reading>,
    deviceState: DeviceState?,
    scale: TileScale = TileScale.Phone,
    valueFontSize: TextUnit = 38.sp,
) {
    val colors = LocalWattsonColors.current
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
                // Stale: show a dash in subtle color instead of the last known value
                Text(
                    text = "-",
                    style = TextStyle(
                        fontFamily = WattsonMono,
                        fontWeight = FontWeight.Medium,
                        fontSize = valueFontSize,
                        color = colors.subtle,
                    ),
                )
            } else {
                val isPositive = reading.value >= 0.0
                val valueColor = if (isPositive) colors.positive else colors.negative
                val sign = if (isPositive) "+" else "-"
                val absFormatted = ReadingFormat.value(kotlin.math.abs(reading.value))
                val tagText = if (isPositive) "FILLING" else "DRAINING"
                val tagBackgroundColor = if (isPositive) {
                    colors.positive.copy(alpha = 0.12f)
                } else {
                    colors.negative.copy(alpha = 0.12f)
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            text = "$sign$absFormatted",
                            style = TextStyle(
                                fontFamily = WattsonMono,
                                fontWeight = FontWeight.Medium,
                                fontSize = valueFontSize,
                                letterSpacing = (-0.02).sp,
                                color = valueColor,
                            ),
                            modifier = Modifier.alignByBaseline(),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "W",
                            style = TextStyle(
                                fontFamily = WattsonMono,
                                fontWeight = FontWeight.Normal,
                                fontSize = 13.sp,
                                color = colors.muted,
                            ),
                            modifier = Modifier.alignByBaseline(),
                        )
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    // FILLING / DRAINING tag
                    Text(
                        text = tagText,
                        style = TextStyle(
                            fontFamily = WattsonMono,
                            fontWeight = FontWeight.Normal,
                            fontSize = 10.sp,
                            letterSpacing = 1.4.sp,
                            color = valueColor,
                        ),
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(tagBackgroundColor)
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
        modifier = Modifier.fillMaxWidth(),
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
