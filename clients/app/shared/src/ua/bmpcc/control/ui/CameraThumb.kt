// Мініатюра підключеної камери: схематичні малюнки моделей (shared/res/cams/<id>.png — ті самі, що у вебі clients/web/cams/; робить їх
// clients/tools/cams/draw.py). id — з бази моделей моста (/api/limits).
package ua.bmpcc.control.ui

import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Розкодувати PNG/JPEG — задає кожна система (Mac/Windows — Skia, Android — BitmapFactory). */
object ImageCodec { var decode: (ByteArray) -> ImageBitmap? = { null } }

private val cache = HashMap<String, ImageBitmap?>()
fun cameraImage(id: String): ImageBitmap? = cache.getOrPut(id) {
    if (id.isEmpty() || id == "generic") null
    else runCatching { ImageCodec::class.java.getResourceAsStream("/cams/$id.png")?.use { ImageCodec.decode(it.readBytes()) } }.getOrNull()
}

@Composable
fun CameraThumb(id: String, modifier: Modifier) {
    val img = remember(id) { cameraImage(id) } ?: return
    // малюнок на білому тлі — світла скруглена плашка (як картка товару)
    Image(img, contentDescription = null, modifier = modifier.clip(RoundedCornerShape(6.dp)).background(Color.White).padding(2.dp), contentScale = ContentScale.Fit)
}

/** Апаратні кнопки (Android): запис кнопками гучності — коли ввімкнено в «Пристрій». */
object HardKeys {
    var supported = false                       // Android ставить true — тоді в «Пристрій» є перемикач
    var onVolume: (() -> Boolean)? = null       // true — натискання забрали (запис), інакше — звичайна гучність
}
