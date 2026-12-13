package com.kirillshybaiev.dailytracker

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.delay

// ═══════════════ Backdrop ═══════════════

val LocalGlass = compositionLocalOf { Glass(on = false) }
val LocalBackdrop = compositionLocalOf<Backdrop?> { null }

class Backdrop(val layer: GraphicsLayer) {
    var coords: LayoutCoordinates? = null
}

@Composable
fun rememberBackdrop(): Backdrop {
    val layer = rememberGraphicsLayer()
    return remember(layer) { Backdrop(layer) }
}

@Composable
fun Modifier.backdropSource(b: Backdrop): Modifier {
    if (!LocalGlass.current.on || Build.VERSION.SDK_INT < 31) return this
    return this.onGloballyPositioned { b.coords = it }.drawWithContent {
        b.layer.record { this@drawWithContent.drawContent() }
        drawLayer(b.layer)
    }
}

// ═══════════════ Ambient ═══════════════

class Ambient(val image: ImageBitmap) {
    var page: LayoutCoordinates? = null
    val shader: BitmapShader by lazy {
        BitmapShader(image.asAndroidBitmap(), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            if (Build.VERSION.SDK_INT >= 33) filterMode = BitmapShader.FILTER_MODE_LINEAR
        }
    }
}

val LocalAmbient = compositionLocalOf<Ambient?> { null }

class ScreenGate { var open = true }

val LocalGate = staticCompositionLocalOf { ScreenGate() }

private const val AMBIENT_W = 108
private const val AMBIENT_H = 240
private const val PARALLAX_DP = 24f

private fun turnHue(c: Color, degrees: Float): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(c.toArgb(), hsv)
    return Color(android.graphics.Color.HSVToColor(floatArrayOf((hsv[0] + degrees + 360f) % 360f, hsv[1].coerceAtLeast(0.35f), hsv[2])))
}

private fun paintAmbient(base: Color, accent: Color, dark: Boolean, strength: Float, style: Int): ImageBitmap {
    val bmp = Bitmap.createBitmap(AMBIENT_W, AMBIENT_H, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bmp)
    canvas.drawColor(base.toArgb())
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    val k = strength * if (dark) 0.5f else 0.36f
    val plain = if (dark) Color.White else Color(0xFF7C8AA5)
    val spots = if (style == BACKDROP_SOFT) listOf(
        Triple(Offset(0.15f, -0.04f), plain, k * 0.36f),
        Triple(Offset(0.95f, 0.5f), plain, k * 0.2f),
        Triple(Offset(0.1f, 1.02f), plain, k * 0.26f)
    ) else listOf(
        Triple(Offset(0.95f, 0.1f), accent, k),
        Triple(Offset(0.0f, 0.42f), turnHue(accent, 46f), k * 0.8f),
        Triple(Offset(0.9f, 0.7f), turnHue(accent, -38f), k * 0.75f),
        Triple(Offset(0.1f, 0.98f), accent, k * 0.6f)
    )
    spots.forEach { (at, c, a) ->
        val x = at.x * AMBIENT_W
        val y = at.y * AMBIENT_H
        val r = AMBIENT_W * if (style == BACKDROP_SOFT) 1.15f else 0.85f
        paint.shader = android.graphics.RadialGradient(
            x, y, r, intArrayOf(c.copy(alpha = a).toArgb(), c.copy(alpha = a * 0.4f).toArgb(), c.copy(alpha = 0f).toArgb()),
            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawCircle(x, y, r, paint)
    }
    return bmp.asImageBitmap()
}

@Composable
fun rememberAmbient(): Ambient? {
    val g = LocalGlass.current
    val cs = MaterialTheme.colorScheme
    val dark = isDarkUi()
    val style = if (cs.background == Color.Black) g.styleBlack else g.style
    if (!g.on || g.ambient == 0 || style == BACKDROP_OFF || Build.VERSION.SDK_INT < 33) return null
    return remember(g.ambient, style, cs.background, cs.primary, dark) {
        Ambient(paintAmbient(cs.background, cs.primary, dark, g.ambient / 100f, style))
    }
}

@Composable
fun BoxScope.AmbientLayer(a: Ambient?) {
    if (a == null) return
    Box(Modifier.matchParentSize().clipToBounds().onGloballyPositioned { a.page = it }) {
        Box(
            Modifier.matchParentSize().layout { m, c ->
                val pad = PARALLAX_DP.dp.roundToPx()
                val pl = m.measure(Constraints.fixed(c.maxWidth + pad * 2, c.maxHeight + pad * 2))
                layout(c.maxWidth, c.maxHeight) { pl.place(-pad, -pad) }
            }.graphicsLayer {
                val s = GlassMotion.shift * PARALLAX_DP.dp.toPx()
                translationX = -s.x
                translationY = -s.y
                compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen
            }.drawBehind {
                val pad = PARALLAX_DP.dp.roundToPx().toFloat()
                val page = Size(size.width - pad * 2, size.height - pad * 2)
                var done = false
                translate(pad, pad) {
                    if (Build.VERSION.SDK_INT >= 33) drawIntoCanvas { done = AmbientShader.draw(it.nativeCanvas, a, page, pad) }
                }
                if (!done) drawImage(a.image, dstSize = IntSize(size.width.toInt(), size.height.toInt()))
            }
        )
    }
}

// ═══════════════ Motion ═══════════════

object GlassMotion {
    private const val MAX_TURN = 110f
    private const val ROLL_GAIN = 2.6f
    private const val LEAN_GAIN = 1.4f
    private const val FULL_LEAN = 20f
    private const val SMOOTH = 0.2f
    private const val REST_PULL = 0.008f
    private const val TURN_STEP = 2f
    private const val SHIFT_STEP = 0.03f

    private var turnState by mutableIntStateOf(0)
    private var shiftState by mutableStateOf(Offset.Zero)
    private var holdUntil = 0L
    private var roll = 0f
    private var pitch = 0f
    private var rest = Float.NaN
    val turn: Int get() = turnState
    val shift: Offset get() = shiftState

    fun hold(ms: Long = 350L) { holdUntil = SystemClock.uptimeMillis() + ms }

    fun reset() {
        turnState = 0
        shiftState = Offset.Zero
        rest = Float.NaN
    }

    fun gravity(x: Float, y: Float, z: Float, now: Long) {
        val r = Math.toDegrees(atan2(x.toDouble(), kotlin.math.sqrt((y * y + z * z).toDouble()))).toFloat()
        val p = Math.toDegrees(atan2(y.toDouble(), z.toDouble())).toFloat()
        if (rest.isNaN()) { rest = p; pitch = p; roll = r }
        roll += (r - roll) * SMOOTH
        pitch += (p - pitch) * SMOOTH
        rest += (p - rest) * REST_PULL
        if (now < holdUntil) return
        val lean = pitch - rest
        val nextTurn = (-(roll * ROLL_GAIN) - lean * LEAN_GAIN).coerceIn(-MAX_TURN, MAX_TURN)
        if (kotlin.math.abs(nextTurn - turnState) >= TURN_STEP) turnState = nextTurn.roundToInt()
        val next = Offset((roll / FULL_LEAN).coerceIn(-1f, 1f), (lean / FULL_LEAN).coerceIn(-1f, 1f))
        if ((next - shiftState).getDistance() > SHIFT_STEP) shiftState = next
    }
}

@Composable
fun TiltSensor(on: Boolean) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    DisposableEffect(on, owner) {
        val manager = ctx.getSystemService(android.hardware.SensorManager::class.java)
        val sensor = if (on) manager?.getDefaultSensor(android.hardware.Sensor.TYPE_GRAVITY) else null
        val listener = object : android.hardware.SensorEventListener {
            override fun onSensorChanged(e: android.hardware.SensorEvent) = GlassMotion.gravity(e.values[0], e.values[1], e.values[2], SystemClock.uptimeMillis())
            override fun onAccuracyChanged(s: android.hardware.Sensor?, accuracy: Int) = Unit
        }
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && sensor != null) manager?.registerListener(listener, sensor, TILT_PERIOD_US)
            if (event == Lifecycle.Event.ON_PAUSE) manager?.unregisterListener(listener)
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            manager?.unregisterListener(listener)
            GlassMotion.reset()
        }
    }
}

