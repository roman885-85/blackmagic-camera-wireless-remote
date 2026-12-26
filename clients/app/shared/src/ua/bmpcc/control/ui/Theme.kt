// Власний вигляд програми: темна «пультова» палітра з бірюзовим акцентом і бурштиновими підказками.
package ua.bmpcc.control.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import ua.bmpcc.control.core.Lang
import ua.bmpcc.control.core.T

object Pal {
    val bg = Color(0xFF0A0C0F)
    val panel = Color(0xFF13171C)
    val panel2 = Color(0xFF1A1F26)
    val panel3 = Color(0xFF232933)
    val line = Color(0xFF2A313C)
    val text = Color(0xFFE9ECF1)
    val dim = Color(0xFF8D96A6)
    val faint = Color(0xFF586071)
    val accent = Color(0xFF2EC4B6)       // бірюза — активне, значення
    val accentDim = Color(0xFF1B6F68)
    val amber = Color(0xFFF2B33D)        // підказки, «з минулого підключення»
    val rec = Color(0xFFE5303A)
    val ok = Color(0xFF39C27A)
}

object Ui {
    var lang by mutableStateOf(Lang.UK)
}

fun tr(t: T): String = t(Ui.lang)

private val scheme = darkColorScheme(
    primary = Pal.accent, onPrimary = Color(0xFF00201D), secondary = Pal.amber, onSecondary = Color.Black,
    background = Pal.bg, onBackground = Pal.text, surface = Pal.panel, onSurface = Pal.text,
    surfaceVariant = Pal.panel2, onSurfaceVariant = Pal.dim, outline = Pal.line, error = Pal.rec,
    surfaceContainer = Pal.panel, surfaceContainerHigh = Pal.panel2, surfaceContainerHighest = Pal.panel3,
)

private val type = Typography(
    titleLarge = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp),
    bodyLarge = TextStyle(fontSize = 15.sp),
    bodyMedium = TextStyle(fontSize = 14.sp),
    bodySmall = TextStyle(fontSize = 12.5.sp),
    labelLarge = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
)

@Composable
fun AppTheme(content: @Composable () -> Unit) = MaterialTheme(colorScheme = scheme, typography = type, content = content)
