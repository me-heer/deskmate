package `in`.mihirj.deskmate

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** What still stands between the user and a locked phone, in the order they fix it. */
enum class Step { MEET, SIT, DESK, DONE }

@Composable
fun SetupScreen(
    step: Step,
    desk: DeskState,
    nearby: List<Nearby>,
    paired: List<Laptop>,
    bluetoothOn: Boolean,
    showRestrictedHelp: Boolean,
    onAllow: () -> Unit,
    onOpenAccessibility: () -> Unit,
    onOpenAppInfo: () -> Unit,
    onOpenDownloads: () -> Unit,
    onLink: (Laptop) -> Unit,
    onOpenBluetooth: () -> Unit,
) {
    val colors = fieldColors()
    EdgeToEdge(colors.dark)
    val regions = remember { Regions() }
    val touch = remember { FieldTouch() }
    var fallback by rememberSaveable { mutableStateOf(false) }
    var picked by remember { mutableStateOf<String?>(null) }
    var manualPick by remember { mutableStateOf(false) }
    val bluetoothOff = step == Step.DESK && !bluetoothOn
    val found = step == Step.DESK && bluetoothOn && nearby.isNotEmpty() && !fallback
    val idle = !found

    val headline = when {
        bluetoothOff -> "Off"
        step == Step.MEET -> "Hello"
        step == Step.SIT -> "Allow"
        else -> "Laptop"
    }
    val lines: List<String> = when {
        bluetoothOff -> listOf("Turn on Bluetooth so your phone notices your desk.")
        step == Step.MEET -> listOf(
            "At your desk, your phone locks the apps that distract you. Walk away and they open.",
            "It needs Bluetooth to notice your laptop. Android calls this “Nearby devices”.",
        )
        step == Step.SIT -> listOf(
            "Turn on Deskmate under Accessibility. It then sees which app you open. It can’t read your screen.",
        )
        fallback -> listOf(
            if (paired.isEmpty()) "Pair it with this phone once, then choose it here." else "Pick the laptop on your desk.",
        )
        nearby.isEmpty() -> listOf("Open Deskmate on your laptop. Your phone finds it by itself.")
        else -> listOf("Is this the one on your desk?")
    }

    LaunchedEffect(nearby.toList(), manualPick) {
        if (!manualPick || picked == null || nearby.none { it.laptop.address == picked }) {
            picked = nearby.firstOrNull()?.laptop?.address
            if (nearby.none { it.laptop.address == picked }) manualPick = false
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(colors.background).fieldTouch(touch)) {
        val maxH = maxHeight
        val headlineWidth = maxWidth - 94.dp
        FieldBackdrop(
            regions, colors,
            screen = FieldScreen.SETUP,
            idle = idle,
            free = false,
            signal = null,
            edge = null,
            canMeasure = false,
            measuring = false,
            measureStart = 0L,
            touch = touch,
        )
        Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Column(
                Modifier.fillMaxWidth().heightIn(min = maxH).safeDrawingPadding()
                    .padding(start = 24.dp, end = 24.dp, top = 26.dp, bottom = 24.dp),
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceBetween,
            ) {
                Column(Modifier.padding(end = 46.dp)) {
                    Headline(
                        headline, colors.ink, headlineWidth,
                        Modifier.clearRegion(regions, "setupHeadline")
                            .semantics {
                                heading()
                                liveRegion = LiveRegionMode.Polite
                            },
                    )
                    Spacer(Modifier.height(12.dp))
                    lines.forEachIndexed { i, line ->
                        if (i > 0) Spacer(Modifier.height(8.dp))
                        Words(
                            line, Type.body, colors.ink,
                            Modifier.clearRegion(regions, "setupLine$i")
                                .semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    }
                }

                Column(Modifier.fillMaxWidth().clearBand(regions, "setupBottom")) {
                    when {
                        bluetoothOff -> MainButton("Turn on Bluetooth", colors, Modifier.fillMaxWidth(), onClick = onOpenBluetooth)
                        step == Step.MEET -> MainButton("Allow Bluetooth", colors, Modifier.fillMaxWidth(), onClick = onAllow)
                        step == Step.SIT -> {
                            MainButton("Open Accessibility", colors, Modifier.fillMaxWidth(), onClick = onOpenAccessibility)
                            if (showRestrictedHelp) {
                                Spacer(Modifier.height(12.dp))
                                Words(
                                    "Does Android say “Restricted setting”? Open App info, tap ⋮ at the top, then “Allow restricted settings”.",
                                    Type.small, colors.ink,
                                )
                                TextButton("Open App info", colors, Modifier.align(Alignment.Start), onClick = onOpenAppInfo)
                            }
                        }
                        fallback -> {
                            if (paired.isEmpty()) {
                                MainButton("Open Bluetooth settings", colors, Modifier.fillMaxWidth(), onClick = onOpenBluetooth)
                            } else {
                                Column(Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                                    paired.forEach { laptop ->
                                        Row(
                                            Modifier.fillMaxWidth().heightIn(min = 58.dp)
                                                .clickable(role = Role.Button) { onLink(laptop) }
                                                .padding(vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(14.dp),
                                        ) {
                                            FieldCheck(false, colors)
                                            Words(laptop.displayName, Type.body, colors.ink, Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            TextButton("Back", colors, Modifier.align(Alignment.Start)) { fallback = false }
                        }
                        nearby.isEmpty() -> {
                            MainButton("Get Deskmate for your laptop", colors, Modifier.fillMaxWidth(), onClick = onOpenDownloads)
                            Spacer(Modifier.height(8.dp))
                            TextButton("Use a paired laptop", colors, Modifier.align(Alignment.Start)) { fallback = true }
                        }
                        else -> {
                            val selected = nearby.firstOrNull { it.laptop.address == picked }?.laptop
                                ?: nearby.first().laptop
                            Column(Modifier.fillMaxWidth()) {
                                nearby.forEach { item ->
                                    val on = item.laptop.address == selected.address
                                    Row(
                                        Modifier.fillMaxWidth().heightIn(min = 58.dp)
                                            .clickable(role = Role.Checkbox) {
                                                manualPick = true
                                                picked = item.laptop.address
                                            }
                                            .padding(vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(14.dp),
                                    ) {
                                        FieldCheck(on, colors)
                                        Words(
                                            item.laptop.displayName, Type.body.copy(fontWeight = FontWeight.Normal), colors.ink,
                                            Modifier.weight(1f),
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(12.dp))
                            MainButton("This is my desk", colors, Modifier.fillMaxWidth()) { onLink(selected) }
                        }
                    }
                }
            }
        }
    }
}
