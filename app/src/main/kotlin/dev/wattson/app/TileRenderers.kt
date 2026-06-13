package dev.wattson.app

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.wattson.dashboard.ReadingFormat
import dev.wattson.dashboard.Tile
import dev.wattson.handler.Reading
import dev.wattson.state.ConnectionPhase
import dev.wattson.state.DeviceState

private val tileShape = RoundedCornerShape(18.dp)
private val skeletonShape = RoundedCornerShape(6.dp)

/**
 * Type and spacing scale for the two form factors. Phone matches the phone
 * design; Tablet scales the same tiles up for at-a-distance reading on a
 * wall-mounted tablet (tablet design frame 01).
 */
data class TileScale(
    val labelFontSize: TextUnit,
    val labelLetterSpacing: TextUnit,
    val valueFontSize: TextUnit,
    val unitFontSize: TextUnit,
    val statusFontSize: TextUnit,
    val tilePadding: Dp,
) {
    companion object {
        // Label metrics from wattson.css .tile-label: 10.5px, 0.16em tracking.
        val Phone = TileScale(
            labelFontSize = 10.5.sp,
            labelLetterSpacing = 1.7.sp,
            valueFontSize = 30.sp,
            unitFontSize = 13.sp,
            statusFontSize = 18.sp,
            tilePadding = 14.dp,
        )
        val Tablet = TileScale(
            labelFontSize = 13.sp,
            labelLetterSpacing = 2.1.sp,
            valueFontSize = 48.sp,
            unitFontSize = 18.sp,
            statusFontSize = 30.sp,
            tilePadding = 22.dp,
        )
    }
}

/**
 * Renders a single dashboard tile dispatching on tile.type.
 *
 * Unknown types render nothing: dashboards imported from newer app versions
 * must degrade gracefully rather than crash or show corrupted UI.
 *
 * [deviceStateForTile] is the DeviceState for the device that owns this tile's
 * primary bound reading, or null if the device is not in the fleet yet (used to
 * render skeleton vs stale states).
 */
@Composable
fun RenderTile(
    tile: Tile,
    readingsByKey: Map<String, Reading>,
    deviceStateForTile: DeviceState?,
    modifier: Modifier = Modifier,
    scale: TileScale = TileScale.Phone,
    labelTag: String? = null,
) {
    when (tile.type) {
        "number" -> NumberTile(tile, readingsByKey, deviceStateForTile, modifier, scale, labelTag)
        "status" -> StatusTile(tile, readingsByKey, deviceStateForTile, modifier, scale)
        // Unknown type: render nothing so imported dashboards from future versions degrade
        // gracefully.
        else -> {}
    }
}

/**
 * The design's tile label row: mono caps label on the left, an optional subtle
 * tag on the right (e.g. "SOC", "BATTERY FLOW", "@ 245 W").
 */
@Composable
fun TileLabelRow(label: String, tag: String?, scale: TileScale) {
    val colors = LocalWattsonColors.current
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        TileLabel(text = label, scale = scale)
        if (tag != null) {
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = tag.uppercase(),
                style = TextStyle(
                    fontFamily = WattsonMono,
                    fontWeight = FontWeight.Normal,
                    fontSize = scale.labelFontSize,
                    letterSpacing = scale.labelLetterSpacing,
                    color = colors.subtle,
                ),
            )
        }
    }
}

/**
 * A number tile: mono value + unit, with skeleton when the reading is absent,
 * or dimmed value when the source device is RECONNECTING.
 *
 * Readings whose unit is "min" are formatted via ReadingFormat.minutes.
 */
@Composable
private fun NumberTile(
    tile: Tile,
    readingsByKey: Map<String, Reading>,
    deviceStateForTile: DeviceState?,
    modifier: Modifier = Modifier,
    scale: TileScale = TileScale.Phone,
    labelTag: String? = null,
) {
    val colors = LocalWattsonColors.current
    val boundKey = tile.boundReadingKeys.firstOrNull() ?: return
    val reading = readingsByKey[boundKey]

    val isReconnecting = deviceStateForTile?.phase == ConnectionPhase.RECONNECTING
    val valueColor = if (isReconnecting) colors.subtle else colors.foregroundStrong

    Box(
        modifier = modifier
            .clip(tileShape)
            .background(colors.surface1)
            .border(1.dp, colors.border, tileShape)
            .padding(scale.tilePadding),
    ) {
        Column {
            TileLabelRow(
                label = reading?.label ?: boundKey.substringAfter(":").replace('_', ' ').uppercase(),
                tag = labelTag,
                scale = scale,
            )

            // Design .tile-value sits 12px under the label row.
            Spacer(modifier = Modifier.height(12.dp))

            if (reading == null) {
                SkeletonBlock(width = 100, height = 28)
            } else {
                val isMinutes = reading.unit == "min"
                MonoValue(
                    value = if (isMinutes) ReadingFormat.minutes(reading.value) else ReadingFormat.value(reading.value),
                    valueFontSize = scale.valueFontSize,
                    valueColor = valueColor,
                    unit = if (isMinutes) null else reading.unit,
                    unitFontSize = scale.unitFontSize,
                )
            }
        }
    }
}

