// Зебра, підсвічування різкого й псевдоколір поверх картинки у вікні (ui/Assist.kt) — відеокартою, шейдером Skia (SkSL).
// Кадр не міняється: ефір, пульт і вимірювач різкості отримують його чистим.
package ua.bmpcc.control.desktop

import org.jetbrains.skia.Canvas
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.RuntimeEffect
import org.jetbrains.skia.RuntimeShaderBuilder
import org.jetbrains.skia.SamplingMode
import ua.bmpcc.control.ui.Assist
import ua.bmpcc.control.ui.FALSE_BANDS
import ua.bmpcc.control.ui.TINTS

internal object AssistShader {
    /** Поріг різкості: слабка, середня, висока чутливість. Підібрано на кадрах зали 1280×720 із фокусом і без (23.12.2026): за порога
     *  0,09 у різкому кадрі світилося 7,1 % точок, у тому самому розфокусованому — 0,8 %. */
    private val EDGE = floatArrayOf(0.15f, 0.10f, 0.06f)

    private fun f(x: Float) = String.format(java.util.Locale.ROOT, "%.4f", x)

    // Різке: перепад яскравості на сусідніх точках не менший за 0,6 перепаду на відстані 3 точок — розмитий край, навіть
    // контрастний, наростає плавно й не проходить. Точка екрана буває більшою за точку кадру — тоді дивимось чотири місця в ній.
    private val code = """
        uniform shader img;
        uniform float2 org;
        uniform float k;
        uniform float zebra;
        uniform float stripe;
        uniform float edge;
        uniform float4 tint;
        uniform float colors;
        float luma(float2 p) { return float(dot(img.eval(p).rgb, half3(0.2126, 0.7152, 0.0722))); }
        float sharp(float2 q) {
            float2 p = floor(q) + 0.5;
            float c = 2.0 * luma(p);
            float near = max(abs(luma(p - float2(1, 0)) + luma(p + float2(1, 0)) - c), abs(luma(p - float2(0, 1)) + luma(p + float2(0, 1)) - c));
            if (near < edge) return 0.0;
            float far = max(abs(luma(p - float2(3, 0)) + luma(p + float2(3, 0)) - c), abs(luma(p - float2(0, 3)) + luma(p + float2(0, 3)) - c));
            return near > 0.6 * far ? 1.0 : 0.0;
        }
        half4 main(float2 at) {
            float2 p = (at - org) * k;
            float y = luma(p);
            half4 o = half4(0);
            if (colors > 0.5) {
                o = half4(half3(y), 1);
                ${FALSE_BANDS.joinToString("\n                ") { b -> "if (y >= ${f(b.from)} && y < ${f(b.to)}) o = half4(${f(b.color.red)}, ${f(b.color.green)}, ${f(b.color.blue)}, 1);" }}
            }
            if (edge > 0.0) {
                float s = sharp(p);
                if (k > 1.15) { float d = 0.25 * k; s = max(s, max(max(sharp(p + float2(-d, -d)), sharp(p + float2(d, -d))), max(sharp(p + float2(-d, d)), sharp(p + float2(d, d))))); }
                if (s > 0.0) o = half4(tint);
            }
            if (y >= zebra && fract((at.x + at.y) / stripe) < 0.5) o = half4(0, 0, 0, 0.8);
            return o;
        }
    """.trimIndent()

    private val effect by lazy { runCatching { RuntimeEffect.makeForShader(code) }.onFailure { System.err.println("assist shader: $it") }.getOrNull() }
    private val paint = Paint()

    /** Поверх уже намальованого кадру [img], що займає у вікні [x], [y], [w]×[h]; [dp] — скільки точок екрана в одному dp. */
    fun draw(c: Canvas, img: Image, x: Float, y: Float, w: Float, h: Float, a: Assist, dp: Float) {
        val fx = effect ?: return
        val src = img.makeShader(FilterTileMode.CLAMP, FilterTileMode.CLAMP, SamplingMode.LINEAR, null)
        val b = RuntimeShaderBuilder(fx)
        val t = TINTS[a.tint]
        b.child("img", src)
        b.uniform("org", x, y); b.uniform("k", img.width / w)
        b.uniform("zebra", if (a.zebra) minOf(a.from / 100f, 0.985f) else 9f)          // «100 %» — від 251 з 255: стиснення й шум не дають рівного білого
        b.uniform("stripe", 9f * dp)
        b.uniform("edge", if (a.focus) EDGE[a.sense - 1] else 0f)
        b.uniform("tint", t.red, t.green, t.blue, 1f)
        b.uniform("colors", if (a.falseColor) 1f else 0f)
        val s = b.makeShader(null)
        paint.shader = s
        c.drawRect(Rect.makeXYWH(x, y, w, h), paint)
        paint.shader = null
        s.close(); b.close(); src.close()
    }
}
