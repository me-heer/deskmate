package `in`.mihirj.deskmate

import android.animation.ValueAnimator
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.PowerManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** Covers a blocked app until the user leaves their desk. */
class BlockedActivity : ComponentActivity() {
    private var app by mutableStateOf("")
    private var backgrounded = false
    private var pendingAppear = true
    private val feel by lazy { Feel(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Type.load(this)
        Desk.load(this)
        app = intent.getStringExtra(APP).orEmpty()
        setContent {
            val desk by Desk.state.collectAsState()
            val colors = fieldColors()
            EdgeToEdge(colors.dark)
            val context = LocalContext.current
            val owner = LocalLifecycleOwner.current
            val density = LocalDensity.current.density
            val info = remember(app) { context.appInfo(app) }
            val name = info?.name ?: "This app"
            val locked = desk.locked
            val regions = remember { Regions() }
            val touch = remember { FieldTouch() }
            val reduced = !ValueAnimator.areAnimatorsEnabled()
            val visible = rememberVisible()
            val power = remember(context) { context.getSystemService(PowerManager::class.java) }
            val saturation by animateFloatAsState(if (locked) 0f else 1f, tween(600), label = "saturation")
            val matrix = remember { ColorMatrix() }
            matrix.setToSaturation(saturation)

            fun openApp() {
                try {
                    packageManager.getLaunchIntentForPackage(app)?.let(::startActivity)
                } catch (_: ActivityNotFoundException) {
                } catch (_: SecurityException) {
                }
                finish()
            }

            BackHandler { goHome() }
            var lastLocked by remember { mutableStateOf(locked) }
            DisposableEffect(owner.lifecycle) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_RESUME || event == Lifecycle.Event.ON_PAUSE ||
                        event == Lifecycle.Event.ON_STOP
                    ) {
                        lastLocked = Desk.state.value.locked
                    }
                }
                owner.lifecycle.addObserver(observer)
                onDispose { owner.lifecycle.removeObserver(observer) }
            }
            LaunchedEffect(locked, visible) {
                val canSee = visible && owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                    power?.isInteractive != false
                if (!canSee) {
                    lastLocked = locked
                    return@LaunchedEffect
                }
                if (lastLocked != locked) {
                    if (locked) feel.lock() else feel.unlock()
                }
                lastLocked = locked
            }
            LaunchedEffect(locked) {
                if (!locked) {
                    owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                        delay(1_200)
                        if (!Desk.state.value.locked) openApp()
                    }
                }
            }

            BoxWithConstraints(Modifier.fillMaxSize().background(colors.background).fieldTouch(touch)) {
                val w = maxWidth.value
                val h = maxHeight.value
                val maxH = maxHeight
                val headlineWidth = maxWidth - 94.dp
                FieldBackdrop(
                    regions, colors,
                    screen = FieldScreen.COVER,
                    idle = false,
                    free = !locked,
                    signal = desk.signal,
                    edge = desk.edge,
                    canMeasure = false,
                    measuring = false,
                    measureStart = 0L,
                    touch = touch,
                )
                val pole = poleAt(FieldScreen.COVER, w, h)
                if (info != null) {
                    Image(
                        info.icon, null,
                        Modifier
                            .offset { IntOffset(((pole.x - 46f) * density).roundToInt(), ((pole.y - 46f) * density).roundToInt()) }
                            .size(92.dp)
                            .clip(RoundedCornerShape(22.dp)),
                        colorFilter = ColorFilter.colorMatrix(matrix),
                    )
                }

                Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    Column(
                        Modifier.fillMaxWidth().heightIn(min = maxH).safeDrawingPadding()
                            .padding(start = 24.dp, end = 24.dp, top = 26.dp, bottom = 24.dp),
                        verticalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceBetween,
                    ) {
                        Crossfade(
                            targetState = locked,
                            animationSpec = tween(if (reduced) 300 else 550),
                            label = "coverWords",
                        ) { isLocked ->
                            val head = if (isLocked) "Locked" else "Open"
                            val body = if (isLocked) "Step away from your desk and $name lets go."
                            else "You left your desk, so $name is yours."
                            Column(Modifier.padding(end = 46.dp)) {
                                Headline(
                                    head, colors.ink, headlineWidth,
                                    Modifier.clearRegion(regions, "coverHeadline")
                                        .semantics {
                                            heading()
                                            liveRegion = LiveRegionMode.Polite
                                        },
                                )
                                Spacer(Modifier.height(12.dp))
                                Words(
                                    body, Type.body, colors.ink,
                                    Modifier.clearRegion(regions, "coverParagraph")
                                        .semantics { liveRegion = LiveRegionMode.Polite },
                                )
                            }
                        }

                        Box(Modifier.fillMaxWidth().clearBand(regions, "coverBottom")) {
                            if (locked) {
                                MainButton("Close $name", colors, Modifier.fillMaxWidth()) { goHome() }
                            } else {
                                MainButton("Open $name", colors, Modifier.fillMaxWidth()) { openApp() }
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        app = intent.getStringExtra(APP).orEmpty()
        if (backgrounded) pendingAppear = true
    }

    override fun onResume() {
        super.onResume()
        backgrounded = false
        if (pendingAppear) {
            pendingAppear = false
            if (Desk.state.value.locked && getSystemService(PowerManager::class.java)?.isInteractive != false) {
                feel.lock()
            }
        }
    }

    override fun onStop() {
        backgrounded = true
        super.onStop()
    }

    private fun goHome() {
        try {
            startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
        } catch (_: SecurityException) {
        }
        finish()
    }

    companion object {
        private const val APP = "app"

        fun intent(context: Context, app: String): Intent = Intent(context, BlockedActivity::class.java)
            .putExtra(APP, app)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
    }
}