private const val TILT_PERIOD_US = 33_000

// ═══════════════ Lens ═══════════════

private const val GLASS_BASE = """
uniform float2 size;
uniform float4 radii;
uniform float depth;
uniform float dispersion;
uniform float2 dir;
uniform float power;
uniform float splay;
uniform float4 tint;
uniform float px;
uniform float shade;
uniform float shine;
uniform float3 glow;

float bloomAt(float2 p, float2 h) {
    float reach = max(min(min(h.x * 1.3, h.y * 2.2), 420.0 * px / 2.6), 1.0);
    float2 a = (p - dir * h * 0.85) / reach;
    float2 b = (p + dir * h * 0.95) / reach;
    float u = max(1.0 - 0.32 * dot(a, a), 0.0);
    float v = max(1.0 - 0.32 * dot(b, b), 0.0);
    return u * u * u + 0.5 * v * v * v;
}

float cornerOf(float2 p) {
    return p.x < 0.0 ? (p.y < 0.0 ? radii.x : radii.w) : (p.y < 0.0 ? radii.y : radii.z);
}

float distanceTo(float2 p, float2 h, float r) {
    float2 q = abs(p) - h + r;
    return min(max(q.x, q.y), 0.0) + length(max(q, float2(0.0))) - r;
}

float2 normalAt(float2 p, float2 h, float r) {
    float2 s = float2(p.x < 0.0 ? -1.0 : 1.0, p.y < 0.0 ? -1.0 : 1.0);
    float2 q = abs(p) - h + r;
    if (max(q.x, q.y) > 0.0) {
        float2 m = max(q, float2(0.0));
        return s * m / max(length(m), 0.0001);
    }
    return q.x > q.y ? float2(s.x, 0.0) : float2(0.0, s.y);
}
"""

private const val ADAPT_AGSL = """
float adapted(float l) {
    float need = night > 0.5 ? smoothstep(0.22, 0.75, l) : 1.0 - smoothstep(0.3, 0.8, l);
    return clamp(tint.a + (1.0 - tint.a) * 0.45 * need * smoothstep(0.12, 0.4, tint.a), 0.0, 1.0);
}
"""

private const val TONE_AGSL = """
uniform shader content;
uniform float4 tint;
uniform float saturation;
uniform float night;
""" + ADAPT_AGSL + """
half4 main(float2 xy) {
    float3 k = float3(content.eval(xy).rgb);
    float l = dot(k, float3(0.2126, 0.7152, 0.0722));
    k = mix(mix(float3(l), k, saturation), tint.rgb, adapted(l));
    return half4(half3(clamp(k, float3(0.0), float3(1.0))), 1.0);
}
"""

