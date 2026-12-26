// Власні значки програми (контурні, 24×24), без бібліотек значків.
package ua.bmpcc.control.ui

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private val PATHS = mapOf(
    "control" to "M4 13a8 8 0 0 1 16 0M12 13l4-4M7 17h10",
    "camera" to "M3 8h4l2-3h6l2 3h4v11H3zM12 16.5a3.5 3.5 0 1 0 0-7 3.5 3.5 0 0 0 0 7z",
    "lens" to "M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18zM12 3l3 6M21 12h-7M15 21l-3-6M3 12h7M9 3l3 6",
    "monitor" to "M3 5h18v12H3zM8 21h8M12 17v4",
    "audio" to "M12 3a3 3 0 0 0-3 3v6a3 3 0 0 0 6 0V6a3 3 0 0 0-3-3zM5.5 11a6.5 6.5 0 0 0 13 0M12 17.5V21",
    "mute" to "M12 3a3 3 0 0 0-3 3v5M15 9V6a3 3 0 0 0-3-3M5.5 11a6.5 6.5 0 0 0 10.6 5M18.5 11a6.5 6.5 0 0 1-.6 2.8M12 17.5V21M4 4l16 16",
    "color" to "M12 3.5s6 6.4 6 10.5a6 6 0 0 1-12 0c0-4.1 6-10.5 6-10.5z",
    "media" to "M4 6h16v12H4zM8 6v12M16 6v12M4 10h4M4 14h4M16 10h4M16 14h4",
    "follow" to "M4 8V4h4M16 4h4v4M20 16v4h-4M8 20H4v-4M12 11.2a2.2 2.2 0 1 0 0-4.4 2.2 2.2 0 0 0 0 4.4zM7.8 17a4.2 4.2 0 0 1 8.4 0",
    "head" to "M12 3v18M3 12h18M12 3 9.5 5.5M12 3l2.5 2.5M12 21l-2.5-2.5M12 21l2.5-2.5M3 12l2.5-2.5M3 12l2.5 2.5M21 12l-2.5-2.5M21 12l-2.5 2.5",
    "system" to "M12 8.5a3.5 3.5 0 1 0 0 7 3.5 3.5 0 0 0 0-7zM12 2.5v3M12 18.5v3M2.5 12h3M18.5 12h3M5.3 5.3l2.1 2.1M16.6 16.6l2.1 2.1M5.3 18.7l2.1-2.1M16.6 7.4l2.1-2.1",
    "help" to "M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18zM9.6 9.3a2.5 2.5 0 1 1 3.4 2.3c-.6.3-1 .8-1 1.5v.6M12 17h.01",
    "more" to "M5 12h.01M12 12h.01M19 12h.01",
    "power" to "M12 3v8M6.4 6.6a8 8 0 1 0 11.2 0",
    "settings" to "M4 7h10M18 7h2M4 17h4M12 17h8M14 4v6M8 14v6",
    "refresh" to "M20 11a8 8 0 1 0-2.3 5.7M20 5v6h-6",
    "minus" to "M6 12h12", "plus" to "M6 12h12M12 6v12",
    "left2" to "M11 7l-5 5 5 5M18 7l-5 5 5 5", "left" to "M14 7l-5 5 5 5", "right" to "M10 7l5 5-5 5", "right2" to "M6 7l5 5-5 5M13 7l5 5-5 5",
    "zebra" to "M4 20 20 4M4 14 14 4M10 20 20 10M4 8 8 4M16 20l4-4",
    "peak" to "M3 12h4l2-6 3 12 3-9 2 3h4",
    "palette" to "M12 3a9 9 0 0 0 0 18c1.4 0 2-1 2-2s-1-1.5-1-2.5 1-1.5 2-1.5h2a4 4 0 0 0 4-4c0-4.4-4-8-9-8zM7.5 11h.01M10 7h.01M15 7h.01",
    "grid" to "M4 4h16v16H4zM9.3 4v16M14.7 4v16M4 9.3h16M4 14.7h16",
    "frame" to "M4 8V4h4M16 4h4v4M20 16v4h-4M8 20H4v-4",
    "info" to "M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18zM12 11v6M12 7.5h.01",
    "check" to "M5 12.5l4.5 4.5L19 7.5",
    "search" to "M10.5 17a6.5 6.5 0 1 0 0-13 6.5 6.5 0 0 0 0 13zM15.5 15.5 20 20",
    "video" to "M3 7h12v10H3zM15 10.5l6-3v9l-6-3",
    "cast" to "M12 12.5a1.5 1.5 0 1 0 0-3 1.5 1.5 0 0 0 0 3zM12 13v8M8.8 14.2a4.5 4.5 0 0 1 0-6.4M15.2 7.8a4.5 4.5 0 0 1 0 6.4M6 17a8.5 8.5 0 0 1 0-12M18 5a8.5 8.5 0 0 1 0 12",
    "lock" to "M6 11h12v9H6zM8.5 11V8a3.5 3.5 0 0 1 7 0v3",
    "unlock" to "M6 11h12v9H6zM8.5 11V8a3.5 3.5 0 0 1 6.8-1.2",
    "layers" to "M12 4 3 9l9 5 9-5zM3 14l9 5 9-5",
    "split" to "M3 5h18v14H3zM14.5 5v14",
    "blocks" to "M4 4h7v7H4zM13 4h7v4h-7zM13 11h7v9h-7zM4 13h7v7H4z",
    "x" to "M7 7l10 10M17 7 7 17",
    "trash" to "M4.5 7h15M9.5 7V4.5h5V7M6.5 7l1 13h9l1-13M10.2 11v5.5M13.8 11v5.5",
    "corner" to "M20 9 9 20M20 15l-5 5",
    "globe" to "M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18zM3 12h18M12 3c2.5 2.5 3.5 5.5 3.5 9s-1 6.5-3.5 9c-2.5-2.5-3.5-5.5-3.5-9s1-6.5 3.5-9z",
)

private val cache = HashMap<String, ImageVector>()

fun vec(name: String, stroke: Float = 1.9f): ImageVector = cache.getOrPut("$name/$stroke") {
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).addPath(
        pathData = addPathNodes(PATHS[name] ?: ""), fill = null, stroke = SolidColor(Color.White),
        strokeLineWidth = if (name == "more") 3.2f else stroke, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
    ).build()
}

@Composable
fun Ico(name: String, tint: Color = Pal.text, size: Dp = 22.dp, modifier: Modifier = Modifier) =
    Icon(vec(name), contentDescription = null, tint = tint, modifier = modifier.size(size))
