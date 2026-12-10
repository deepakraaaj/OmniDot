package com.omnidot.ui.goals

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import com.omnidot.R
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt
import com.omnidot.data.OmniDotPreferences
import com.omnidot.lockwords.DailyLine
import com.omnidot.lockwords.LineFont
import com.omnidot.lockwords.LineSize
import com.omnidot.lockwords.LinePin
import com.omnidot.lockwords.LockLine
import com.omnidot.core.AdaptiveMatrixEngine
import com.omnidot.lockwords.Watermark
import com.omnidot.lockwords.WatermarkColor
import com.omnidot.lockwords.WatermarkFont
import com.omnidot.lockwords.WatermarkSize
import com.omnidot.lockwords.WatermarkStyle
import com.omnidot.ui.components.RaisedChip
import com.omnidot.ui.components.RaisedSlider
import com.omnidot.ui.components.RaisedOutlineButton
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

@Composable
internal fun WordsCard(prefs: OmniDotPreferences, vm: GoalsViewModel, snackbar: SnackbarHostState) {
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf<LockLine?>(null) }
    var adding by remember { mutableStateOf(false) }
    GroupCard("Words", Icons.Rounded.FormatQuote) {
        SwitchRow("Daily line", prefs.dailyLineEnabled, vm::setDailyLineEnabled)
        if (prefs.dailyLineEnabled) {
            val today = remember(prefs.lockLines) { DailyLine.pick(prefs.lockLines, LocalDate.now()) }
            if (today != null) {
                Text("Today: “${today.text}”", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
            }
            Text(
                "Changes at midnight when Update every midnight is on.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
            ChipRow("Style", LineFont.entries, prefs.lineFont, { it.label }, vm::setLineFont, fontFamily = ::lineChipFamily)
            ChipRow("Size", LineSize.entries, prefs.lineSize, { it.label }, vm::setLineSize)
            Spacer(Modifier.height(12.dp))
            if (prefs.lockLines.isEmpty()) {
                Text("Empty: OmniDot picks a quote for you.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            prefs.lockLines.forEachIndexed { index, line ->
                LineRow(line, onEdit = { editing = line }, onDelete = {
                    vm.deleteLine(line)
                    scope.launch {
                        if (snackbar.showSnackbar("Line deleted", actionLabel = "Undo", withDismissAction = true) == SnackbarResult.ActionPerformed) {
                            vm.restoreLine(line, index)
                        }
                    }
                })
            }
            RaisedOutlineButton(onClick = { adding = true }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) { Text("Add a line") }
        }
        Spacer(Modifier.height(8.dp))
        SwitchRow("Watermark", prefs.watermarkEnabled, vm::setWatermarkEnabled)
        if (prefs.watermarkEnabled) {
            WatermarkField(prefs.watermarkText, vm::setWatermarkText, vm::commitWatermarkText)
            WatermarkStyleControls(prefs, vm)
        }
    }
    if (adding) LineEditorSheet(null, onDismiss = { adding = false }, onSave = { vm.saveLine(it); adding = false })
    editing?.let { line -> LineEditorSheet(line, onDismiss = { editing = null }, onSave = { vm.saveLine(it); editing = null }) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WatermarkStyleControls(prefs: OmniDotPreferences, vm: GoalsViewModel) {
    ChipRow("Watermark size", WatermarkSize.entries, prefs.watermarkSize, { it.label }, vm::setWatermarkSize)
    Text("Watermark font", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 12.dp, bottom = 8.dp))
    FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        WatermarkFont.entries.forEach { option ->
            RaisedChip(option == prefs.watermarkFont, { vm.setWatermarkFont(option) }, option.label, fontFamily = chipFamily(option))
        }
    }
    Text("Watermark colour", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 12.dp, bottom = 8.dp))
    FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        WatermarkColor.entries.forEach { option ->
            val swatch = when (option) {
                WatermarkColor.WHITE -> Color.White
                WatermarkColor.ACCENT -> Color(prefs.accentColor)
                WatermarkColor.TODAY -> Color(prefs.todayColor)
            }
            RaisedChip(option == prefs.watermarkColor, { vm.setWatermarkColor(option) }, option.label) {
                Box(Modifier.size(12.dp).clip(CircleShape).background(swatch).border(1.dp, MaterialTheme.colorScheme.outline, CircleShape))
            }
        }
    }
    WatermarkPositionControls(prefs, vm)
    SwitchRow("Tilt", prefs.watermarkTilt, vm::setWatermarkTilt)
    var opacity by remember(prefs.watermarkOpacity) { mutableFloatStateOf(prefs.watermarkOpacity) }
    RaisedSlider(
        "Opacity", opacity, { opacity = it }, WatermarkStyle.OPACITY_MIN..WatermarkStyle.OPACITY_MAX,
        { "${(it * 100).roundToInt()}%" },
        onValueChangeFinished = { vm.setWatermarkOpacity(opacity) },
    )
}