private const val GLASS_AGSL = GLASS_BASE + """
uniform shader content;
uniform float bend;
uniform float saturation;
uniform float wash;
uniform float night;
uniform float2 corner;
""" + ADAPT_AGSL + """
half4 main(float2 xy) {
    float2 h = size * 0.5;
    float2 p = xy + corner - h;
    float r = cornerOf(p);
    float d = distanceTo(p, h, r);
    float cover = clamp(0.5 - d, 0.0, 1.0);
    if (cover <= 0.0) return half4(0.0);
    float bloom = shine > 0.0 ? clamp(bloomAt(p, h) * shine, 0.0, 0.9) : 0.0;
    if (d < -depth) {
        float3 plain = float3(content.eval(xy).rgb);
        float pl = dot(plain, float3(0.2126, 0.7152, 0.0722));
        plain = mix(float3(pl), plain, saturation);
        plain = mix(mix(plain, tint.rgb, adapted(pl)), glow, bloom);
        return half4(half3(clamp(plain, float3(0.0), float3(1.0))), 1.0);
    }

    float2 n = normalAt(p, h, min(max(r, depth), min(h.x, h.y)));
    float t = clamp(1.0 + d / depth, 0.0, 1.0);
    float lens = 1.0 - sqrt(max(1.0 - t * t, 0.0));
    float2 o = -n * lens * bend;

    half4 c = content.eval(xy + o);
    if (dispersion > 0.0 && lens > 0.002) {
        float2 e = o * dispersion;
        c.r = content.eval(xy + o + e).r;
        c.b = content.eval(xy + o - e).b;
    }

    float3 k = float3(c.rgb);
    float l = dot(k, float3(0.2126, 0.7152, 0.0722));
    k = mix(float3(l), k, saturation);
    float3 edgeLight = mix(float3(1.0), clamp(k * 1.8 + 0.25, float3(0.0), float3(1.0)), 0.5);
    k = mix(k, tint.rgb, adapted(l));

    float facing = dot(n, dir);
    float sharp = mix(6.0, 0.7, splay);
    float front = pow(max(facing, 0.0), sharp);
    float back = pow(max(-facing, 0.0), sharp);
    float under = pow(max(-facing, 0.0), 1.3);
    float rim = smoothstep(-1.6 * px, 0.0, d);
    float soft = t * t * mix(0.35, 1.0, splay);
    float bounce = mix(0.16, 0.5, night);
    k += edgeLight * (rim * (front + bounce * back + 0.1) * 0.85 + soft * (front * 0.2 + back * 0.08 * night) * wash) * power;
    k -= shade * (rim * (0.1 + 0.5 * under) + t * t * 0.38 * under);
    k = mix(k, glow, bloom);
    k = clamp(k, float3(0.0), float3(1.0));
    return half4(half3(k * cover), half(cover));
}
"""

private const val AMBIENT_AGSL = """
uniform shader ambient;
uniform float2 fit;

float grain(float2 p) { return fract(52.9829189 * fract(dot(p, float2(0.06711056, 0.00583715)))); }

half4 main(float2 xy) {
    float3 c = float3(ambient.eval(xy * fit).rgb) + (grain(xy) - 0.5) / 255.0;
    return half4(half3(clamp(c, float3(0.0), float3(1.0))), 1.0);
}
"""

private const val SURFACE_AGSL = GLASS_BASE + """
uniform float accent;
uniform shader ambient;
uniform float2 origin;
uniform float2 fit;
uniform float bend;
uniform float seen;
uniform float night;

float grain(float2 p) { return fract(52.9829189 * fract(dot(p, float2(0.06711056, 0.00583715)))); }

half4 main(float2 xy) {
    float2 h = size * 0.5;
    float2 p = xy - h;
    float r = cornerOf(p);
    float d = distanceTo(p, h, r);
    float cover = clamp(0.5 - d, 0.0, 1.0);
    if (cover <= 0.0) return half4(0.0);
    float bloom = shine > 0.0 ? clamp(bloomAt(p, h) * shine, 0.0, 0.9) : 0.0;

    float2 n = float2(0.0);
    float t = 0.0;
    float lens = 0.0;
    if (d > -depth) {
        n = normalAt(p, h, min(max(r, depth), min(h.x, h.y)));
        t = clamp(1.0 + d / depth, 0.0, 1.0);
        lens = 1.0 - sqrt(max(1.0 - t * t, 0.0));
    }

    float3 k = tint.rgb;
    float fa = tint.a;
    float3 edgeLight = float3(1.0);
    if (seen > 0.5) {
        float2 o = -n * lens * bend;
        float2 at = (xy + origin + o) * fit;
        float3 bg = float3(ambient.eval(at).rgb);
        if (lens > 0.002 && dispersion > 0.0) {
            float2 e = o * dispersion * 0.8 * fit;
            bg.r = float(ambient.eval(at + e).r);
            bg.b = float(ambient.eval(at - e).b);
        }
        float l = dot(bg, float3(0.2126, 0.7152, 0.0722));
        float need = night > 0.5 ? smoothstep(0.12, 0.5, l) : 1.0 - smoothstep(0.45, 0.9, l);
        edgeLight = mix(float3(1.0), clamp(bg * 2.2 + 0.2, float3(0.0), float3(1.0)), 0.55);
        k = mix(bg, tint.rgb, clamp(tint.a + (1.0 - tint.a) * 0.4 * need, 0.0, 1.0));
        fa = 1.0;
    }
    float noise = (grain(xy + origin) - 0.5) / 255.0 * seen;
    if (d <= -depth) {
        float3 plain = k * fa * (1.0 - bloom) + glow * bloom + noise;
        float pa = fa + bloom * (1.0 - fa);
        return half4(half3(clamp(plain, float3(0.0), float3(pa))), half(pa));
    }

    float facing = dot(n, dir);
    float sharp = mix(6.0, 0.7, splay);
    float front = pow(max(facing, 0.0), sharp);
    float back = pow(max(-facing, 0.0), sharp);
    float under = pow(max(-facing, 0.0), 1.3);

    float w = 1.5 * px;
    float3 rainbow = float3(0.5) + 0.5 * cos(6.2832 * (float3(facing * 0.7 + n.x * 0.4) + float3(0.0, 0.33, 0.67)));
    float edge = smoothstep(-w, 0.0, d);
    float3 rim = edge * mix(float3(1.0), rainbow * 1.35, dispersion * 0.55) * edgeLight;
    float soft = t * t * mix(0.35, 1.0, splay);
    float bounce = mix(0.12, 0.45, night);
    float3 light = rim * (front + bounce * back + 0.07) * mix(0.6, 0.85, accent);
    light += edgeLight * (soft * (front * mix(0.09, 0.24, accent) + back * mix(0.03, 0.07, accent) * night));
    light *= power;

    float3 raised = k + (1.0 - k) * t * t * front * 0.3 * power - k * t * t * under * 0.13;
    k = mix(k, raised, mix(0.45, 1.0, accent));
    k -= shade * (edge * (0.1 + 0.5 * under) + t * t * 0.24 * under);

    float la = max(light.r, max(light.g, light.b));
    float a = clamp(fa + la * (1.0 - fa), 0.0, 1.0);
    float3 c = clamp(clamp(k, float3(0.0), float3(1.0)) * fa + light, float3(0.0), float3(a));
    c = c * (1.0 - bloom) + glow * bloom + noise;
    a = a + bloom * (1.0 - a);
    c = clamp(c, float3(0.0), float3(a));
    return half4(half3(c * cover), half(a * cover));
}
"""

