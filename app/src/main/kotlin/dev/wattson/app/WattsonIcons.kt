package dev.wattson.app

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * The handful of line icons the design uses (Material Symbols outlines), built
 * inline rather than pulling the full material-icons-extended artifact for
 * three glyphs.
 */
object WattsonIcons {
    val Bluetooth: ImageVector by lazy {
        materialStyleIcon(
            name = "Bluetooth",
            pathData = "M17.71,7.71L12,2h-1v7.59L6.41,5L5,6.41L10.59,12L5,17.59L6.41,19L11,14.41V22h1" +
                "l5.71,-5.71l-4.3,-4.29L17.71,7.71zM13,5.83l1.88,1.88L13,9.59V5.83zM14.88,16.29" +
                "L13,18.17v-3.76L14.88,16.29z",
        )
    }

    val Bell: ImageVector by lazy {
        materialStyleIcon(
            name = "Bell",
            pathData = "M12,22c1.1,0 2,-0.9 2,-2h-4C10,21.1 10.89,22 12,22zM18,16v-5c0,-3.07 -1.64,-5.64" +
                " -4.5,-6.32V4c0,-0.83 -0.67,-1.5 -1.5,-1.5S10.5,3.17 10.5,4v0.68C7.63,5.36 6,7.92" +
                " 6,11v5l-2,2v1h16v-1L18,16z",
        )
    }

    val Bolt: ImageVector by lazy {
        materialStyleIcon(
            name = "Bolt",
            pathData = "M11,21h-1l1,-7H7.5c-0.88,0 -0.33,-0.75 -0.31,-0.78C8.48,10.94 10.42,7.54" +
                " 13.01,3h1l-1,7h3.51c0.4,0 0.62,0.19 0.4,0.66C12.97,17.55 11,21 11,21z",
        )
    }

    private fun materialStyleIcon(name: String, pathData: String): ImageVector =
        ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).addPath(
            pathData = addPathNodes(pathData),
            fill = SolidColor(Color.White),
        ).build()
}
