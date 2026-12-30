package `in`.mihirj.deskmate

import android.animation.ValueAnimator
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Paint
import android.os.PowerManager
import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.isActive
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

enum class FieldScreen { HOME, COVER, DISTANCE, SETUP }

const val NEAREST_DBM = -35
const val FARTHEST_DBM = -100

fun fraction(dbm: Int): Float = ((NEAREST_DBM - dbm) / (NEAREST_DBM - FARTHEST_DBM).toFloat()).coerceIn(0f, 1f)

fun poleAt(screen: FieldScreen, w: Float, h: Float): Offset = when (screen) {
    FieldScreen.COVER -> Offset(w / 2f, h * 0.52f)
    FieldScreen.DISTANCE -> Offset(w / 2f, h * 0.5f)
    else -> Offset(w * 0.24f, h * 0.53f)
}

fun youAt(d: Float, w: Float, h: Float, stopX: Float = 0f): Offset {
    val x = w * (0.24f + d + if (d > 0.5f) (d - 0.5f) * 0.9f else 0f)
    return Offset(max(x, stopX), h * 0.53f)
}

fun youOnRing(d: Float, w: Float, h: Float): Offset {
    val pole = poleAt(FieldScreen.DISTANCE, w, h)
    val r = ringRadius(d, w, h)
    return Offset(pole.x + cos(1.05f) * r, pole.y + sin(1.05f) * r)
}

fun ringTravel(w: Float, h: Float): Float =
    (min(w * 0.5f, h * 0.5f - 12f) - 26f).coerceAtLeast(1f)

fun ringRadius(k: Float, w: Float, h: Float): Float = 26f + k * ringTravel(w, h)

private fun ringHeight(screen: FieldScreen, h: Float, ringH: Float): Float =
    if (screen == FieldScreen.DISTANCE) ringH.takeIf { it > 0f } ?: (h * 0.64f) else h

private fun hypotF(x: Float, y: Float): Float = sqrt(x * x + y * y)

private fun smooth(a: Float, b: Float, x: Float): Float {
    var t = (x - a) / (b - a)
    t = t.coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

private fun angle(a: Float): Float {
    var x = (a + PI / 2) % PI
    if (x < 0) x += PI
    return (x - PI / 2).toFloat()
}

/** Bounds set by the text and controls above the field, in dp, so needles keep clear of them. */
class Regions {
    private class Raw(val l: Float, val t: Float, val r: Float, val b: Float, val band: Boolean)

    private val raw = HashMap<Any, HashMap<Any, Raw>>()
    private var origin = Offset.Zero
    private var density = 1f
    var rects: FloatArray = FloatArray(0)
        private set
    var version by mutableIntStateOf(0)
        private set

    fun setRoot(o: Offset, d: Float) {
        if (origin != o || density != d) {
            origin = o
            density = d
            rebuild()
        }
    }

    fun put(key: Any, owner: Any, rectPx: Rect) =
        add(key, owner, Raw(rectPx.left, rectPx.top, rectPx.right, rectPx.bottom, band = false))

    fun band(key: Any, owner: Any, topPx: Float) = add(key, owner, Raw(0f, topPx, 0f, topPx, band = true))

    private fun add(key: Any, owner: Any, value: Raw) {
        val owners = raw.getOrPut(key) { HashMap() }
        if (owners[owner] == value) return
        owners[owner] = value
        rebuild()
    }

    fun remove(key: Any, owner: Any) {
        val owners = raw[key] ?: return
        if (owners.remove(owner) == null) return
        if (owners.isEmpty()) raw.remove(key)
        rebuild()
    }

    private fun rebuild() {
        val out = FloatArray(raw.values.sumOf { it.size } * 4)
        var i = 0
        raw.values.forEach { owners ->
            owners.values.forEach { r ->
                if (r.band) {
                    out[i++] = -1000f
                    out[i++] = (r.t - origin.y) / density
                    out[i++] = 3000f
                    out[i++] = 3000f
                } else {
                    out[i++] = (r.l - origin.x) / density
                    out[i++] = (r.t - origin.y) / density
                    out[i++] = (r.r - origin.x) / density
                    out[i++] = (r.b - origin.y) / density
                }
            }
        }
        rects = out
        version++
    }
}

@Composable
fun Modifier.clearRegion(regions: Regions, key: Any): Modifier {
    val owner = remember(regions) { Any() }
    DisposableEffect(regions, key) { onDispose { regions.remove(key, owner) } }
    return onGloballyPositioned { regions.put(key, owner, it.boundsInRoot()) }
}

@Composable
fun Modifier.clearBand(regions: Regions, key: Any): Modifier {
    val owner = remember(regions) { Any() }
    DisposableEffect(regions, key) { onDispose { regions.remove(key, owner) } }
    return onGloballyPositioned { regions.band(key, owner, it.boundsInRoot().top) }
}

class FieldTouch {
    @Volatile var down = false
    @Volatile var x = 0f
    @Volatile var y = 0f
}

fun Modifier.fieldTouch(touch: FieldTouch): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val change = event.changes.firstOrNull() ?: continue
            touch.x = change.position.x / density
            touch.y = change.position.y / density
            touch.down = change.pressed
        }
    }
}