private const val BEND_DP = 68f
private const val DEPTH_DP = 30f
private const val FROST_DP = 22f
private const val PANEL_FROST = 0.3f
private const val PANEL_TINT = 0.6f
private const val RANGE_TINT = 0.46f
private const val LIGHT_THEME_TINT = 0.6f
private const val SURFACE_DEPTH_DP = 22f
private const val SURFACE_BEND_DP = 54f
private const val OFF_SHINE = 0.5f
private const val CONTENT_LIGHT = 0.25f
private const val CONTENT_BEND = 0.15f
private const val CONTENT_DEPTH = 0.6f
private const val CARD_FILL_DARK = 0.58f
private const val CARD_FILL_LIGHT = 0.5f

private fun lightDirection(angle: Int): Offset {
    val a = Math.toRadians(angle.toDouble())
    return Offset(sin(a).toFloat(), -cos(a).toFloat())
}

private data class LensSpec(
    val size: Size, val radii: List<Float>, val glass: Glass, val tint: Color, val alpha: Float,
    val panel: Boolean, val dark: Boolean, val density: Float, val lens: Boolean = false, val glow: Color = Color.White, val turn: Int = 0,
    val edge: Boolean = false, val corner: Offset = Offset.Zero
) {
    val frost: Float get() = when {
        lens -> 0f
        panel -> PANEL_FROST + (1f - PANEL_FROST) * glass.frost / 100f
        else -> glass.frost / 100f
    } * FROST_DP * density
    val blurred: Boolean get() = frost >= 0.5f
    val step: Int get() = when { frost < 4f -> 1; frost < 12f -> 2; else -> 4 }
    val bleed: Int get() = if (!blurred) 0 else ceil(frost * 2f / step).toInt() * step
}

@RequiresApi(33)
private object LensShader {
    private val shader: RuntimeShader? by lazy {
        runCatching { RuntimeShader(GLASS_AGSL) }.onFailure { Log.e("Glass", "Shader not supported on this device", it) }.getOrNull()
    }

    fun effect(s: LensSpec): RenderEffect? {
        val shader = shader ?: return null
        val g = s.glass
        val least = min(s.size.width, s.size.height)
        val depth = (g.depth / 100f * DEPTH_DP * s.density).coerceIn(1f, (least * (if (s.lens) 0.3f else 0.5f)).coerceAtLeast(1f))
        val bend = min(g.refraction / 100f * BEND_DP * s.density, least * (if (s.lens) 0.3f else 0.8f))
        val dir = lightDirection(g.angle + s.turn)
        shader.setFloatUniform("night", if (s.dark) 1f else 0f)
        shader.setFloatUniform("size", s.size.width, s.size.height)
        shader.setFloatUniform("radii", s.radii.toFloatArray())
        shader.setFloatUniform("depth", depth)
        shader.setFloatUniform("bend", bend)
        shader.setFloatUniform("dispersion", g.dispersion / 100f * (if (s.lens) 0.35f else 0.6f))
        shader.setFloatUniform("dir", dir.x, dir.y)
        shader.setFloatUniform("power", g.light / 100f * (if (s.dark) 0.75f else 1f))
        shader.setFloatUniform("splay", g.splay / 100f)
        shader.setFloatUniform("corner", s.corner.x, s.corner.y)
        shader.setFloatUniform("tint", s.tint.red, s.tint.green, s.tint.blue, if (s.edge) 0f else s.alpha)
        shader.setFloatUniform("saturation", if (s.edge) 1f else if (s.dark) 1.25f else 1.6f)
        shader.setFloatUniform("wash", if (s.dark) 1f else 0.35f)
        shader.setFloatUniform("shine", 0f)
        shader.setFloatUniform("glow", s.glow.red, s.glow.green, s.glow.blue)
        shader.setFloatUniform("px", s.density)
        shader.setFloatUniform("shade", if (s.dark) 0.05f else 0.2f)
        return RenderEffect.createRuntimeShaderEffect(shader, "content")
    }
}

@RequiresApi(33)
private object ToneShader {
    private val shader: RuntimeShader? by lazy {
        runCatching { RuntimeShader(TONE_AGSL) }.onFailure { Log.e("Glass", "Shader not supported on this device", it) }.getOrNull()
    }

    fun over(inner: RenderEffect?, s: LensSpec): RenderEffect? {
        val shader = shader ?: return inner
        shader.setFloatUniform("tint", s.tint.red, s.tint.green, s.tint.blue, s.alpha)
        shader.setFloatUniform("saturation", if (s.dark) 1.25f else 1.6f)
        shader.setFloatUniform("night", if (s.dark) 1f else 0f)
        val tone = RenderEffect.createRuntimeShaderEffect(shader, "content")
        return if (inner == null) tone else RenderEffect.createChainEffect(tone, inner)
    }
}

