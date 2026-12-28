package `in`.mihirj.deskmate

import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color.TRANSPARENT
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibrationEffect.Composition.PRIMITIVE_THUD
import android.os.VibrationEffect.Composition.PRIMITIVE_TICK
import android.os.VibratorManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.LocalActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import androidx.compose.foundation.isSystemInDarkTheme

class FieldColors(
    val background: Color,
    val ink: Color,
    val loose: List<Color>,
    val dark: Boolean,
)

@Composable
fun fieldColors(): FieldColors = if (isSystemInDarkTheme()) {
    FieldColors(
        background = Color.Black,
        ink = Color.White,
        loose = listOf(Color(0xFF5B74FF), Color(0xFFFF4D3D), Color(0xFFF2AB00), Color(0xFF0A9A62)),
        dark = true,
    )
} else {
    FieldColors(
        background = Color.White,
        ink = Color.Black,
        loose = listOf(Color(0xFF2440F0), Color(0xFFFF4D3D), Color(0xFFF2AB00), Color(0xFF0A9A62)),
        dark = false,
    )
}

object Type {
    var headline = TextStyle(
        fontSize = 88.sp,
        fontWeight = FontWeight.Light,
        lineHeight = 0.9.em,
        letterSpacing = (-0.04).em,
        lineBreak = LineBreak.Heading,
    )
        private set
    var computerHeadline = headline.copy(fontSize = 64.sp)
        private set
    var title = TextStyle(
        fontSize = 29.sp,
        fontWeight = FontWeight.Normal,
        lineHeight = 1.1.em,
        letterSpacing = (-0.025).em,
        lineBreak = LineBreak.Heading,
    )
        private set
    var row = TextStyle(fontSize = 18.sp, lineHeight = 1.35.em)
        private set
    var body = TextStyle(fontSize = 17.sp, lineHeight = 1.45.em)
        private set
    var value = body.copy(fontWeight = FontWeight.Medium)
        private set
    var small = TextStyle(fontSize = 15.sp, lineHeight = 1.25.em)
        private set

    @OptIn(ExperimentalTextApi::class)
    fun load(context: Context) {
        val assets = context.applicationContext.assets
        val funnel = FontFamily(
            Font("fonts/funnel_display.ttf", assets, weight = FontWeight.Light, style = FontStyle.Normal,
                variationSettings = FontVariation.Settings(FontVariation.weight(300))),
            Font("fonts/funnel_display.ttf", assets, weight = FontWeight.Normal, style = FontStyle.Normal,
                variationSettings = FontVariation.Settings(FontVariation.weight(400))),
            Font("fonts/funnel_display.ttf", assets, weight = FontWeight.Medium, style = FontStyle.Normal,
                variationSettings = FontVariation.Settings(FontVariation.weight(500))),
            Font("fonts/funnel_display.ttf", assets, weight = FontWeight.Bold, style = FontStyle.Normal,
                variationSettings = FontVariation.Settings(FontVariation.weight(700))),
        )
        headline = headline.copy(fontFamily = funnel)
        computerHeadline = headline.copy(fontSize = 64.sp)
        title = title.copy(fontFamily = funnel)
        row = row.copy(fontFamily = funnel)
        body = body.copy(fontFamily = funnel)
        value = body.copy(fontWeight = FontWeight.Medium)
        small = small.copy(fontFamily = funnel)
    }
}

@Composable
fun Words(
    text: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    align: TextAlign = TextAlign.Start,
    maxLines: Int = Int.MAX_VALUE,
) = BasicText(
    text,
    modifier,
    style.copy(color = color, textAlign = align),
    maxLines = maxLines,
    overflow = if (maxLines == Int.MAX_VALUE) TextOverflow.Clip else TextOverflow.Ellipsis,
)

/** Shrinks a one-word headline until it fits the width it is given. */
@Composable
fun Headline(
    text: String,
    color: Color,
    maxWidth: Dp,
    modifier: Modifier = Modifier,
    style: TextStyle = Type.headline,
) {
    val measurer: TextMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val base = remember(style, color) { style.copy(color = color) }
    val available = with(density) { maxWidth.toPx() }
    val fitted = remember(text, available, density.fontScale, base, measurer) {
        if (available <= 0f) base else {
            val one = measurer.measure(AnnotatedString(text), base, maxLines = 1, softWrap = false)
            val width = one.size.width.toFloat()
            if (width > available && width > 0f) {
                base.copy(fontSize = base.fontSize * (available / width))
            } else {
                base
            }
        }
    }
    BasicText(text, modifier, fitted, maxLines = 1, softWrap = false, overflow = TextOverflow.Clip)
}