@Composable
private fun WatermarkPositionControls(prefs: OmniDotPreferences, vm: GoalsViewModel) {
    val goals by vm.goals.collectAsState()
    val custom = prefs.watermarkX != null && prefs.watermarkY != null
    // Until a position is set the sliders show where the watermark sits behind the dots, so the first touch doesn't jump.
    // Rendered off the main thread, and only when a dot-moving setting changes (not the watermark's own fields).
    val autoY by produceState(
        initialValue = .5f, custom, prefs.preset, prefs.lockPeriod, prefs.vesselShape, prefs.verticalOffset,
        prefs.matrixScale, prefs.dailyLineEnabled, prefs.dotSpacing, prefs.labelPosition, goals,
    ) {
        if (!custom) value = withContext(Dispatchers.Default) { AdaptiveMatrixEngine().watermarkAutoY(1080, 2400, prefs, goals) }
    }
    val savedX = prefs.watermarkX ?: .5f
    val savedY = prefs.watermarkY ?: autoY
    var x by remember(savedX) { mutableFloatStateOf(savedX) }
    var y by remember(savedY) { mutableFloatStateOf(savedY) }
    RaisedSlider(
        "Horizontal", x, { x = it }, 0f..1f,
        {
            val pct = (it * 100).roundToInt()
            when {
                abs(it - .5f) <= .005f -> "Centre"
                it < .5f -> "Left $pct%"
                else -> "Right $pct%"
            }
        },
        modifier = Modifier.padding(top = 12.dp),
        onValueChangeFinished = { vm.setWatermarkPosition(x, y) },
    )
    RaisedSlider(
        "Vertical", y, { y = it }, 0f..1f,
        { if (it <= .5f) "Top ${(it * 100).roundToInt()}%" else "Bottom ${(it * 100).roundToInt()}%" },
        onValueChangeFinished = { vm.setWatermarkPosition(x, y) },
    )
    if (custom) {
        TextButton(onClick = vm::resetWatermarkPosition, modifier = Modifier.heightIn(min = 48.dp)) { Text("Reset to dots") }
    }
}

/** Each watermark chip is drawn in its own font, so the row doubles as a preview. */
@OptIn(ExperimentalTextApi::class)
private fun chipFamily(font: WatermarkFont): FontFamily = when (font) {
    WatermarkFont.BOLD -> variable(R.font.inter, 900)
    // The chip text asks for Bold, so register the 900 instance under Bold as well as Black; the theme's own Nunito Bold
    // (wght 700) must not be the match, or the label comes out light.
    WatermarkFont.ROUNDED -> FontFamily(
        Font(R.font.nunito, FontWeight.Black, variationSettings = FontVariation.Settings(FontVariation.weight(900))),
        Font(R.font.nunito, FontWeight.Bold, variationSettings = FontVariation.Settings(FontVariation.weight(900))),
    )
    WatermarkFont.POSTER -> FontFamily(Font(R.font.bebas_neue))
    WatermarkFont.ELEGANT -> variable(R.font.playfair_display, 800)
    WatermarkFont.HANDWRITTEN -> variable(R.font.caveat, 700)
    WatermarkFont.CLEAN -> variable(R.font.inter, 600)
    WatermarkFont.CLASSIC -> variable(R.font.newsreader, 700)
    WatermarkFont.MONO -> variable(R.font.jetbrains_mono, 800)
}

private fun lineChipFamily(font: LineFont): FontFamily = when (font) {
    LineFont.CLEAN -> variable(R.font.inter, 500)
    LineFont.CLASSIC -> variable(R.font.newsreader, 500)
    LineFont.MONO -> variable(R.font.jetbrains_mono, 500)
}

@OptIn(ExperimentalTextApi::class)
private fun variable(res: Int, weight: Int) =
    FontFamily(Font(res, FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(weight))))

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Switch(checked, onChange, modifier = Modifier.semantics { contentDescription = label })
    }
}

@Composable
private fun LineRow(line: LockLine, onEdit: () -> Unit, onDelete: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(line.text, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(pinLabel(line.pin), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        }
        IconButton(onEdit, Modifier.size(48.dp)) { Icon(Icons.Rounded.Edit, "Edit line: ${line.text}") }
        IconButton(onDelete, Modifier.size(48.dp)) { Icon(Icons.Rounded.Close, "Delete line: ${line.text}") }
    }
}

private val dayMonth = DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())

internal fun pinLabel(pin: LinePin): String = when (pin) {
    LinePin.Any -> "Any day"
    is LinePin.Weekdays -> pin.days.sorted().joinToString(", ") { it.getDisplayName(TextStyle.SHORT, Locale.getDefault()) }
    is LinePin.OnDate -> pin.date.format(dayMonth)
}

/** Saves 600 ms after typing stops; the wallpaper refreshes on IME Done or focus loss. */
@Composable
private fun WatermarkField(saved: String, onSave: (String) -> Unit, onCommit: (String) -> Unit) {
    var text by remember { mutableStateOf(saved) }
    val focus = LocalFocusManager.current
    var hadFocus by remember { mutableStateOf(false) }
    var unapplied by remember { mutableStateOf(false) }
    // While typing only the pref is saved; the applied wallpaper refreshes once, when typing settles.
    fun commit(settled: Boolean = false) {
        val changed = Watermark.clean(text) != saved
        if (settled && (changed || unapplied)) { unapplied = false; onCommit(text) }
        else if (changed) { onSave(text); unapplied = true }
    }
    LaunchedEffect(saved) { if (!hadFocus) text = saved }
    LaunchedEffect(text) { delay(600); commit() }
    OutlinedTextField(
        text, { text = it.take(Watermark.MAX) },
        label = { Text("Watermark text") },
        placeholder = { Text("Type a word or two") },
        supportingText = { Text("${text.length}/${Watermark.MAX}", Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.End) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { commit(true); focus.clearFocus() }),
        modifier = Modifier.fillMaxWidth().onFocusChanged { if (hadFocus && !it.isFocused) commit(true); hadFocus = it.isFocused },
    )
}