@RequiresApi(33)
private object SurfaceShader {
    private val shader: RuntimeShader? by lazy {
        runCatching { RuntimeShader(SURFACE_AGSL) }.onFailure { Log.e("Glass", "Shader not supported on this device", it) }.getOrNull()
    }
    private val paint = android.graphics.Paint()
    private val blank by lazy {
        BitmapShader(Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    }

    fun draw(
        canvas: android.graphics.Canvas, look: GlassLook, color: Color, w: Float, h: Float, radii: FloatArray, accent: Float, density: Float,
        behind: Behind?
    ): Boolean {
        val shader = shader ?: return false
        val g = look.glass
        val half = min(w, h) / 2f
        val dir = lightDirection(g.angle + GlassMotion.turn)
        shader.setInputShader("ambient", behind?.ambient?.shader ?: blank)
        shader.setFloatUniform("seen", if (behind != null) 1f else 0f)
        shader.setFloatUniform("origin", behind?.origin?.x ?: 0f, behind?.origin?.y ?: 0f)
        shader.setFloatUniform("fit", AMBIENT_W / (behind?.page?.width ?: 1f), AMBIENT_H / (behind?.page?.height ?: 1f))
        shader.setFloatUniform("bend", min(g.refraction / 100f * CONTENT_BEND * SURFACE_BEND_DP * density, min(w, h) * 0.9f))
        shader.setFloatUniform("night", if (look.dark) 1f else 0f)
        shader.setFloatUniform("size", w, h)
        shader.setFloatUniform("radii", radii)
        shader.setFloatUniform("depth", (g.depth / 100f * CONTENT_DEPTH * SURFACE_DEPTH_DP * density).coerceIn(1f, half.coerceAtLeast(1f)))
        shader.setFloatUniform("dispersion", 0f)
        shader.setFloatUniform("dir", dir.x, dir.y)
        shader.setFloatUniform("power", g.light / 100f * CONTENT_LIGHT * (if (look.dark) 0.8f else 1f))
        shader.setFloatUniform("splay", g.splay / 100f)
        shader.setFloatUniform("tint", color.red, color.green, color.blue, color.alpha)
        shader.setFloatUniform("px", density)
        shader.setFloatUniform("shade", if (look.dark) 0.02f else 0.14f)
        shader.setFloatUniform("accent", accent)
        shader.setFloatUniform("shine", 0f)
        shader.setFloatUniform("glow", look.glow.red, look.glow.green, look.glow.blue)
        paint.shader = shader
        canvas.drawRect(0f, 0f, w, h, paint)
        return true
    }
}

@RequiresApi(33)
private object AmbientShader {
    private val shader: RuntimeShader? by lazy {
        runCatching { RuntimeShader(AMBIENT_AGSL) }.onFailure { Log.e("Glass", "Shader not supported on this device", it) }.getOrNull()
    }
    private val paint = android.graphics.Paint()

    fun draw(canvas: android.graphics.Canvas, a: Ambient, size: Size, pad: Float): Boolean {
        val shader = shader ?: return false
        shader.setInputShader("ambient", a.shader)
        shader.setFloatUniform("fit", AMBIENT_W / size.width.coerceAtLeast(1f), AMBIENT_H / size.height.coerceAtLeast(1f))
        paint.shader = shader
        canvas.drawRect(-pad, -pad, size.width + pad, size.height + pad, paint)
        return true
    }
}

data class Behind(val ambient: Ambient, val origin: Offset, val page: Size)

data class GlassLook(val glass: Glass, val dark: Boolean, val glow: Color) {
    val clear: Float get() = if (glass.on) glass.clear / 100f else 0f
    val shine: Float get() = if (glass.on) 0f else OFF_SHINE
}

@Composable
fun glassLook(): GlassLook {
    val g = LocalGlass.current
    val dark = isDarkUi()
    val glow = if (dark) MaterialTheme.colorScheme.primary else Color.White
    return remember(g, dark, glow) { GlassLook(g, dark, glow) }
}

fun DrawScope.drawGlass(
    look: GlassLook, color: Color, at: Offset, box: Size, radii: FloatArray, accent: Boolean = false, behind: Behind? = null
) {
    if (color.alpha <= 0.004f || box.width < 1f || box.height < 1f) return
    val path by lazy(LazyThreadSafetyMode.NONE) {
        Path().apply {
            addRoundRect(
                RoundRect(
                    Rect(Offset.Zero, box), CornerRadius(radii[0]), CornerRadius(radii[1]), CornerRadius(radii[2]), CornerRadius(radii[3])
                )
            )
        }
    }
    translate(at.x, at.y) {
        if (!look.glass.on) { drawPath(path, color); return@translate }
        var done = false
        if (Build.VERSION.SDK_INT >= 33) drawIntoCanvas {
            done = SurfaceShader.draw(it.nativeCanvas, look, color, box.width, box.height, radii, if (accent) 1f else 0f, density, behind)
        }
        if (!done) {
            drawPath(path, color)
            drawRim(path, look.glass.copy(light = (look.glass.light * CONTENT_LIGHT).roundToInt()))
        }
    }
}

fun DrawScope.drawGlass(look: GlassLook, color: Color, at: Offset, box: Size, radius: Float, accent: Boolean = false) {
    val r = radius.coerceIn(0f, (min(box.width, box.height) / 2f).coerceAtLeast(0f))
    drawGlass(look, color, at, box, floatArrayOf(r, r, r, r), accent)
}

fun DrawScope.drawHalo(look: GlassLook, color: Color, at: Offset, box: Size, radius: Float, reach: Float) {
    if (!look.glass.on || look.shine < 0.02f) return
    val rings = 5
    for (i in 1..rings) {
        val grow = reach * i / rings * (0.4f + look.shine)
        drawRoundRect(
            color.copy(alpha = color.alpha * 0.11f * look.shine), at - Offset(grow, grow),
            Size(box.width + grow * 2, box.height + grow * 2), CornerRadius(radius + grow)
        )
    }
}

@Composable
fun Modifier.accentGlow(shape: RoundedCornerShape, color: Color, reach: Dp = 10.dp): Modifier {
    val look = glassLook()
    if (!look.glass.on || look.shine < 0.02f || color.alpha < 0.3f) return this
    val c = color.copy(alpha = 1f)
    return this.shadow(reach * (look.shine * 2f), shape, clip = false, ambientColor = c, spotColor = c)
}

private class ShadowSheet(radius: Float, dark: Boolean, private val density: Float) {
    private val corner = radius.coerceAtLeast(1f)
    private val reach = SHADOW_REACH_DP * density
    private val bitmap: Bitmap = paint(dark)
    private val mesh = FloatArray(32)
    private val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)

