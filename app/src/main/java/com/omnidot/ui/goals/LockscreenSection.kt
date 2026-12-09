package com.omnidot.ui.goals

import android.app.DatePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Straighten
import androidx.compose.material.icons.rounded.Update
import androidx.compose.material3.Icon
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import com.omnidot.ui.components.RaisedSlider
import kotlin.math.roundToInt
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.omnidot.core.AdaptiveMatrixEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.omnidot.core.DotShape
import com.omnidot.core.LabelPosition
import com.omnidot.core.LockPeriod
import com.omnidot.core.MatrixPreset
import com.omnidot.data.OmniDotPreferences
import com.omnidot.goals.DayFill
import com.omnidot.goals.Goal
import com.omnidot.goals.GoalPalette
import com.omnidot.ui.vessel.DayVessel
import com.omnidot.vessel.ProfileVariant
import com.omnidot.vessel.VesselShape
import com.omnidot.ui.components.PhonePreview
import com.omnidot.ui.components.SectionHeader
import com.omnidot.ui.components.RaisedButton
import com.omnidot.ui.components.RaisedCard
import com.omnidot.ui.components.RaisedChip
import com.omnidot.ui.components.RaisedOutlineButton
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LockscreenSection(prefs: OmniDotPreferences, goals: List<Goal>, status: ApplyStatus, vm: GoalsViewModel) {
    val context = LocalContext.current
    var offset by remember(prefs.verticalOffset) { mutableFloatStateOf(prefs.verticalOffset) }
    var scale by remember(prefs.matrixScale) { mutableFloatStateOf(prefs.matrixScale) }
    var spacing by remember(prefs.dotSpacing) { mutableFloatStateOf(prefs.dotSpacing) }
    var stretch by remember(prefs.heightStretch) { mutableFloatStateOf(prefs.heightStretch) }
    val metrics = LocalContext.current.resources.displayMetrics
    val previewHeight = (432f * maxOf(metrics.widthPixels, metrics.heightPixels) / minOf(metrics.widthPixels, metrics.heightPixels)).toInt()
    // Render on a background thread so dragging the sliders stays smooth.
    val preview by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, prefs, goals, offset, scale, spacing, stretch, previewHeight) {
        value = withContext(Dispatchers.Default) {
            AdaptiveMatrixEngine().render(android.util.Size(432, previewHeight), prefs.copy(verticalOffset = offset, matrixScale = scale, dotSpacing = spacing, heightStretch = stretch), goals).asImageBitmap()
        }
    }
    SectionHeader("Lock screen")
    preview?.let { PhonePreview(it) }
    Spacer(Modifier.height(16.dp))
    val isGoals = prefs.preset == MatrixPreset.GOALS
    GroupCard("Look", Icons.Rounded.Palette) {
        if (isGoals) {
            ShapePicker(prefs.vesselShape, prefs.profileVariant, vm::setVesselShape, vm::setProfileVariant)
            Spacer(Modifier.height(8.dp))
        }
        ChipRow("Show", MatrixPreset.entries, prefs.preset, { presetLabel(it) }, vm::setPreset)
        if (isGoals) ChipRow("Period", LockPeriod.entries, prefs.lockPeriod, { periodLabel(it) }, vm::setPeriod)
        if (prefs.preset == MatrixPreset.LIFE_IN_WEEKS) {
            RaisedOutlineButton(onClick = {
                val d = prefs.birthDate
                DatePickerDialog(context, { _, y, m, day -> vm.setBirthDate(LocalDate.of(y, m + 1, day)) }, d.year, d.monthValue - 1, d.dayOfMonth)
                    .apply { datePicker.maxDate = System.currentTimeMillis() }.show()
            }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) { Text("Birth date · ${prefs.birthDate}") }
        }
        if (!isGoals) {
            ChipRow("Dot shape", DotShape.entries, prefs.dotShape, { it.label }, vm::setDotShape)
            ChipRow("Days left label", LabelPosition.entries, prefs.labelPosition, { it.label }, vm::setLabelPosition)
            ColorChoice("Past days", PAST_COLORS, prefs.accentColor, vm::setPastColor)
            ColorChoice("Today", TODAY_COLORS, prefs.todayColor, vm::setTodayColor)
            ColorChoice("Days ahead", FUTURE_COLORS, prefs.futureColor, vm::setFutureColor)
        }
    }
    Spacer(Modifier.height(12.dp))
    GroupCard("Fit", Icons.Rounded.Straighten) {
        RaisedSlider("Position", offset, { offset = it }, -.15f..0.15f, ::positionText, onValueChangeFinished = { vm.setOffset(offset) })
        RaisedSlider("Size", scale, { scale = it }, .6f..1.6f, ::percentText, onValueChangeFinished = { vm.setScale(scale) })
        if (!isGoals) {
            RaisedSlider("Height", stretch, { stretch = it }, .5f..2f, ::percentText, onValueChangeFinished = { vm.setHeightStretch(stretch) })
            RaisedSlider("Spacing", spacing, { spacing = it }, .1f..1.2f, ::percentText, onValueChangeFinished = { vm.setDotSpacing(spacing) })
        }
    }
    Spacer(Modifier.height(12.dp))
    GroupCard("Updates", Icons.Rounded.Update) {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text("Update every midnight", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Switch(prefs.automaticUpdates, vm::setAutomaticUpdates)
        }
    }
    Spacer(Modifier.height(16.dp))
    RaisedButton(onClick = { vm.apply() }, enabled = status !is ApplyStatus.Applying, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
        Text(if (status is ApplyStatus.Applying) "Applying…" else "Apply to lock screen")
    }
    when (status) {
        ApplyStatus.Applied -> Text("Lock screen updated. It refreshes after each check-in.", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp))
        is ApplyStatus.Error -> Text(status.message, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp))
        else -> Unit
    }
}

