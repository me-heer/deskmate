package `in`.mihirj.deskmate

import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Sheet(
    title: String,
    colors: FieldColors,
    onClose: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) = ModalBottomSheet(
    onDismissRequest = onClose,
    sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    shape = RectangleShape,
    containerColor = colors.background,
    contentColor = colors.ink,
    scrimColor = Color.Black.copy(alpha = 0.35f),
    dragHandle = null,
    tonalElevation = 0.dp,
) {
    Column(Modifier.padding(horizontal = 24.dp).padding(top = 26.dp, bottom = 20.dp)) {
        Words(title, Type.title, colors.ink, Modifier.semantics { heading() })
        content()
    }
}

@Composable
fun AppsSheet(desk: DeskState, onClose: () -> Unit) {
    val colors = fieldColors()
    val context = LocalContext.current
    val apps by produceState<List<AppInfo>?>(null) {
        value = withContext(Dispatchers.Default) {
            val pm = context.packageManager
            fun ids(category: String) = pm
                .queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(category), 0)
                .map { it.activityInfo.packageName }.toSet()
            // Locking the home screen or Settings would leave no way around the phone.
            val essential = ids(Intent.CATEGORY_HOME) + "com.android.settings" + context.packageName
            (ids(Intent.CATEGORY_LAUNCHER) - essential).mapNotNull(context::appInfo)
                .sortedWith(compareBy({ it.id !in desk.blocked }, { it.name.lowercase() }))
        }
    }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(desk.phaseStart) {
        val start = desk.phaseStart ?: return@LaunchedEffect
        if (start <= 0) return@LaunchedEffect
        while (true) {
            now = System.currentTimeMillis()
            val left = start + Desk.PHASE_MS - now
            if (left <= 0 || now < start) break
            delay(minOf(left, 1_000L))
        }
        now = System.currentTimeMillis()
    }
    val editing = desk.canEditApps(now)
    Sheet("Which apps?", colors, onClose) {
        when {
            desk.inTrial(now) -> {
                Spacer(Modifier.height(8.dp))
                Words(
                    "For the first day, you can change this list at your desk. After that, only when you step away.",
                    Type.body, colors.ink,
                )
            }
            desk.locked -> {
                Spacer(Modifier.height(8.dp))
                Words("Step away from your desk to change this list.", Type.body, colors.ink)
            }
        }
        Spacer(Modifier.height(12.dp))
        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(max = 420.dp)) {
            items(apps.orEmpty(), key = { it.id }) { app ->
                val on = app.id in desk.blocked
                CheckRow(app.name, on, enabled = editing, colors, app) {
                    Desk.setBlocked(app.id, it)
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        MainButton("Done", colors, Modifier.fillMaxWidth(), onClick = onClose)
    }
}

@Composable
fun LaptopsSheet(desk: DeskState, nearby: List<Nearby>, onClose: () -> Unit) {
    val colors = fieldColors()
    val linked = desk.laptops.map { it.address.lowercase() }.toSet()
    val others = nearby.filter { it.laptop.address.lowercase() !in linked }
    Sheet("Which laptop?", colors, onClose) {
        Spacer(Modifier.height(12.dp))
        Column(Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
            desk.laptops.forEach { laptop ->
                val canRemove = !desk.locked
                CheckRow(laptop.displayName, on = true, enabled = canRemove, colors) {
                    if (!it) Desk.unlink(laptop)
                }
            }
            others.forEach { found ->
                CheckRow(found.laptop.displayName, on = false, enabled = true, colors) {
                    if (it) Desk.link(listOf(found.laptop))
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        MainButton("Done", colors, Modifier.fillMaxWidth(), onClick = onClose)
    }
}

@Composable
private fun CheckRow(
    name: String,
    on: Boolean,
    enabled: Boolean,
    colors: FieldColors,
    app: AppInfo? = null,
    onChange: (Boolean) -> Unit,
) = Row(
    Modifier.fillMaxWidth()
        .toggleable(on, enabled = enabled, role = Role.Checkbox, onValueChange = onChange)
        .heightIn(min = 58.dp)
        .padding(vertical = 6.dp),
    horizontalArrangement = Arrangement.spacedBy(14.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    if (app != null) {
        Image(
            app.icon, null,
            Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)),
        )
    }
    Words(name, Type.body, colors.ink, Modifier.weight(1f))
    FieldCheck(on, colors, enabled)
}