    private fun paint(dark: Boolean): Bitmap {
        val cell = ceil((corner + reach) * SHADOW_SCALE).toInt()
        val k = cell / (corner + reach)
        val out = Bitmap.createBitmap(cell * 3, cell * 3, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(out)
        canvas.scale(k, k)
        val far = (corner + reach) * 3f - reach
        fun layer(alpha: Float, blurDp: Float, dropDp: Float, insetDp: Float) {
            val ink = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
            ink.color = Color.Black.copy(alpha = alpha).toArgb()
            ink.maskFilter = android.graphics.BlurMaskFilter(blurDp * density * k, android.graphics.BlurMaskFilter.Blur.NORMAL)
            val i = insetDp * density
            val d = dropDp * density
            canvas.drawRoundRect(reach + i, reach + i + d, far - i, far - i + d, corner, corner, ink)
        }
        layer(if (dark) 0.5f else 0.035f, if (dark) 3f else 2f, if (dark) 1f else 0.5f, 0f)
        layer(if (dark) 0.6f else 0.05f, if (dark) 13f else 8f, if (dark) 5f else 2f, if (dark) 2f else 4f)
        return out
    }

    fun draw(canvas: android.graphics.Canvas, box: Size, lean: Offset) {
        val dx = lean.x * SHADOW_TRAVEL_DP * density
        val dy = lean.y * SHADOW_TRAVEL_DP * density
        for (row in 0..3) for (col in 0..3) {
            val i = (row * 4 + col) * 2
            mesh[i] = dx + when (col) { 0 -> -reach; 1 -> corner; 2 -> box.width - corner; else -> box.width + reach }
            mesh[i + 1] = dy + when (row) { 0 -> -reach; 1 -> corner; 2 -> box.height - corner; else -> box.height + reach }
        }
        canvas.drawBitmapMesh(bitmap, 3, 3, mesh, 0, null, 0, paint)
    }
}

private object Shadows {
    private const val KEPT = 6
    private val sheets = LinkedHashMap<String, ShadowSheet>()

    fun of(radius: Float, dark: Boolean, density: Float): ShadowSheet {
        if (sheets.size > KEPT) sheets.clear()
        return sheets.getOrPut("${radius.roundToInt()} $dark $density") { ShadowSheet(radius, dark, density) }
    }
}

private const val SHADOW_TRAVEL_DP = 9f
private const val SHADOW_REACH_DP = 24f
private const val SHADOW_SCALE = 0.5f

@Composable
fun Modifier.dropShadow(shape: RoundedCornerShape, fill: Color): Modifier {
    if (fill.alpha < 0.9f && LocalAmbient.current == null) return this
    val dark = isDarkUi()
    return this.drawBehind {
        val radius = shape.topStart.toPx(size, this).coerceAtMost(min(size.width, size.height) / 2f)
        val sheet = Shadows.of(radius, dark, density)
        drawIntoCanvas { sheet.draw(it.nativeCanvas, size, GlassMotion.shift) }
    }
}

@Composable
fun Modifier.glassNut(shape: RoundedCornerShape, backdrop: Backdrop?, shift: () -> Offset = { Offset.Zero }): Modifier {
    val dark = isDarkUi()
    val lit = this.softShadow(shape, 6.dp)
    if (!LocalGlass.current.on || backdrop == null) return lit.clip(shape).background(if (dark) Color(0xFF47474D) else Color.White)
    return lit.glass(shape, if (dark) Color(0xFF77777F) else Color.White, backdrop, minTint = if (dark) 0.22f else 0.4f, shift = shift)
}

fun DrawScope.drawGlassCircle(look: GlassLook, color: Color, radius: Float, center: Offset, accent: Boolean = true) =
    drawGlass(look, color, center - Offset(radius, radius), Size(radius * 2f, radius * 2f), radius, accent)

private const val LIGHT_SPREAD = 15
private const val GOLDEN = 0.6180339887

fun lightTurn(order: Int): Int {
    if (order <= 0) return 0
    val part = (order * GOLDEN) % 1.0
    val turn = ((part * 2.0 - 1.0) * LIGHT_SPREAD).roundToInt()
    return if (turn == 0) 1 else turn
}

private fun GlassLook.turned(order: Int): GlassLook =
    if (order <= 0) this else copy(glass = glass.copy(angle = Math.floorMod(glass.angle + lightTurn(order), 360)))

@Composable
fun Modifier.glassBox(
    shape: RoundedCornerShape, color: Color, accent: Boolean = false, inset: Dp = 0.dp, openTop: Boolean = false,
    openBottom: Boolean = false, order: Int = 0
): Modifier {
    val base = glassLook()
    val look = remember(base, order) { base.turned(order) }
    if (!look.glass.on && inset == 0.dp) return this.background(color, shape)
    val baked = rememberGraphicsLayer()
    val mark = remember { BakedMark() }
    val ambient = if (color.alpha < 0.03f || (accent && color.alpha > 0.5f)) null else LocalAmbient.current
    val fill = if (ambient != null && color.alpha > 0.9f) color.copy(alpha = if (look.dark) CARD_FILL_DARK else CARD_FILL_LIGHT) else color
    val gate = LocalGate.current
    val track = if (ambient != null) Modifier.onGloballyPositioned { c ->
        mark.coords = c
        val page = ambient.page
        if (gate.open && page != null && page.isAttached) mark.at = snapped(page.localPositionOf(c, Offset.Zero))
    } else Modifier
    return this.then(track).drawBehind {
        val big = look.glass.on && Build.VERSION.SDK_INT >= 33 && size.width * size.height > BAKE_AREA_DP * density * density
        val behind = if (ambient != null) behindOf(ambient, mark, PARALLAX_DP * density) else null
        if (!big) { paintBox(look, shape, fill, accent, inset, openTop, openBottom, behind); return@drawBehind }
        val want = BakedSpec(size, look, shape, fill, accent, openTop, openBottom, behind, GlassMotion.turn)
        if (mark.spec != want) {
            mark.spec = want
            baked.compositingStrategy = CompositingStrategy.Offscreen
            baked.record(Density(density, fontScale), layoutDirection, IntSize(ceil(size.width).toInt(), ceil(size.height).toInt())) {
                paintBox(look, shape, fill, accent, inset, openTop, openBottom, behind)
            }
        }
        drawLayer(baked)
    }
}

private const val BAKE_AREA_DP = 6000f
private const val ORIGIN_STEP = 4f

private fun snapped(o: Offset) = Offset((o.x / ORIGIN_STEP).roundToInt() * ORIGIN_STEP, (o.y / ORIGIN_STEP).roundToInt() * ORIGIN_STEP)

private fun behindOf(a: Ambient, mark: BakedMark, parallax: Float): Behind? {
    mark.at
    val page = a.page ?: return null
    val me = mark.coords ?: return null
    if (!page.isAttached || !me.isAttached) return null
    return Behind(
        a, snapped(page.localPositionOf(me, Offset.Zero) + GlassMotion.shift * parallax),
        Size(page.size.width.toFloat().coerceAtLeast(1f), page.size.height.toFloat().coerceAtLeast(1f))
    )
}

private data class BakedSpec(
    val size: Size, val look: GlassLook, val shape: RoundedCornerShape, val color: Color, val accent: Boolean, val openTop: Boolean,
    val openBottom: Boolean, val behind: Behind?, val turn: Int
)

private class BakedMark {
    var spec: BakedSpec? = null
    var coords: LayoutCoordinates? = null
    var at by mutableStateOf(Offset.Zero)
}

private fun DrawScope.paintBox(
    look: GlassLook, shape: RoundedCornerShape, color: Color, accent: Boolean, inset: Dp, openTop: Boolean, openBottom: Boolean, behind: Behind?
) {
    val gap = inset.toPx()
    val ext = 80.dp.toPx()
    val top = if (openTop) ext else 0f
    val box = Size(size.width - gap * 2, size.height - gap * 2 + top + if (openBottom) ext else 0f)
    val half = (min(box.width, box.height) / 2f).coerceAtLeast(0f)
    val radii = floatArrayOf(
        shape.topStart.toPx(box, this).coerceIn(0f, half), shape.topEnd.toPx(box, this).coerceIn(0f, half),
        shape.bottomEnd.toPx(box, this).coerceIn(0f, half), shape.bottomStart.toPx(box, this).coerceIn(0f, half)
    )
    val at = Offset(gap, gap - top)
    val under = behind?.let { it.copy(origin = it.origin + at) }
    if (openTop || openBottom) clipRect { drawGlass(look, color, at, box, radii, accent, under) }
    else drawGlass(look, color, at, box, radii, accent, under)
}

private class GlassSpot {
    var coords: LayoutCoordinates? = null
    var at by mutableStateOf(Offset.Zero)
    private var spec: LensSpec? = null
    var lens: androidx.compose.ui.graphics.RenderEffect? = null
        private set
    var blur: androidx.compose.ui.graphics.RenderEffect? = null
        private set