/**
 * A status tile: maps the reading's double value to a string label via the
 * tile's "valueLabel.<n>" options. Shows skeleton when the reading is absent.
 */
@Composable
private fun StatusTile(
    tile: Tile,
    readingsByKey: Map<String, Reading>,
    deviceStateForTile: DeviceState?,
    modifier: Modifier = Modifier,
    scale: TileScale = TileScale.Phone,
) {
    val colors = LocalWattsonColors.current
    val boundKey = tile.boundReadingKeys.firstOrNull() ?: return
    val reading = readingsByKey[boundKey]

    val isReconnecting = deviceStateForTile?.phase == ConnectionPhase.RECONNECTING
    val stateColor = if (isReconnecting) colors.subtle else colors.foregroundStrong

    Box(
        modifier = modifier
            .clip(tileShape)
            .background(colors.surface1)
            .border(1.dp, colors.border, tileShape)
            .padding(scale.tilePadding),
    ) {
        Column {
            TileLabel(
                // The dashboard document may override the reading's label (the design
                // titles the charger-mode tile "Alternator charger", not "Charger mode").
                text = tile.options["label"]
                    ?: reading?.label
                    ?: boundKey.substringAfter(":").replace('_', ' ').uppercase(),
                scale = scale,
            )

            Spacer(modifier = Modifier.height(12.dp))

            if (reading == null) {
                SkeletonBlock(width = 120, height = 16)
            } else {
                val labelKey = "valueLabel.${reading.value.toInt()}"
                val stateLabel = tile.options[labelKey] ?: ReadingFormat.value(reading.value)
                Text(
                    text = stateLabel,
                    style = TextStyle(
                        fontFamily = FontFamily.Default,
                        fontWeight = FontWeight.Medium,
                        fontSize = scale.statusFontSize,
                        letterSpacing = (-0.005).sp,
                        color = stateColor,
                    ),
                )
            }
        }
    }
}

/**
 * A mono numeric value with its unit baseline-aligned beside it, the single
 * number-rendering primitive shared by every tile (phone and tablet, hero,
 * throughput, metrics). One place owns the JetBrains-Mono + tabular + baseline
 * treatment so the figures read identically everywhere.
 */
@Composable
fun MonoValue(
    value: String,
    valueFontSize: TextUnit,
    valueColor: Color,
    unit: String? = null,
    unitFontSize: TextUnit = (valueFontSize.value * 0.42f).sp,
    unitColor: Color = LocalWattsonColors.current.muted,
    valueWeight: FontWeight = FontWeight.Medium,
    letterSpacing: TextUnit = (-0.02).sp,
) {
    Row(verticalAlignment = Alignment.Bottom) {
        Text(
            text = value,
            style = TextStyle(
                fontFamily = WattsonMono,
                fontWeight = valueWeight,
                fontSize = valueFontSize,
                letterSpacing = letterSpacing,
                color = valueColor,
            ),
            modifier = Modifier.alignByBaseline(),
        )
        if (!unit.isNullOrBlank()) {
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = unit,
                style = TextStyle(fontFamily = WattsonMono, fontWeight = FontWeight.Normal, fontSize = unitFontSize, color = unitColor),
                modifier = Modifier.alignByBaseline(),
            )
        }
    }
}

/** Mono caps label for a tile, in muted color with wide letter spacing. */
@Composable
fun TileLabel(text: String, scale: TileScale = TileScale.Phone) {
    val colors = LocalWattsonColors.current
    Text(
        // Uppercased here so reading labels ("Input") render as the design's mono caps.
        text = text.uppercase(),
        style = TextStyle(
            fontFamily = WattsonMono,
            fontWeight = FontWeight.Normal,
            fontSize = scale.labelFontSize,
            letterSpacing = scale.labelLetterSpacing,
            color = colors.muted,
        ),
    )
}

/**
 * Shimmering skeleton placeholder block. A simple alpha-animated rounded Box
 * in surface-3 color; no third-party library required.
 */
@Composable
fun SkeletonBlock(width: Int, height: Int) {
    val colors = LocalWattsonColors.current
    val infiniteTransition = rememberInfiniteTransition(label = "skeleton")
    val alpha by infiniteTransition.animateFloat(
        initialValue = 0.4f,
        targetValue = 0.9f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 800, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "skeleton-alpha",
    )
    Box(
        modifier = Modifier
            .width(width.dp)
            .height(height.dp)
            .clip(skeletonShape)
            .alpha(alpha)
            .background(colors.surface3),
    )
}

