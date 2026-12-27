package it.mtreconsulting.vessel.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.annotation.DrawableRes
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import it.mtreconsulting.vessel.R
import it.mtreconsulting.vessel.vm.Usage

@Composable fun str(id: Int, vararg args: Any) = stringResource(id, *args)

fun Context.copy(text: String) = getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(getString(R.string.app_name), text))
fun Context.clipboard(): String? = getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.coerceToText(this)?.toString()
fun Context.browse(url: String) { runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } }

@Composable fun Glyph(@DrawableRes icon: Int, modifier: Modifier = Modifier, tint: Color = LocalContentColor.current) = Icon(painterResource(icon), null, modifier, tint)
@Composable fun IconBtn(@DrawableRes icon: Int, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) =
    IconButton(onClick = onClick, shapes = IconButtonDefaults.shapes(), modifier = modifier) { Icon(painterResource(icon), label) }

@Composable fun Section(title: String, content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) { Text(title, style = MaterialTheme.typography.titleMediumEmphasized, color = MaterialTheme.colorScheme.primary); content() }
@Composable fun Note(text: String, modifier: Modifier = Modifier) = Text(text, modifier, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** How much a machine uses, as three small bars. */
@Composable fun UsageRow(usage: Usage, modifier: Modifier = Modifier) = Row(modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
    fun part(a: Long, b: Long) = if (b > 0) (a.toFloat() / b).coerceIn(0f, 1f) else 0f
    listOf(R.string.usage_processor to usage.cpu, R.string.memory to part(usage.memory, usage.memoryTotal), R.string.usage_disk to part(usage.disk, usage.diskTotal)).forEach { (label, value) ->
        val shown by animateFloatAsState(value, MaterialTheme.motionScheme.slowSpatialSpec(), label = "usage"); val text = str(R.string.percent, Math.round(value * 100))
        Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Text(str(label), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1); Text(text, style = MaterialTheme.typography.labelMedium) }
            LinearProgressIndicator({ shown.coerceIn(0f, 1f) }, Modifier.fillMaxWidth(), color = if (value > .9f) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
        }
    }
}

/** One choice from a few, as a connected button group. */
@Composable fun <T> Choice(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) = Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
    options.forEachIndexed { i, (value, label) ->
        ToggleButton(
            value == selected, { onSelect(value) }, Modifier.weight(1f).semantics { role = Role.RadioButton }.heightIn(48.dp), contentPadding = PaddingValues(horizontal = 6.dp),
            shapes = when (i) { 0 -> ButtonGroupDefaults.connectedLeadingButtonShapes(); options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes(); else -> ButtonGroupDefaults.connectedMiddleButtonShapes() },
        ) { Text(label, maxLines = 1) }
    }
}

/** Rows that belong together, as Material's segmented list. */
class RowsScope { val rows = mutableListOf<@Composable (ListItemShapes) -> Unit>(); fun row(content: @Composable (ListItemShapes) -> Unit) { rows += content } }
@Composable fun Rows(build: RowsScope.() -> Unit) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
    val rows = RowsScope().apply(build).rows
    rows.forEachIndexed { i, row -> row(ListItemDefaults.segmentedShapes(i, rows.size)) }
}
@Composable private fun rowColors() = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)

fun RowsScope.toggle(@DrawableRes icon: Int, title: String, text: String?, checked: Boolean, onChange: (Boolean) -> Unit) = row { shapes ->
    SegmentedListItem(checked = checked, onCheckedChange = onChange, shapes = shapes, leadingContent = { Glyph(icon) }, supportingContent = text?.let { { Text(it) } }, trailingContent = { Switch(checked, null) }, colors = rowColors()) { Text(title) }
}
fun RowsScope.action(@DrawableRes icon: Int, title: String, text: String? = null, trailing: (@Composable () -> Unit)? = null, onClick: () -> Unit) = row { shapes ->
    SegmentedListItem(onClick = onClick, shapes = shapes, leadingContent = { Glyph(icon) }, supportingContent = text?.let { { Text(it) } }, trailingContent = trailing, colors = rowColors()) { Text(title) }
}
fun RowsScope.fact(@DrawableRes icon: Int, title: String, text: String, trailing: (@Composable () -> Unit)? = null) = row { shapes ->
    SegmentedListItem(shapes = shapes, leadingContent = { Glyph(icon) }, supportingContent = { Text(text) }, trailingContent = trailing, colors = rowColors()) { Text(title) }
}

@Composable fun Swatch(color: Color, label: String, selected: Boolean, @DrawableRes icon: Int? = null, onClick: () -> Unit) = Box(
    Modifier.size(48.dp).selectable(selected, remember { MutableInteractionSource() }, null, role = Role.RadioButton, onClick = onClick).semantics { contentDescription = label }, Alignment.Center,
) {
    MorphingShape(if (selected) MaterialShapes.Cookie9Sided else MaterialShapes.Circle, color, Modifier.size(40.dp)) {
        if (selected) Glyph(R.drawable.ic_check, Modifier.size(20.dp), Color.White) else icon?.let { Glyph(it, Modifier.size(20.dp), Color.White) }
    }
}