    @RequiresApi(31)
    fun prepare(s: LensSpec) {
        if (s == spec) return
        spec = s
        val r = s.frost / s.step
        val soft = if (s.blurred) RenderEffect.createBlurEffect(r, r, Shader.TileMode.CLAMP) else null
        blur = (if (s.edge && Build.VERSION.SDK_INT >= 33) ToneShader.over(soft, s) else soft)?.asComposeRenderEffect()
        lens = if (Build.VERSION.SDK_INT >= 33) LensShader.effect(s)?.asComposeRenderEffect() else null
    }
}

private fun DrawScope.drawRim(path: Path, g: Glass) {
    val dir = lightDirection(g.angle + GlassMotion.turn)
    val reach = Offset(dir.x * size.width / 2f, dir.y * size.height / 2f)
    val a = g.light / 100f
    val brush = Brush.linearGradient(
        0f to Color.White.copy(alpha = 0.7f * a), 0.5f to Color.White.copy(alpha = 0.08f * a), 1f to Color.White.copy(alpha = 0.4f * a),
        start = center + reach, end = center - reach
    )
    drawPath(path, brush, style = Stroke(1.2.dp.toPx()))
}

enum class GlassEdge { TOP, RIGHT }

@Composable
fun Modifier.glass(
    shape: RoundedCornerShape, fallback: Color, backdrop: Backdrop? = LocalBackdrop.current, panel: Boolean = false,
    minTint: Float = 0f, clip: Boolean = true, overhang: Dp = 0.dp, lens: Boolean = false, airy: Boolean = false,
    edge: GlassEdge? = null, visible: () -> Boolean = { true }, shift: () -> Offset = { Offset.Zero }
): Modifier {
    val g = LocalGlass.current
    val base = if (lens) fallback.compositeOver(MaterialTheme.colorScheme.background) else MaterialTheme.colorScheme.background
    val dark = isDarkUi()
    if (!g.on || backdrop == null) return this.clip(shape).background(fallback)
    val ink = fallback.copy(alpha = 1f)
    val glow = if (minTint > 0.6f) lerp(ink, Color.White, 0.6f) else if (dark) MaterialTheme.colorScheme.primary else Color.White
    val floor = (if (panel) PANEL_TINT else minTint) * (if (airy) 1f - 0.85f * g.clear / 100f else 1f)
    val balance = if (dark || minTint > 0f) 1f else LIGHT_THEME_TINT
    val alpha = if (lens) 0.04f else ((floor + (1f - floor) * RANGE_TINT * 2f * (g.tint / 100f)) * balance).coerceIn(0f, 0.94f)
    val shapePath = remember { Path() }
    val inner = if (clip) Modifier.clip(shape) else Modifier
    if (Build.VERSION.SDK_INT < 31) {
        return this.drawBehind {
            if (!visible()) return@drawBehind
            val at = shift()
            translate(at.x, at.y) {
                shapePath.reset()
                shapePath.addOutline(shape.createOutline(size, layoutDirection, this))
                drawPath(shapePath, ink.copy(alpha = 0.95f))
                drawRim(shapePath, g)
            }
        }.then(inner)
    }
    val ambient = LocalAmbient.current
    val gate = LocalGate.current
    val layer = rememberGraphicsLayer()
    val small = rememberGraphicsLayer()
    val spot = remember { GlassSpot() }
    return this.onGloballyPositioned { spot.coords = it; spot.at = it.positionOnScreen() }.drawBehind {
        spot.at
        if (!visible() || !gate.open) return@drawBehind
        val over = overhang.roundToPx().toFloat()
        val at = shift() - Offset(over, 0f)
        spot.at
        val me = spot.coords
        val src = backdrop.coords
        val w = (size.width + over * 2).roundToInt()
        val h = size.height.roundToInt()
        if (w <= 0 || h <= 0) return@drawBehind
        if (me == null || src == null || !me.isAttached || !src.isAttached) {
            translate(at.x, at.y) {
                shapePath.reset()
                shapePath.addOutline(shape.createOutline(size, layoutDirection, this))
                drawPath(shapePath, ink.copy(alpha = if (lens) 0f else alpha.coerceAtLeast(0.6f)))
            }
            return@drawBehind
        }
        val half = min(size.width, size.height) / 2f
        val radii = listOf(shape.topStart, shape.topEnd, shape.bottomEnd, shape.bottomStart)
            .map { it.toPx(size, this).coerceIn(0f, half) }
        val strip = edge != null && Build.VERSION.SDK_INT >= 33
        val band = if (!strip) 0 else ceil(
            maxOf(radii.max(), g.depth / 100f * DEPTH_DP * density) + g.refraction / 100f * BEND_DP * density * (1f + g.dispersion / 100f * 0.6f) + 2f
        ).toInt()
        val corner = if (strip && edge == GlassEdge.RIGHT) IntOffset((w - band).coerceAtLeast(0), 0) else IntOffset.Zero
        val lensSize = when {
            !strip -> IntSize(w, h)
            edge == GlassEdge.RIGHT -> IntSize(minOf(band, w), h)
            else -> IntSize(w, minOf(band, h))
        }
        val spec = LensSpec(
            Size(w.toFloat(), h.toFloat()), radii, g, ink, alpha, panel, dark, density, lens, glow, GlassMotion.turn,
            strip, Offset(corner.x.toFloat(), corner.y.toFloat())
        )
        spot.prepare(spec)
        val pad = spec.bleed
        val k = spec.step
        val middle = Offset(size.width / 2f, size.height / 2f)
        val spotOnScreen = me.localToScreen(middle) - middle + at
        val from = src.localToScreen(Offset.Zero)
        val grown = ((src.localToScreen(Offset(100f, 0f)).x - from.x) / 100f).coerceIn(0.2f, 2f)
        val delta = spotOnScreen - from
        val page = ambient?.page?.takeIf { it.isAttached }
        small.record(IntSize((w + pad * 2 + k - 1) / k, (h + pad * 2 + k - 1) / k)) {
            drawRect(base)
            scale(1f / k, Offset.Zero) {
                if (page != null && !lens) {
                    val off = spotOnScreen - page.positionOnScreen()
                    translate(pad - off.x, pad - off.y) { drawImage(ambient.image, dstSize = page.size) }
                }
                translate(pad - delta.x, pad - delta.y) { scale(grown, Offset.Zero) { drawLayer(backdrop.layer) } }
            }
        }
        small.clip = true
        small.renderEffect = spot.blur
        layer.record(lensSize) {
            drawRect(base)
            translate(-corner.x.toFloat(), -corner.y.toFloat()) {
                scale(k.toFloat(), Offset.Zero) {
                    translate(-pad.toFloat() / k, -pad.toFloat() / k) { drawLayer(small) }
                }
            }
        }
        layer.clip = true
        layer.renderEffect = spot.lens
        translate(at.x, at.y) {
            if (strip && spot.lens != null) {
                shapePath.reset()
                shapePath.addOutline(shape.createOutline(Size(w.toFloat(), h.toFloat()), layoutDirection, this))
                clipPath(shapePath) {
                    scale(k.toFloat(), Offset.Zero) {
                        translate(-pad.toFloat() / k, -pad.toFloat() / k) { drawLayer(small) }
                    }
                }
                translate(corner.x.toFloat(), corner.y.toFloat()) { drawLayer(layer) }
            } else if (spot.lens != null) drawLayer(layer)
            else {
                shapePath.reset()
                shapePath.addOutline(shape.createOutline(Size(w.toFloat(), h.toFloat()), layoutDirection, this))
                clipPath(shapePath) {
                    drawLayer(layer)
                    drawPath(shapePath, ink.copy(alpha = alpha))
                }
                drawRim(shapePath, g)
            }
        }
    }.then(inner)
}

@Composable
fun glassLive(): Boolean = LocalGlass.current.on && LocalBackdrop.current != null

// ═══════════════ GlassPicker ═══════════════

@Composable
fun GlassPicker(g: Glass, onPick: (Glass) -> Unit) {
    var open by remember { mutableStateOf(false) }
    SettingRow(tx("Glass"), tx("Menus, sheets and buttons look like glass"), onClick = { open = true }) {
        Box {
            Value(if (g.osName == GLASS_OFF || g.osName == GLASS_CUSTOM) tx(g.osName) else g.osName, down = true)
            SMenu(open, { open = false }) {
                (listOf(GLASS_OFF) + GLASS_LOOKS.map { it.first }).forEach { name ->
                    MenuItem(if (name == GLASS_OFF) tx(name) else name, name == g.osName) {
                        open = false
                        if (name != g.osName) onPick(g.withOs(name))
                    }
                }
            }
        }
    }
}