class FieldParams {
    var touch: FieldTouch? = null
    var screen = FieldScreen.HOME
    var idle = false
    var free = false
    var signal: Int? = null
    var edge: Int? = null
    var canMeasure = false
    var measuring = false
    var measureStart = 0L
    var measureSeconds = 10
    var touchable = true
    var w = 0f
    var h = 0f
    var ringH = 0f
    var youStop = 0f
}

/** Draws the needles and the dots on the ring for whichever screen uses it. */
class Needles {
    private class N(var x: Float, var y: Float, val rnd: Float) {
        var a = 0f
        var v = 0f
        var m = 0f
        var e = 0f
        var goal = 0f
    }

    private var needles = emptyArray<N>()
    private var w = -1f
    private var h = -1f
    private var front = 0f
    private var free = false
    private var freeInit = false
    private var fresh = true
    private var time = 0f
    private var touchZ = 0f

    private val held = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 1.7f
    }
    private val loose = Array(4) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeWidth = 2.4f
        }
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    private fun size(w: Float, h: Float) {
        if (w == this.w && h == this.h) return
        val old = needles
        val list = ArrayList<N>()
        var i = 0
        var y = 19f * 0.4f
        var row = 0
        while (y < h + 19f) {
            var x = (row % 2) * 19f * 0.5f - 2f
            while (x < w + 19f) {
                val o = old.getOrNull(i)
                i++
                val n = o ?: N(x, y, (sin(i * 91.7) * 0.5 + 0.5).toFloat()).also {
                    it.e = if (free) 1f else 0f
                    it.goal = if (free) 1f else 0f
                }
                n.x = x
                n.y = y
                n.m = 0f
                list.add(n)
                x += 19f
            }
            y += 19f * 0.88f
            row++
        }
        needles = list.toTypedArray()
        this.w = w
        this.h = h
    }

    fun update(dt: Float, p: FieldParams, regions: Regions, reduced: Boolean): Boolean {
        if (p.w <= 0f || p.h <= 0f) return false
        size(p.w, p.h)
        val rects = regions.rects
        if (p.idle) {
            var ii = 0
            while (ii < needles.size) {
                val n = needles[ii++]
                n.a = 0f
                n.v = 0f
                n.e = 0f
                n.goal = 0f
            }
            touchZ = 0f
            freeInit = false
            fresh = false
            return false
        }
        if (!freeInit) {
            freeInit = true
            free = p.free
            front = 0f
        } else if (free != p.free) {
            free = p.free
            front = 0f
        }
        front += dt * 620f

        val w = p.w
        val h = p.h
        val screen = p.screen
        val distH = ringHeight(screen, h, p.ringH)
        val pole = poleAt(screen, w, distH)
        val showYou = screen == FieldScreen.HOME && p.signal != null
        val you = if (showYou) p.signal?.let { youAt(fraction(it), w, h, p.youStop) } else null
        val dist = screen == FieldScreen.DISTANCE
        val ringK = if (p.edge == null) 1f else fraction(p.edge!! - Proximity.EDGE_DB)
        val ringR = ringRadius(ringK, w, distH)
        val sweep = if (dist && p.measuring) {
            (((SystemClock.elapsedRealtime() - p.measureStart) / 1000f) / p.measureSeconds.coerceAtLeast(1)).coerceIn(0f, 1f)
        } else -1f
        val hole = when (screen) {
            FieldScreen.COVER -> 62f
            FieldScreen.DISTANCE -> 22f
            else -> 0f
        }
        val locked = !p.free
        val near = if (!dist && locked && p.signal != null && p.edge != null) {
            val k = fraction(p.edge!! - Proximity.EDGE_DB)
            smooth(k - 0.16f, k, fraction(p.signal!!))
        } else 0f
        val touch = p.touch
        val touchTarget = if (!reduced && p.touchable && touch?.down == true && !p.idle && !dist) 1f else 0f
        if (reduced) {
            touchZ = 0f
        } else {
            touchZ += (touchTarget - touchZ) * min(1f, dt * if (touchTarget > touchZ) 16f else 7f)
        }
        if (!reduced) time += dt

        val dotMask = screen == FieldScreen.HOME || screen == FieldScreen.SETUP
        var moving = false
        var ni = 0
        while (ni < needles.size) {
            val n = needles[ni++]
            val dx = n.x - pole.x
            val dy = n.y - pole.y
            val r = hypotF(dx, dy).let { if (it == 0f) 1f else it }
            val goal = when {
                dist && sweep >= 0f -> {
                    var f = (atan2(dx, -dy) + 2.0 * PI) % (2.0 * PI)
                    f /= 2.0 * PI
                    if (f < sweep) 0f else 1f
                }
                dist -> if (r < ringR) 0f else 1f
                reduced || fresh -> if (p.free) 1f else 0f
                front > r -> if (p.free) 1f else 0f
                else -> n.goal
            }
            n.goal = goal
            val oldE = n.e
            if (reduced) {
                val step = dt / 0.3f
                n.e = if (n.e < goal) min(goal, n.e + step) else max(goal, n.e - step)
                if (n.e != oldE) moving = true
            } else {
                n.e += (goal - n.e) * min(1f, dt * 7f)
            }
            var fx = dx / (r * r)
            var fy = dy / (r * r)
            if (you != null) {
                val bx = n.x - you.x
                val by = n.y - you.y
                val br = (bx * bx + by * by).let { if (it == 0f) 1f else it }
                fx -= bx / br
                fy -= by / br
            }
            val hold = atan2(fy, fx) + near * sin(n.rnd * 40f + time * 5f) * 0.34f * if (dist) 0f else 1f
            val wind = sin(n.x * 0.011f + time * 0.32f) * 1.1f +
                sin(n.y * 0.013f - time * 0.24f + n.x * 0.004f) * 1.0f + 0.9f + (n.rnd - 0.5f) * 0.35f
            var aim = if (goal > 0.5f) wind else hold
            if (touchZ > 0.02f && touch != null) {
                val tx = n.x - touch.x
                val ty = n.y - touch.y
                val q = touchZ * exp(-(tx * tx + ty * ty) / 9000f)
                if (q > 0.03f) {
                    val ta = atan2(ty, tx) + (PI / 2).toFloat()
                    aim += angle(ta - aim) * q
                }
            }
            val k = if (goal > 0.5f) 26f else 130f
            if (reduced || fresh) {
                n.a = aim
                n.v = 0f
            } else {
                n.v += (angle(aim - n.a) * k - n.v * 2f * sqrt(k) * 0.62f) * dt
                n.a += n.v * dt
            }
            var m = 1f
            var j = 0
            while (j < rects.size) {
                val ex = max(max(rects[j] - n.x, 0f), n.x - rects[j + 2])
                val ey = max(max(rects[j + 1] - n.y, 0f), n.y - rects[j + 3])
                m = min(m, smooth(6f, 26f, hypotF(ex, ey)))
                j += 4
            }
            if (dotMask) {
                m = min(m, dotRect(n.x, n.y, pole.x - 26f, pole.y - 10f, pole.x + 26f, pole.y + 30f))
                if (you != null) {
                    m = min(m, dotRect(n.x, n.y, you.x - 26f, you.y - 10f, you.x + 26f, you.y + 30f))
                }
            }
            if (hole > 0f) m = min(m, smooth(hole, hole + 16f, r))
            if (reduced) {
                val oldM = n.m
                val step = dt / 0.3f
                n.m = if (n.m < m) min(m, n.m + step) else max(m, n.m - step)
                if (n.m != oldM) moving = true
            } else {
                n.m += (m - n.m) * min(1f, dt * 9f + if (fresh) 1f else 0f)
            }
        }
        fresh = false
        return if (reduced) moving else true
    }

    private fun dotRect(x: Float, y: Float, l: Float, t: Float, r: Float, b: Float): Float {
        val ex = max(max(l - x, 0f), x - r)
        val ey = max(max(t - y, 0f), y - b)
        return smooth(6f, 26f, hypotF(ex, ey))
    }

    fun draw(canvas: Canvas, colors: FieldColors, p: FieldParams, regions: Regions) {
        if (p.w <= 0f || p.h <= 0f) return
        if (p.idle) {
            size(p.w, p.h)
            var i = 0
            while (i < needles.size) {
                val n = needles[i++]
                n.a = 0f
                n.v = 0f
                n.e = 0f
                n.goal = 0f
            }
        }
        held.color = colors.ink.toArgb()
        var li = 0
        while (li < loose.size) {
            loose[li].color = colors.loose[li].toArgb()
            li++
        }
        val w = p.w
        val h = p.h
        val screen = p.screen
        val pole = poleAt(screen, w, ringHeight(screen, h, p.ringH))
        val dist = screen == FieldScreen.DISTANCE
        val touch = canvas.save()
        val rects = if (p.idle) regions.rects else null
        var i = 0
        while (i < needles.size) {
            val n = needles[i]
            var mask = n.m
            if (rects != null) {
                mask = 1f
                var j = 0
                while (j < rects.size) {
                    val ex = max(max(rects[j] - n.x, 0f), n.x - rects[j + 2])
                    val ey = max(max(rects[j + 1] - n.y, 0f), n.y - rects[j + 3])
                    mask = min(mask, smooth(6f, 26f, hypotF(ex, ey)))
                    j += 4
                }
            }
            var len = (14.5f + (13f - 14.5f) * n.e) * mask
            if (!p.idle && dist && n.e < 0.5f) {
                val r = hypotF(n.x - pole.x, n.y - pole.y)
                len *= 0.72f + 0.28f * sin(r * 0.06f - time * 3.2f)
            }
            if (len >= 3.5f) {
                val c = cos(n.a) * len / 2f
                val s = sin(n.a) * len / 2f
                val z = sin(n.x * 0.0125f + 1.7f + time * 0.07f) +
                    sin(n.y * 0.0105f + n.x * 0.004f - time * 0.05f) + (n.rnd - 0.5f) * 0.5f
                if (n.e < 0.5f) {
                    canvas.drawLine(n.x - c, n.y - s, n.x + c, n.y + s, held)
                } else {
                    val g = ((floor((z + 1.7f) / 0.85f).toInt())).coerceIn(0, 3)
                    canvas.drawLine(n.x - c, n.y - s, n.x + c, n.y + s, loose[g])
                }
            }
            i++
        }
        canvas.restoreToCount(touch)
        if (!p.idle) drawMarks(canvas, colors, p, pole)
    }

    private fun drawMarks(canvas: Canvas, colors: FieldColors, p: FieldParams, pole: Offset) {
        val ink = colors.ink.toArgb()
        val bg = colors.background.toArgb()
        fill.color = ink
        stroke.color = ink
        val w = p.w
        val h = p.h
        val distH = ringHeight(p.screen, h, p.ringH)
        when (p.screen) {
            FieldScreen.COVER -> {}
            FieldScreen.DISTANCE -> {
                fill.color = ink
                canvas.drawCircle(pole.x, pole.y, 8f, fill)
                if (p.canMeasure) {
                    val k = if (p.edge == null) 1f else fraction(p.edge!! - Proximity.EDGE_DB)
                    val r = ringRadius(k, w, distH)
                    stroke.color = ink
                    stroke.strokeWidth = 2f
                    canvas.drawCircle(pole.x, pole.y, r, stroke)
                    if (p.signal != null) {
                        val you = youOnRing(fraction(p.signal!!), w, distH)
                        stroke.strokeWidth = 2.5f
                        canvas.drawCircle(you.x, you.y, 7f, stroke)
                    }
                    if (!p.measuring) {
                        val gy = pole.y - r
                        fill.color = ink
                        canvas.drawCircle(pole.x, gy, 22f, fill)
                        stroke.color = bg
                        stroke.strokeWidth = 2f
                        canvas.drawLine(pole.x - 4.5f, gy - 3.5f, pole.x, gy - 8f, stroke)
                        canvas.drawLine(pole.x, gy - 8f, pole.x + 4.5f, gy - 3.5f, stroke)
                        canvas.drawLine(pole.x - 4.5f, gy + 3.5f, pole.x, gy + 8f, stroke)
                        canvas.drawLine(pole.x, gy + 8f, pole.x + 4.5f, gy + 3.5f, stroke)
                    }
                }
            }
            FieldScreen.HOME, FieldScreen.SETUP -> {
                fill.color = ink
                canvas.drawCircle(pole.x, pole.y, 8f, fill)
                p.signal?.let { signal ->
                    if (p.screen == FieldScreen.HOME) {
                        val you = youAt(fraction(signal), w, h, p.youStop)
                        stroke.color = ink
                        stroke.strokeWidth = 2.5f
                        canvas.drawCircle(you.x, you.y, 7f, stroke)
                    }
                }
            }
        }
    }
}

