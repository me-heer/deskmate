package `in`.mihirj.deskmate

import android.animation.ValueAnimator
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.focusable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.math.min
import kotlin.math.roundToInt

const val DOWNLOADS = "https://github.com/me-heer/deskmate/releases/latest"

fun android.content.Context.openDownloads() {
    try {
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(DOWNLOADS)))
    } catch (_: ActivityNotFoundException) {
    } catch (_: SecurityException) {
    }
}

private enum class Open { APPS, DISTANCE, LAPTOPS }

@Composable
fun HomeScreen(
    desk: DeskState,
    serviceOn: Boolean,
    onOpenBluetooth: () -> Unit,
    onOpenAccessibility: () -> Unit,
) {
    val context = LocalContext.current
    val colors = fieldColors()
    EdgeToEdge(colors.dark)
    val feel = remember { Feel(context) }
    val apps = remember(desk.blocked) { desk.blocked.mapNotNull(context::appInfo).sortedBy { it.name.lowercase() } }
    var open by rememberSaveable { mutableStateOf<Open?>(null) }

    if (open == Open.DISTANCE) {
        DistanceScreen(desk) { open = null }
        return
    }
    var allSet by remember { mutableStateOf(desk.welcome) }
    LaunchedEffect(Unit) { if (allSet) Desk.seenWelcome() }

    val bluetoothOff = desk.ear == Ear.BLUETOOTH_OFF || desk.ear == Ear.NOT_ALLOWED
    val serviceOff = !serviceOn
    val idle = serviceOff || bluetoothOff
    val locked = desk.locked
    val signal = desk.signal
    val regions = remember { Regions() }
    val touch = remember { FieldTouch() }
    val bluetoothOn = rememberBluetoothOn()
    val nearby = rememberNearby(open == Open.LAPTOPS && bluetoothOn)

    var lastLocked by remember { mutableStateOf(desk.locked) }
    LaunchedEffect(desk.locked) {
        if (desk.locked != lastLocked) {
            if (desk.locked) feel.lock() else feel.unlock()
            lastLocked = desk.locked
        }
    }

    val headline = when {
        serviceOff || bluetoothOff -> "Off"
        locked -> "Near"
        else -> "Away"
    }
    val paragraph = when {
        serviceOff -> "Android turned Deskmate off. Turn it on again under Accessibility."
        bluetoothOff && locked -> "Turn on Bluetooth so your phone knows when you leave."
        bluetoothOff -> "Turn on Bluetooth so your phone notices your desk."
        allSet -> "All set. You can close Deskmate now."
        apps.isEmpty() -> "Choose the apps that pull you away from your work."
        locked -> "Your apps are locked. Step away and they let go."
        else -> "Your apps are open. Come back and they lock."
    }
    val reduced = !ValueAnimator.areAnimatorsEnabled()

    BoxWithConstraints(Modifier.fillMaxSize().background(colors.background).fieldTouch(touch)) {
        val w = maxWidth.value
        val h = maxHeight.value
        val maxH = maxHeight
        val headlineWidth = maxWidth - 94.dp
        FieldBackdrop(
            regions, colors,
            screen = FieldScreen.HOME,
            idle = idle,
            free = !locked,
            signal = if (idle) null else signal,
            edge = desk.edge,
            canMeasure = desk.canMeasure,
            measuring = false,
            measureStart = 0L,
            touch = touch,
        )
        if (!idle) {
            val pole = poleAt(FieldScreen.HOME, w, h)
            MarkLabel("Laptop", pole.x, pole.y + 16f, colors, regions, "markLaptop")
            if (signal != null) {
                val you = youAt(fraction(signal), w, h)
                if (you.x < w + 30f) MarkLabel("You", you.x, you.y + 16f, colors, regions, "markYou")
            }
        }

        Box(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        ) {
            Column(
                Modifier.fillMaxWidth().heightIn(min = maxH).safeDrawingPadding()
                    .padding(start = 24.dp, end = 24.dp, top = 26.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Crossfade(
                    targetState = headline to paragraph,
                    animationSpec = tween(if (reduced) 300 else 550),
                    label = "homeWords",
                ) { (head, body) ->
                    Column(Modifier.padding(end = 46.dp)) {
                        Headline(
                            head, colors.ink, headlineWidth,
                            Modifier.clearRegion(regions, "homeHeadline")
                                .semantics {
                                    heading()
                                    liveRegion = LiveRegionMode.Polite
                                },
                        )
                        Spacer(Modifier.height(12.dp))
                        Words(
                            body, Type.body, colors.ink,
                            Modifier.widthIn(max = 289.dp).clearRegion(regions, "homeParagraph")
                                .semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    }
                }

                Column(Modifier.fillMaxWidth().clearBand(regions, "homeBottom")) {
                    if (!serviceOff && !bluetoothOff && apps.isEmpty()) {
                        MainButton("Choose apps", colors, Modifier.fillMaxWidth()) { open = Open.APPS }
                        Spacer(Modifier.height(8.dp))
                    }
                    if (serviceOff) {
                        MainButton("Open Accessibility", colors, Modifier.fillMaxWidth(), onClick = onOpenAccessibility)
                    } else if (bluetoothOff) {
                        MainButton("Turn on Bluetooth", colors, Modifier.fillMaxWidth(), onClick = onOpenBluetooth)
                    } else {
                        HomeRow("Apps", if (apps.isEmpty()) "Choose" else apps.size.toString(), colors) { open = Open.APPS }
                        HomeRow("Reach", reachName(desk.edge.takeIf { desk.canMeasure }), colors) { open = Open.DISTANCE }
                        HomeRow(
                            "Laptop",
                            desk.laptops.singleOrNull()?.shortName ?: "${desk.laptops.size} laptops",
                            colors,
                        ) { open = Open.LAPTOPS }
                    }
                }
            }
        }
    }

    when (open) {
        Open.APPS -> AppsSheet(desk) { open = null }
        Open.LAPTOPS -> LaptopsSheet(desk, nearby) { open = null }
        Open.DISTANCE, null -> {}
    }
}

@Composable
private fun HomeRow(label: String, value: String, colors: FieldColors, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 48.dp).press(onClick = onClick)
        .semantics(mergeDescendants = true) {},
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
) {
    Words(label, Type.row, colors.ink)
    Words(value, Type.row.copy(fontWeight = FontWeight.Medium), colors.ink)
}

@Composable
fun MarkLabel(
    text: String,
    x: Float,
    y: Float,
    colors: FieldColors,
    regions: Regions,
    key: Any,
    background: Boolean = false,
) {
    val density = LocalDensity.current
    val style = Type.small.copy(fontWeight = FontWeight.Medium, lineHeight = 1.em)
    var mod: Modifier = Modifier
        .offset { IntOffset((x * density.density).roundToInt(), (y * density.density).roundToInt()) }
        .graphicsLayer { translationX = -size.width / 2f }
    if (background) mod = mod.background(colors.background).padding(horizontal = 6.dp, vertical = 3.dp)
    BasicText(
        text,
        mod.clearRegion(regions, key),
        style.copy(color = colors.ink),
        maxLines = 1,
        softWrap = false,
    )
}

fun reachName(edge: Int?) = when {
    edge == null -> "Anywhere"
    edge >= -72 -> "At the desk"
    else -> "In the room"
}

/** "MacBook Pro" for "Mihir’s MacBook Pro". */
val Laptop.shortName get() = displayName.split("’s ", "'s ", limit = 2).last()

// --- Distance ---

private class Reach(val edge: Int?)

private val edges = -90..-45

private fun edgeK(edge: Int?): Float = if (edge == null) 1f else fraction(edge - Proximity.EDGE_DB)

private fun edgeAt(k: Float): Int? {
    val lock = (NEAREST_DBM + k * (FARTHEST_DBM - NEAREST_DBM)).roundToInt() + Proximity.EDGE_DB
    return if (lock < edges.first) null else lock.coerceAtMost(edges.last)
}

@Composable
private fun DistanceScreen(desk: DeskState, onDone: () -> Unit) {
    val context = LocalContext.current
    val colors = fieldColors()
    EdgeToEdge(colors.dark)
    val feel = remember { Feel(context) }
    BackHandler { onDone() }
    val regions = remember { Regions() }
    val canMeasure = desk.canMeasure
    var dragged by remember { mutableStateOf<Reach?>(null) }
    var measuring by remember { mutableStateOf(false) }
    var measureStart by remember { mutableLongStateOf(0L) }
    var secondsLeft by remember { mutableIntStateOf(10) }
    var note by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }
    val activeDrag = dragged
    val edge = if (activeDrag != null) activeDrag.edge else desk.edge
    val edgeState = rememberUpdatedState(edge)
    val measuringState = rememberUpdatedState(measuring)
    val canMeasureState = rememberUpdatedState(canMeasure)
    val signal = desk.signal

    LaunchedEffect(measuring) {
        if (!measuring) return@LaunchedEffect
        val levels = ArrayList<Int>(10)
        for (i in 1..10) {
            delay(1_000)
            secondsLeft = 10 - i
            Desk.state.value.signal?.let(levels::add)
        }
        measuring = false
        if (levels.size >= 5) {
            val sorted = levels.sorted()
            Desk.setDesk(sorted[sorted.size / 2])
            failed = false
            note = "Set from where you are now."
            feel.success()
        } else {
            failed = true
            note = "Your phone couldn’t hear your laptop. Check that Deskmate is open on it."
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(colors.background)) {
        val w = maxWidth.value
        val h = maxHeight.value
        val wDp = maxWidth
        val hDp = maxHeight
        val poleX = w / 2f
        val poleY = h * 0.33f
        val baseRadius = (min(w * 0.5f, h * 0.33f) - 20f).coerceAtLeast(1f)
        val upperFraction = 0.64f
        val upperH = hDp * upperFraction

        FieldBackdrop(
            regions, colors,
            screen = FieldScreen.DISTANCE,
            idle = !canMeasure,
            free = !desk.locked,
            signal = signal,
            edge = edge,
            canMeasure = canMeasure,
            measuring = measuring,
            measureStart = measureStart,
        )

        if (canMeasure && signal != null) {
            val you = youOnRing(fraction(signal), w, h)
            if (you.x in -20f..w + 20f) {
                MarkLabel("You", you.x, you.y + 14f, colors, regions, "distanceYou", background = true)
            }
        }

        val k = edgeK(edge)
        val dragModifier = Modifier
            .fillMaxWidth()
            .height(upperH)
            .then(
                if (canMeasure) Modifier
                    .pointerInput(w, h) {
                        val d = density
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            if (measuringState.value || !canMeasureState.value) return@awaitEachGesture
                            val startEdge = edgeState.value
                            val startK = edgeK(startEdge)
                            val dist0 = sqrt((down.position.x / d - poleX) * (down.position.x / d - poleX) + (down.position.y / d - poleY) * (down.position.y / d - poleY))
                            var last = startEdge
                            var bucket = reachBucket(last)
                            while (true) {
                                val change = awaitPointerEvent().changes.firstOrNull() ?: break
                                if (!change.pressed) break
                                val dist = sqrt((change.position.x / d - poleX) * (change.position.x / d - poleX) + (change.position.y / d - poleY) * (change.position.y / d - poleY))
                                val nextK = (startK + (dist - dist0) / baseRadius).coerceIn(0f, 1f)
                                val next = edgeAt(nextK)
                                if (next != last) {
                                    last = next
                                    dragged = Reach(next)
                                    val b = reachBucket(next)
                                    if (b != bucket) {
                                        bucket = b
                                        feel.selection()
                                    }
                                }
                                change.consume()
                            }
                            Desk.setEdge(last)
                            dragged = null
                        }
                    }
                    .semantics {
                        contentDescription = "How far it holds"
                        stateDescription = reachName(edge)
                        progressBarRangeInfo = ProgressBarRangeInfo(k, 0f..1f, 19)
                        setProgress { value ->
                            val next = edgeAt(value.coerceIn(0f, 1f))
                            dragged = null
                            Desk.setEdge(next)
                            true
                        }
                    }
                    .focusable()
                    .onKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                        val dir = when (event.key) {
                            Key.DirectionRight, Key.DirectionUp -> 1
                            Key.DirectionLeft, Key.DirectionDown -> -1
                            else -> 0
                        }
                        if (dir == 0) return@onKeyEvent false
                        val next = edgeAt((edgeK(edge) + dir / 65f).coerceIn(0f, 1f))
                        Desk.setEdge(next)
                        feel.selection()
                        true
                    }
                else Modifier
            )
        Box(Modifier.align(Alignment.TopCenter).then(dragModifier))

        Column(
            Modifier.align(Alignment.BottomStart).fillMaxWidth()
                .height(hDp - upperH)
                .verticalScroll(rememberScrollState())
                .clearBand(regions, "distanceText")
                .padding(horizontal = 24.dp)
                .navigationBarsPadding(),
        ) {
            Words("How far does it hold?", Type.title, colors.ink, Modifier.clearRegion(regions, "distanceTitle"))
            if (!canMeasure) {
                Spacer(Modifier.height(5.dp))
                Words(
                    "Right now your phone only knows whether your laptop is in Bluetooth range, and that can include " +
                        "the next room. With Deskmate open on your laptop, it can tell your desk from the sofa.",
                    Type.body, colors.ink, Modifier.clearRegion(regions, "distanceBody"),
                )
                Spacer(Modifier.height(16.dp))
                MainButton("Get Deskmate for your laptop", colors, Modifier.fillMaxWidth()) { context.openDownloads() }
                Spacer(Modifier.height(8.dp))
                SecondButton("Done", colors, Modifier.fillMaxWidth(), onClick = onDone)
            } else {
                Spacer(Modifier.height(5.dp))
                Words("Drag the ring. Past it, your apps open.", Type.body, colors.ink)
                Spacer(Modifier.height(4.dp))
                val openWord = if (edge == null) "Apps open when Bluetooth loses you."
                else "Apps open past −${abs(edge - Proximity.EDGE_DB)}."
                val read = signal?.let { "You’re at −${abs(it)}. $openWord" } ?: openWord
                Words(read, Type.body, colors.ink)
                Spacer(Modifier.height(16.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (measuring) {
                        SecondButton(
                            "$secondsLeft seconds left", colors, Modifier.weight(1f),
                            onClick = {},
                        )
                    } else {
                        MainButton("Measure my desk", colors, Modifier.weight(1f)) {
                            failed = false
                            note = null
                            secondsLeft = 10
                            measureStart = SystemClock.elapsedRealtime()
                            measuring = true
                            feel.tap()
                        }
                    }
                    SecondButton("Done", colors, Modifier.widthIn(min = 88.dp), onClick = onDone)
                }
                Spacer(Modifier.height(12.dp))
                val shown = when {
                    measuring -> "Stay as you are."
                    failed -> "Your phone couldn’t hear your laptop. Check that Deskmate is open on it."
                    note != null -> note!!
                    else -> "Sit where you work first, then tap."
                }
                Words(shown, Type.small, colors.ink, Modifier.padding(bottom = 8.dp))
            }
        }
    }
}

private fun reachBucket(edge: Int?): Int = if (edge == null) 3 else (edge + 100) / 6
