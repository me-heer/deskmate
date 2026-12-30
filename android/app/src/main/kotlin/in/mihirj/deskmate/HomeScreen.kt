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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.sqrt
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
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val labelStyle = remember(Type.small, density) {
        Type.small.copy(fontWeight = FontWeight.Medium, lineHeight = 1.em)
    }
    val labelWidths = remember(labelStyle, density) {
        measurer.textWidth("Laptop", labelStyle, density).value to
            measurer.textWidth("You", labelStyle, density).value
    }

    if (open == Open.DISTANCE) {
        DistanceScreen(desk) { open = null }
        return
    }
    var allSet by remember { mutableStateOf(desk.welcome) }
    LaunchedEffect(Unit) { if (allSet) Desk.seenWelcome() }

    val bluetoothOff = desk.ear == Ear.BLUETOOTH_OFF || desk.ear == Ear.NOT_ALLOWED
    val serviceOff = !serviceOn
    val locked = desk.locked
    val signal = desk.signal
    val noSignal = !serviceOff && !bluetoothOff && !locked && desk.notHeard
    val stopped = noSignal && desk.stopped != null
    val stoppedLaptop = desk.laptops.firstOrNull { it.address.equals(desk.stopped, true) }
        ?: desk.laptops.singleOrNull()
    val idle = serviceOff || bluetoothOff || stopped
    val regions = remember { Regions() }
    val touch = remember { FieldTouch() }
    val bluetoothOn = rememberBluetoothOn()
    val nearby = rememberNearby(open == Open.LAPTOPS && bluetoothOn)

    val headline = when {
        serviceOff || bluetoothOff -> "Off"
        locked -> "Near"
        stopped && apps.isNotEmpty() -> "No signal"
        else -> "Away"
    }
    val inTrial = desk.inTrial()
    val paragraph = when {
        serviceOff -> "Android turned Deskmate off. Turn it on again under Accessibility."
        bluetoothOff && locked -> "Turn on Bluetooth so your phone knows when you leave."
        bluetoothOff -> "Turn on Bluetooth so your phone notices your desk."
        apps.isEmpty() && locked && !inTrial -> "Step away from your desk to choose apps."
        apps.isEmpty() -> "Choose the apps that pull you away from your work."
        stopped -> "Deskmate isn’t answering on ${stoppedLaptop?.shortName ?: "your laptop"}, so nothing locks. Wake the laptop or open Deskmate on it."
        noSignal -> "Your apps are open. Your phone can’t hear your laptop. At your desk? Open Deskmate on it."
        allSet -> "All set. You can close Deskmate now."
        locked -> "Your apps are locked. Step away and they let go."
        else -> "Your apps are open. Come back and they lock."
    }
    val reduced = !ValueAnimator.areAnimatorsEnabled()

    BoxWithConstraints(Modifier.fillMaxSize().background(colors.background).fieldTouch(touch)) {
        val w = maxWidth.value
        val h = maxHeight.value
        val maxH = maxHeight
        val headlineWidth = maxWidth - 94.dp
        val pole = poleAt(FieldScreen.HOME, w, h)
        val youStop = minOf(
            pole.x + (labelWidths.first + labelWidths.second) / 2f + 10f,
            w - labelWidths.second / 2f - 8f,
        )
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
            youStop = youStop,
            touch = touch,
        )
        if (!idle) {
            MarkLabel("Laptop", pole.x, pole.y + 16f, colors, regions, "markLaptop")
            if (signal != null) {
                val you = youAt(fraction(signal), w, h, youStop)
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
                    if (!serviceOff && !bluetoothOff && apps.isEmpty() && (!locked || inTrial)) {
                        MainButton("Choose apps", colors, Modifier.fillMaxWidth()) { open = Open.APPS }
                        Spacer(Modifier.height(8.dp))
                    }
                    if (serviceOff) {
                        MainButton("Open Accessibility", colors, Modifier.fillMaxWidth(), onClick = onOpenAccessibility)
                    } else if (bluetoothOff) {
                        MainButton("Turn on Bluetooth", colors, Modifier.fillMaxWidth(), onClick = onOpenBluetooth)
                    } else {
                        HomeRow("Apps", if (apps.isEmpty()) "Choose" else apps.size.toString(), colors) { open = Open.APPS }
                        HomeRow("Reach", reachName(desk.edge.takeIf { desk.canMeasure }, desk.roomReach), colors) { open = Open.DISTANCE }
                        HomeRow(
                            "Laptop",
                            if (noSignal) "No signal"
                            else desk.laptops.singleOrNull()?.shortName ?: "${desk.laptops.size} laptops",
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

fun reachName(edge: Int?, room: Boolean = false) = when {
    edge == null -> "Anywhere"
    room -> "In the room"
    edge >= -72 -> "At the desk"
    else -> "In the room"
}

/** "MacBook Pro" for "Mihir’s MacBook Pro". */
val Laptop.shortName get() = displayName.split("’s ", "'s ", limit = 2).last()

// --- Distance ---

private class Reach(val edge: Int?)

private enum class Measuring { DESK, ROOM }

private const val HEARD_NONE = "Your phone couldn’t hear your laptop. Check that Deskmate is open on it."

private class Panel(
    val height: Dp,
    val read: Dp,
    val row: Dp,
    val note: Dp,
    val roomText: Dp,
    val roomButton: Dp,
)

private fun TextMeasurer.textHeight(text: String, style: TextStyle, width: Dp, density: Density): Dp {
    val max = with(density) { width.coerceAtLeast(0.dp).toPx() }.toInt().coerceAtLeast(0)
    val result = measure(AnnotatedString(text), style, constraints = Constraints(maxWidth = max))
    return with(density) { result.size.height.toDp() }
}

private fun TextMeasurer.textWidth(text: String, style: TextStyle, density: Density): Dp {
    val result = measure(AnnotatedString(text), style)
    return with(density) { result.size.width.toDp() }
}

private fun TextMeasurer.buttonHeight(text: String, style: TextStyle, width: Dp, density: Density): Dp =
    maxOf(52.dp, textHeight(text, style, (width - 48.dp).coerceAtLeast(0.dp), density) + 28.dp)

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
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var dragged by remember { mutableStateOf<Reach?>(null) }
    var measuring by remember { mutableStateOf<Measuring?>(null) }
    var measureStart by remember { mutableLongStateOf(0L) }
    var secondsLeft by remember { mutableIntStateOf(10) }
    var note by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }
    val activeDrag = dragged
    val edge = if (activeDrag != null) activeDrag.edge else desk.edge
    val canMeasure = desk.canMeasure
    val edgeState = rememberUpdatedState(edge)
    val measuringState = rememberUpdatedState(measuring)
    val canMeasureState = rememberUpdatedState(canMeasure)
    val signal = desk.signal

    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                measuring = null
                failed = false
                note = null
                secondsLeft = 10
                measureStart = 0L
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(measuring, lifecycle) {
        when (measuring) {
            null -> return@LaunchedEffect
            Measuring.DESK -> {
                val levels = ArrayList<Int>(10)
                repeat(10) {
                    delay(1_000)
                    if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return@LaunchedEffect
                    secondsLeft = 10 - (it + 1)
                    Desk.state.value.signal?.let(levels::add)
                }
                if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return@LaunchedEffect
                measuring = null
                if (levels.size >= 5) {
                    val sorted = levels.sorted()
                    Desk.setDesk(sorted[sorted.size / 2])
                    failed = false
                    note = "Set from where you are now."
                    feel.success()
                } else {
                    failed = true
                    note = HEARD_NONE
                }
            }
            Measuring.ROOM -> {
                val levels = ArrayList<Int>(30)
                repeat(30) {
                    delay(1_000)
                    if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return@LaunchedEffect
                    secondsLeft = 30 - (it + 1)
                    Desk.state.value.recentSignal?.let(levels::add)
                }
                if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return@LaunchedEffect
                measuring = null
                if (Desk.setRoomEdge(levels)) {
                    failed = false
                    note = "Set for the whole room."
                    feel.success()
                } else {
                    failed = true
                    note = HEARD_NONE
                }
            }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(colors.background)) {
        val w = maxWidth.value
        val wDp = maxWidth
        val hDp = maxHeight
        val screenDensity = LocalDensity.current
        val measurer = rememberTextMeasurer()
        val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val contentWidth = (wDp - 48.dp).coerceAtLeast(0.dp)
        val panel = remember(contentWidth, hDp, screenDensity, navBottom) {
            val bottom = 20.dp + navBottom
            val title = measurer.textHeight("How far does it hold?", Type.title, contentWidth, screenDensity)
            val drag = measurer.textHeight("Drag the ring. Past it, your apps open.", Type.body, contentWidth, screenDensity)
            val read = listOf(
                "Apps open when Bluetooth loses you.",
                "You’re at −100. Apps open when Bluetooth loses you.",
                "You’re at −100. Apps open past −100.",
            ).maxOf { measurer.textHeight(it, Type.body, contentWidth, screenDensity) }
            val doneWidth = maxOf(88.dp, measurer.textWidth("Done", Type.body, screenDensity) + 48.dp)
                .coerceAtMost(contentWidth)
            val mainWidth = (contentWidth - 10.dp - doneWidth).coerceAtLeast(0.dp)
            val row = maxOf(
                measurer.buttonHeight("Done", Type.body, doneWidth, screenDensity),
                listOf("Measure my desk", "10 seconds left", "0 seconds left").maxOf {
                    measurer.buttonHeight(it, Type.body, mainWidth, screenDensity)
                },
            )
            val noteHeight = listOf(
                "Sit where you work first, then tap.",
                "Stay as you are.",
                "Walk along the walls and pause in the corners.",
                HEARD_NONE,
                "Set from where you are now.",
                "Set for the whole room.",
            ).maxOf { measurer.textHeight(it, Type.small, contentWidth, screenDensity) }
            val roomText = measurer.textHeight(
                "Want your apps locked in the whole room? Walk around it once.",
                Type.body, contentWidth, screenDensity,
            )
            val roomButton = listOf("Measure my room", "30 seconds left", "0 seconds left").maxOf {
                measurer.buttonHeight(it, Type.body, contentWidth, screenDensity)
            }
            val withRoom = title + 5.dp + drag + 4.dp + read + 16.dp + row + 12.dp +
                noteHeight + 16.dp + roomText + 8.dp + roomButton + bottom
            val noMeasureBody = measurer.textHeight(
                "Right now your phone only knows whether your laptop is in Bluetooth range, and that can include " +
                    "the next room. With Deskmate open on your laptop, it can tell your desk from the sofa.",
                Type.body, contentWidth, screenDensity,
            )
            val without = title + 5.dp + noMeasureBody + 16.dp +
                measurer.buttonHeight("Get Deskmate for your laptop", Type.body, contentWidth, screenDensity) + 8.dp +
                measurer.buttonHeight("Done", Type.body, contentWidth, screenDensity) + bottom
            Panel(
                height = minOf(maxOf(withRoom, without), hDp * 0.50f),
                read = read,
                row = row,
                note = noteHeight,
                roomText = roomText,
                roomButton = roomButton,
            )
        }
        val panelHeight = panel.height
        val ringHeight = (hDp - panelHeight).coerceAtLeast(1.dp)
        val ring = ringHeight.value
        val pole = poleAt(FieldScreen.DISTANCE, w, ring)
        val poleX = pole.x
        val poleY = pole.y
        val baseRadius = ringTravel(w, ring)

        FieldBackdrop(
            regions, colors,
            screen = FieldScreen.DISTANCE,
            idle = !canMeasure,
            free = !desk.locked,
            signal = signal,
            edge = edge,
            canMeasure = canMeasure,
            measuring = measuring != null,
            measureStart = measureStart,
            measureSeconds = if (measuring == Measuring.ROOM) 30 else 10,
            ringHeight = ring,
        )

        if (canMeasure && signal != null) {
            val you = youOnRing(fraction(signal), w, ring)
            if (you.x in -20f..w + 20f) {
                MarkLabel("You", you.x, you.y + 14f, colors, regions, "distanceYou", background = true)
            }
        }

        val k = edgeK(edge)
        val dragModifier = Modifier
            .fillMaxWidth()
            .height(ringHeight)
            .then(
                if (canMeasure) Modifier
                    .pointerInput(w, ring) {
                        val d = density
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            if (measuringState.value != null || !canMeasureState.value) return@awaitEachGesture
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
                        stateDescription = reachName(edge, activeDrag == null && desk.roomReach)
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

        Box(
            Modifier.align(Alignment.BottomStart).fillMaxWidth()
                .height(panelHeight)
                .background(colors.background)
                .clearBand(regions, "distanceText"),
        ) {
            Column(
                Modifier.fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp)
                    .padding(bottom = 20.dp + navBottom),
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
                    Box(Modifier.height(panel.read)) {
                        Words(read, Type.body, colors.ink)
                    }
                    Spacer(Modifier.height(16.dp))
                    Row(
                        Modifier.fillMaxWidth().height(panel.row),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (measuring == Measuring.DESK) {
                            SecondButton(
                                "$secondsLeft seconds left", colors, Modifier.weight(1f),
                                onClick = {},
                            )
                        } else {
                            MainButton("Measure my desk", colors, Modifier.weight(1f), enabled = measuring == null) {
                                failed = false
                                note = null
                                secondsLeft = 10
                                measureStart = SystemClock.elapsedRealtime()
                                measuring = Measuring.DESK
                                feel.tap()
                            }
                        }
                        SecondButton("Done", colors, Modifier.widthIn(min = 88.dp), onClick = onDone)
                    }
                    Spacer(Modifier.height(12.dp))
                    val shown = when {
                        measuring == Measuring.DESK -> "Stay as you are."
                        measuring == Measuring.ROOM -> "Walk along the walls and pause in the corners."
                        failed -> HEARD_NONE
                        note != null -> note!!
                        else -> "Sit where you work first, then tap."
                    }
                    Box(Modifier.height(panel.note)) {
                        Words(shown, Type.small, colors.ink)
                    }
                    Spacer(Modifier.height(16.dp))
                    Box(Modifier.height(panel.roomText)) {
                        Words(
                            "Want your apps locked in the whole room? Walk around it once.",
                            Type.body, colors.ink,
                            Modifier.clearRegion(regions, "distanceRoomText"),
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    SecondButton(
                        if (measuring == Measuring.ROOM) "$secondsLeft seconds left" else "Measure my room",
                        colors, Modifier.fillMaxWidth().height(panel.roomButton),
                        enabled = measuring == null || measuring == Measuring.ROOM,
                        onClick = {
                            if (measuring == null) {
                                failed = false
                                note = null
                                secondsLeft = 30
                                measureStart = SystemClock.elapsedRealtime()
                                measuring = Measuring.ROOM
                                feel.tap()
                            }
                        },
                    )
                }
            }
        }
    }
}

private fun reachBucket(edge: Int?): Int = if (edge == null) 3 else (edge + 100) / 6