private fun presetLabel(preset: MatrixPreset) = when (preset) {
    MatrixPreset.GOALS -> "Goals"
    MatrixPreset.YEAR_PROGRESS -> "Year"
    MatrixPreset.LIFE_IN_WEEKS -> "Life"
}

private fun periodLabel(period: LockPeriod) = when (period) {
    LockPeriod.THIS_MONTH -> "Month"
    LockPeriod.LAST_12_WEEKS -> "12 weeks"
    LockPeriod.THIS_YEAR -> "Year"
}

private fun percentText(v: Float) = "${(v * 100).roundToInt()}%"

private fun positionText(v: Float): String {
    val pct = (v * 100).roundToInt()
    return when {
        pct < 0 -> "Up ${-pct}%"
        pct > 0 -> "Down $pct%"
        else -> "Centre"
    }
}

@Composable
private fun GroupCard(title: String, icon: ImageVector, content: @Composable ColumnScope.() -> Unit) {
    RaisedCard(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(bottom = 12.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Box(
                Modifier.size(32.dp).background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(10.dp)),
                contentAlignment = androidx.compose.ui.Alignment.Center,
            ) { Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp)) }
            Spacer(Modifier.width(12.dp))
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
        content()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> ChipRow(label: String, options: List<T>, selected: T, text: (T) -> String, onSelect: (T) -> Unit) {
    Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 12.dp, bottom = 8.dp))
    FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { RaisedChip(it == selected, { onSelect(it) }, text(it)) }
    }
}

private val PAST_COLORS = listOf(0xFFFFFFFF, 0xFF5FB3A6, 0xFF7BC47F, 0xFF6FA8DC, 0xFFB39DDB, 0xFFFFD166, 0xFFFF6B3D).map { it.toInt() }
private val TODAY_COLORS = listOf(0xFFFF6B3D, 0xFFFF1744, 0xFFFFD166, 0xFF5FB3A6, 0xFF2979FF, 0xFFAA00FF, 0xFFFFFFFF).map { it.toInt() }
private val FUTURE_COLORS = listOf(0xFF3A3A3A, 0xFF262626, 0xFF4A4A4A, 0xFF5C5C5C, 0xFF2E3A46, 0xFF3A2E46).map { it.toInt() }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColorChoice(label: String, options: List<Int>, selected: Int, onSelect: (Int) -> Unit) {
    Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        options.forEach { argb ->
            val isSelected = argb == selected
            Box(
                Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(Color(argb))
                    .border(if (isSelected) 3.dp else 1.dp, if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, CircleShape)
                    .clickable { onSelect(argb) }
                    .semantics {
                        contentDescription = "$label colour #${Integer.toHexString(argb).uppercase().takeLast(6)}"
                        this.selected = isSelected
                    },
            )
        }
    }
}

@Composable
private fun ShapePicker(
    shape: VesselShape,
    variant: ProfileVariant,
    onShape: (VesselShape) -> Unit,
    onVariant: (ProfileVariant) -> Unit,
) {
    val sample = remember { DayFill(LocalDate.now(), 4, listOf(GoalPalette.colors[0], GoalPalette.colors[1])) }
    Text("Day shape", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(bottom = 8.dp))
    val fade = 24.dp
    Row(
        Modifier
            .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
            .drawWithContent {
                drawContent()
                val f = fade.toPx().coerceAtMost(size.width / 2f)
                drawRect(
                    Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), startX = 0f, endX = f),
                    size = Size(f, size.height), blendMode = BlendMode.DstIn,
                )
                drawRect(
                    Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), startX = size.width - f, endX = size.width),
                    topLeft = Offset(size.width - f, 0f), size = Size(f, size.height), blendMode = BlendMode.DstIn,
                )
            }
            .horizontalScroll(rememberScrollState())
            .selectableGroup()
            .padding(horizontal = fade, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        VesselShape.entries.forEach { option ->
            val isSelected = option == shape
            val tile = RoundedCornerShape(14.dp)
            val ring = MaterialTheme.colorScheme.primary
            val outline = MaterialTheme.colorScheme.outline
            Box(
                Modifier
                    .then(if (isSelected) Modifier.drawBehind {
                        drawRoundRect(ring, topLeft = Offset(0f, 3.dp.toPx()), cornerRadius = CornerRadius(14.dp.toPx()))
                    } else Modifier)
                    .background(MaterialTheme.colorScheme.surface, tile)
                    .border(if (isSelected) 3.dp else 2.dp, if (isSelected) ring else outline, tile)
                    .clip(tile)
                    .selectable(selected = isSelected, role = Role.RadioButton) { onShape(option) }
                    .padding(6.dp)
                    .semantics { contentDescription = "${option.label} day shape" },
            ) {
                DayVessel(sample, option, variant, Modifier.size(48.dp), animated = false)
            }
        }
    }
    if (shape == VesselShape.PROFILE) {
        Row(Modifier.fillMaxWidth().padding(top = 12.dp).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ProfileVariant.entries.forEach { option ->
                RaisedChip(option == variant, { onVariant(option) }, option.label, Modifier.weight(1f))
            }
        }
    }
}
