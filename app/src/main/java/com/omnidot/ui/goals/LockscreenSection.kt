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
import androidx.compose.ui.draw.clip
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
    RaisedCard(Modifier.fillMaxWidth()) {
        if (prefs.preset == MatrixPreset.GOALS) {
            ShapePicker(prefs.vesselShape, prefs.profileVariant, vm::setVesselShape, vm::setProfileVariant)
            Spacer(Modifier.height(8.dp))
        }
        Dropdown("Show", MatrixPreset.entries, prefs.preset, { it.title }, vm::setPreset)
        if (prefs.preset == MatrixPreset.GOALS) Dropdown("Period", LockPeriod.entries, prefs.lockPeriod, { it.label }, vm::setPeriod)
        if (prefs.preset == MatrixPreset.LIFE_IN_WEEKS) {
            RaisedOutlineButton(onClick = {
                val d = prefs.birthDate
                DatePickerDialog(context, { _, y, m, day -> vm.setBirthDate(LocalDate.of(y, m + 1, day)) }, d.year, d.monthValue - 1, d.dayOfMonth)
                    .apply { datePicker.maxDate = System.currentTimeMillis() }.show()
            }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) { Text("Birth date · ${prefs.birthDate}") }
        }
        Text("Position", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 16.dp))
        Slider(offset, { offset = it }, valueRange = -.15f..0.15f, onValueChangeFinished = { vm.setOffset(offset) })
        Text("Size", style = MaterialTheme.typography.labelLarge)
        Slider(scale, { scale = it }, valueRange = .6f..1.6f, onValueChangeFinished = { vm.setScale(scale) })
        if (prefs.preset != MatrixPreset.GOALS) {
            Text("Height", style = MaterialTheme.typography.labelLarge)
            Slider(stretch, { stretch = it }, valueRange = .5f..2f, onValueChangeFinished = { vm.setHeightStretch(stretch) })
            Text("Spacing", style = MaterialTheme.typography.labelLarge)
            Slider(spacing, { spacing = it }, valueRange = .1f..1.2f, onValueChangeFinished = { vm.setDotSpacing(spacing) })
            Dropdown("Dot shape", DotShape.entries, prefs.dotShape, { it.label }, vm::setDotShape)
            Dropdown("Days left label", LabelPosition.entries, prefs.labelPosition, { it.label }, vm::setLabelPosition)
            ColorChoice("Past days", PAST_COLORS, prefs.accentColor, vm::setPastColor)
            ColorChoice("Today", TODAY_COLORS, prefs.todayColor, vm::setTodayColor)
            ColorChoice("Days ahead", FUTURE_COLORS, prefs.futureColor, vm::setFutureColor)
        }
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> Dropdown(label: String, options: List<T>, selected: T, text: (T) -> String, onSelect: (T) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded, { expanded = it }, Modifier.padding(top = 8.dp)) {
        OutlinedTextField(
            value = text(selected), onValueChange = {}, readOnly = true, label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
            modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
        )
        ExposedDropdownMenu(expanded, { expanded = false }) {
            options.forEach { DropdownMenuItem(text = { Text(text(it)) }, onClick = { onSelect(it); expanded = false }) }
        }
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShapePicker(
    shape: VesselShape,
    variant: ProfileVariant,
    onShape: (VesselShape) -> Unit,
    onVariant: (ProfileVariant) -> Unit,
) {
    val sample = remember { DayFill(LocalDate.now(), 4, listOf(GoalPalette.colors[0], GoalPalette.colors[1])) }
    Text("Day shape", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(bottom = 8.dp))
    Row(Modifier.horizontalScroll(rememberScrollState()).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        VesselShape.entries.forEach { option ->
            val isSelected = option == shape
            val outline = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
            Box(
                Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .border(if (isSelected) 3.dp else 1.dp, outline, RoundedCornerShape(10.dp))
                    .selectable(selected = isSelected, role = Role.RadioButton) { onShape(option) }
                    .padding(4.dp)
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