/** The full-screen field behind a screen's text and controls. */
@Composable
fun FieldBackdrop(
    regions: Regions,
    colors: FieldColors,
    screen: FieldScreen,
    idle: Boolean,
    free: Boolean,
    signal: Int?,
    edge: Int?,
    canMeasure: Boolean,
    measuring: Boolean,
    measureStart: Long,
    measureSeconds: Int = 10,
    ringHeight: Float = 0f,
    youStop: Float = 0f,
    touch: FieldTouch? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val needles = remember { Needles() }
    val params = remember { FieldParams() }
    params.screen = screen
    params.idle = idle
    params.free = free
    params.signal = signal
    params.edge = edge
    params.canMeasure = canMeasure
    params.measuring = measuring
    params.measureStart = measureStart
    params.measureSeconds = measureSeconds
    params.ringH = ringHeight
    params.youStop = youStop
    params.touch = touch
    params.touchable = !idle && screen != FieldScreen.DISTANCE
    val visible = rememberVisible()
    val reduced = !ValueAnimator.areAnimatorsEnabled()
    val frame = remember { mutableLongStateOf(0L) }
    val regionVersion = regions.version

    LaunchedEffect(visible, reduced, idle, screen, free, signal, edge, canMeasure, measuring, measureStart, measureSeconds, ringHeight, youStop, regionVersion) {
        if (!visible || idle) return@LaunchedEffect
        var last = 0L
        while (isActive) {
            var moving = true
            withFrameNanos { now ->
                val dt = if (last == 0L) 0.016f else ((now - last) / 1_000_000_000f).coerceIn(0f, 0.034f)
                last = now
                moving = needles.update(dt, params, regions, reduced)
                frame.longValue = now
            }
            if (!moving) break
        }
    }

    Canvas(
        modifier.fillMaxSize()
            .onGloballyPositioned { regions.setRoot(it.boundsInRoot().topLeft, density) }
            .onSizeChanged {
                params.w = it.width / density
                params.h = it.height / density
            }
            .clearAndSetSemantics {},
    ) {
        frame.longValue
        regions.version
        val canvas = drawContext.canvas.nativeCanvas
        val save = canvas.save()
        canvas.scale(density, density)
        needles.draw(canvas, colors, params, regions)
        canvas.restoreToCount(save)
    }
}

@Composable
internal fun rememberVisible(): Boolean {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var visible by remember { mutableStateOf(false) }
    DisposableEffect(owner, context) {
        val power = context.getSystemService(PowerManager::class.java)
        fun update() {
            visible = owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                (power?.isInteractive != false)
        }
        val observer = LifecycleEventObserver { _, _ -> update() }
        owner.lifecycle.addObserver(observer)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) = safely("screen") { update() }
        }
        try {
            context.registerReceiver(
                receiver,
                IntentFilter().apply {
                    addAction(Intent.ACTION_SCREEN_ON)
                    addAction(Intent.ACTION_SCREEN_OFF)
                },
                Context.RECEIVER_NOT_EXPORTED,
            )
        } catch (_: SecurityException) {
        }
        update()
        onDispose {
            owner.lifecycle.removeObserver(observer)
            try { context.unregisterReceiver(receiver) } catch (_: IllegalArgumentException) {}
        }
    }
    return visible
}
