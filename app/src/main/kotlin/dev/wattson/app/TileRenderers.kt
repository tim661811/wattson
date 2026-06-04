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
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
) {
    when (tile.type) {
        "number" -> NumberTile(tile, readingsByKey, deviceStateForTile, modifier)
        "status" -> StatusTile(tile, readingsByKey, deviceStateForTile, modifier)
        // Unknown type: render nothing so imported dashboards from future versions degrade
        // gracefully.
        else -> {}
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
            .padding(14.dp),
    ) {
        Column {
            TileLabel(reading?.label ?: boundKey.substringAfter(":").replace('_', ' ').uppercase())

            Spacer(modifier = Modifier.height(8.dp))

            if (reading == null) {
                SkeletonBlock(width = 100, height = 28)
            } else {
                val formattedValue = if (reading.unit == "min") {
                    ReadingFormat.minutes(reading.value)
                } else {
                    ReadingFormat.value(reading.value)
                }
                Row {
                    Text(
                        text = formattedValue,
                        style = TextStyle(
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Medium,
                            fontSize = 30.sp,
                            letterSpacing = (-0.02).sp,
                            color = valueColor,
                        ),
                    )
                    if (reading.unit.isNotBlank() && reading.unit != "min") {
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = reading.unit,
                            style = TextStyle(
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Normal,
                                fontSize = 13.sp,
                                color = colors.muted,
                            ),
                        )
                    }
                }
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
            .padding(14.dp),
    ) {
        Column {
            TileLabel(reading?.label ?: boundKey.substringAfter(":").replace('_', ' ').uppercase())

            Spacer(modifier = Modifier.height(8.dp))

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
                        fontSize = 18.sp,
                        letterSpacing = (-0.005).sp,
                        color = stateColor,
                    ),
                )
            }
        }
    }
}

/** Mono caps label for a tile, in muted color with wide letter spacing. */
@Composable
fun TileLabel(text: String) {
    val colors = LocalWattsonColors.current
    Text(
        text = text,
        style = TextStyle(
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Normal,
            fontSize = 10.sp,
            letterSpacing = 1.4.sp,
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

/**
 * Mono label text rendered in a given color, used for tag/badge overlays on
 * tile headers.
 */
@Composable
fun TileTag(text: String, textAlign: TextAlign = TextAlign.Start) {
    val colors = LocalWattsonColors.current
    Text(
        text = text,
        style = TextStyle(
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Normal,
            fontSize = 10.sp,
            letterSpacing = 1.4.sp,
            color = colors.muted,
            textAlign = textAlign,
        ),
    )
}

/** Fills the row width so that label and badge sit at opposite ends. */
@Composable
fun TileLabelRow(
    label: String,
    badge: (@Composable () -> Unit)? = null,
) {
    if (badge == null) {
        TileLabel(label)
    } else {
        Row(modifier = Modifier.fillMaxWidth()) {
            TileLabel(label)
            Spacer(modifier = Modifier.weight(1f))
            badge()
        }
    }
}