@Composable
fun Modifier.press(enabled: Boolean = true, onClick: () -> Unit): Modifier = composed {
    val touches = remember { MutableInteractionSource() }
    val pressed by touches.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.97f else 1f, tween(120), label = "press")
    graphicsLayer { scaleX = scale; scaleY = scale }
        .clickable(touches, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
}

@Composable
fun MainButton(
    text: String,
    colors: FieldColors,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) = Box(
    modifier
        .alpha(if (enabled) 1f else 0.4f)
        .heightIn(min = 52.dp)
        .background(colors.ink, RectangleShape)
        .press(enabled, onClick)
        .padding(horizontal = 24.dp, vertical = 14.dp),
    contentAlignment = Alignment.Center,
) {
    Words(text, Type.body, colors.background, align = TextAlign.Center)
}

@Composable
fun SecondButton(
    text: String,
    colors: FieldColors,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) = Box(
    modifier
        .alpha(if (enabled) 1f else 0.4f)
        .heightIn(min = 52.dp)
        .background(colors.background, RectangleShape)
        .border(2.dp, colors.ink, RectangleShape)
        .press(enabled, onClick)
        .padding(horizontal = 24.dp, vertical = 14.dp),
    contentAlignment = Alignment.Center,
) {
    Words(text, Type.body, colors.ink, align = TextAlign.Center)
}

@Composable
fun TextButton(
    text: String,
    colors: FieldColors,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) = Box(
    modifier
        .alpha(if (enabled) 1f else 0.4f)
        .heightIn(min = 48.dp)
        .press(enabled, onClick)
        .padding(horizontal = 12.dp, vertical = 12.dp),
    contentAlignment = Alignment.Center,
) {
    Words(text, Type.body, colors.ink, align = TextAlign.Center)
}

@Composable
fun FieldCheck(on: Boolean, colors: FieldColors, enabled: Boolean = true) {
    Box(
        Modifier.size(26.dp)
            .alpha(if (enabled) 1f else 0.4f)
            .background(if (on) colors.ink else colors.background, RectangleShape)
            .border(2.dp, colors.ink, RectangleShape),
    ) {
        if (on) Canvas(Modifier.fillMaxSize().padding(5.dp)) {
            val w = size.width
            val h = size.height
            drawLine(colors.background, Offset(w * 0.12f, h * 0.52f), Offset(w * 0.4f, h * 0.8f), 2.4.dp.toPx(), StrokeCap.Round)
            drawLine(colors.background, Offset(w * 0.4f, h * 0.8f), Offset(w * 0.9f, h * 0.2f), 2.4.dp.toPx(), StrokeCap.Round)
        }
    }
}

@Composable
fun EdgeToEdge(dark: Boolean) {
    val activity: Activity? = LocalActivity.current
    LaunchedEffect(dark) {
        val bars = if (dark) SystemBarStyle.dark(TRANSPARENT) else SystemBarStyle.light(TRANSPARENT, TRANSPARENT)
        (activity as? ComponentActivity)?.enableEdgeToEdge(bars, bars)
    }
}

/** Short haptics for the field. They follow the phone's touch vibration setting. */
class Feel(context: Context) {
    private val vibrator = context.getSystemService(VibratorManager::class.java)?.defaultVibrator
    private val touch = VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH)

    fun tap() = play(PRIMITIVE_TICK, VibrationEffect.EFFECT_TICK)
    fun lock() = play(PRIMITIVE_THUD, VibrationEffect.EFFECT_HEAVY_CLICK)
    fun unlock() = play(PRIMITIVE_TICK, VibrationEffect.EFFECT_TICK)
    fun selection() = play(PRIMITIVE_TICK, VibrationEffect.EFFECT_TICK)
    fun success() = play(PRIMITIVE_TICK, VibrationEffect.EFFECT_CLICK)

    private fun play(primitive: Int, fallback: Int) {
        try {
            val effect = if (vibrator?.areAllPrimitivesSupported(primitive) == true) {
                VibrationEffect.startComposition().addPrimitive(primitive).compose()
            } else {
                VibrationEffect.createPredefined(fallback)
            }
            vibrator?.vibrate(effect, touch)
        } catch (_: SecurityException) {
        } catch (_: IllegalArgumentException) {
        }
    }
}

class AppInfo(val id: String, val name: String, val icon: ImageBitmap)

fun Context.appInfo(id: String): AppInfo? = try {
    AppInfo(
        id,
        name = packageManager.getApplicationLabel(packageManager.getApplicationInfo(id, 0)).toString(),
        icon = packageManager.getApplicationIcon(id).toBitmap(168, 168).asImageBitmap(),
    )
} catch (_: PackageManager.NameNotFoundException) {
    null
}
