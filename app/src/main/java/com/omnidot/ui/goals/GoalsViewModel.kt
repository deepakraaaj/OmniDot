package com.omnidot.ui.goals

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.omnidot.core.DotShape
import com.omnidot.core.LabelPosition
import com.omnidot.core.LockPeriod
import com.omnidot.core.MatrixPreset
import com.omnidot.core.MatrixSyncPolicy
import com.omnidot.core.MatrixSyncWorker
import com.omnidot.core.WallpaperRefresher
import com.omnidot.data.OmniDotPreferences
import com.omnidot.data.PreferencesManager
import com.omnidot.goals.Celebration
import com.omnidot.goals.CelebrationRules
import com.omnidot.goals.Goal
import com.omnidot.goals.GoalRepository
import com.omnidot.goals.reminder.CheckInReminderWorker
import com.omnidot.lockwords.LineFont
import com.omnidot.lockwords.WatermarkColor
import com.omnidot.lockwords.WatermarkFont
import com.omnidot.lockwords.WatermarkSize
import com.omnidot.lockwords.LineSize
import com.omnidot.lockwords.LockLine
import com.omnidot.vessel.ProfileVariant
import com.omnidot.vessel.VesselShape
import com.omnidot.widget.WidgetRefresher
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate

sealed interface ApplyStatus {
    data object Idle : ApplyStatus
    data object Applying : ApplyStatus
    data object Applied : ApplyStatus
    data class Error(val message: String) : ApplyStatus
}

class GoalsViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = GoalRepository(application)
    private val prefs = PreferencesManager(application)

    val goals: StateFlow<List<Goal>> = repository.goals.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val preferences: StateFlow<OmniDotPreferences> = prefs.preferences.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), OmniDotPreferences())
    private val _applyStatus = MutableStateFlow<ApplyStatus>(ApplyStatus.Idle)
    val applyStatus = _applyStatus.asStateFlow()
    private val _firstGoalCreated = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val firstGoalCreated = _firstGoalCreated.asSharedFlow()
    private val _celebrations = MutableSharedFlow<Celebration>(extraBufferCapacity = 1)
    val celebrations: SharedFlow<Celebration> = _celebrations.asSharedFlow()

    fun save(goal: Goal) = viewModelScope.launch {
        val wasEmpty = repository.current().none { !it.archived }
        repository.saveEdit(goal)
        val settings = prefs.current()
        if (wasEmpty && !settings.reminderConfigured) {
            prefs.setReminder(true)
            CheckInReminderWorker.schedule(getApplication(), settings.reminderMinuteOfDay)
            _firstGoalCreated.tryEmit(Unit)
        }
        refresh()
    }

    fun delete(goal: Goal) = viewModelScope.launch { repository.delete(goal.id); refresh() }
    fun restore(goal: Goal) = viewModelScope.launch { repository.save(goal); refresh() }
    fun archive(goal: Goal) = viewModelScope.launch { repository.saveEdit(goal.copy(archived = true)); refresh() }
    fun toggle(goalId: String, date: LocalDate) = viewModelScope.launch { repository.toggle(goalId, date); refresh() }
    fun checkIn(goalId: String, date: LocalDate) = viewModelScope.launch {
        val today = LocalDate.now()
        val before = repository.current()
        repository.toggle(goalId, date, today)
        CelebrationRules.after(before, repository.current(), goalId, date, today)?.let { _celebrations.tryEmit(it) }
        refresh()
    }
    fun startFrom(ids: Set<String>, date: LocalDate) = viewModelScope.launch { repository.startFrom(ids, date); refresh() }
    fun setDayNote(goalId: String, date: LocalDate, text: String) = viewModelScope.launch { repository.setDayNote(goalId, date, text); refresh() }

    fun setPreset(preset: MatrixPreset) = edit { prefs.setPreset(preset) }
    fun setPeriod(period: LockPeriod) = edit { prefs.setLockPeriod(period) }
    fun setBirthDate(date: LocalDate) = edit { prefs.setBirthDate(date) }
    fun setOffset(offset: Float) = edit { prefs.setVerticalOffset(offset) }
    fun setScale(scale: Float) = edit { prefs.setMatrixScale(scale) }
    fun setDotShape(shape: DotShape) = edit { prefs.setDotShape(shape) }
    fun setLabelPosition(position: LabelPosition) = edit { prefs.setLabelPosition(position) }
    fun setDotSpacing(spacing: Float) = edit { prefs.setDotSpacing(spacing) }
    fun setHeightStretch(stretch: Float) = edit { prefs.setHeightStretch(stretch) }
    fun setVesselShape(shape: VesselShape) = edit { prefs.setVesselShape(shape); refresh() }
    fun setProfileVariant(variant: ProfileVariant) = edit { prefs.setProfileVariant(variant); refresh() }
    fun setPastColor(color: Int) = edit { prefs.setAccentColor(color) }
    fun setTodayColor(color: Int) = edit { prefs.setTodayColor(color) }
    fun setFutureColor(color: Int) = edit { prefs.setFutureColor(color) }
    fun setAutomaticUpdates(enabled: Boolean) = viewModelScope.launch {
        prefs.setAutomaticUpdates(enabled)
        when {
            enabled -> MatrixSyncWorker.scheduleNext(getApplication())
            // A placed widget keeps the midnight chain alive.
            !MatrixSyncPolicy.shouldChain(false, WidgetRefresher.placedCount(getApplication())) -> MatrixSyncWorker.cancel(getApplication())
        }
    }

    private fun editWords(block: suspend () -> Unit) = edit { block(); refresh() }
    fun setDailyLineEnabled(enabled: Boolean) = editWords { prefs.setDailyLineEnabled(enabled) }
    fun setWatermarkEnabled(enabled: Boolean) = editWords { prefs.setWatermarkEnabled(enabled) }
    /** Saves only: the preview follows prefs; the lock wallpaper is rewritten by [refreshWords] on Done or focus loss. */
    fun setWatermarkText(text: String) = edit { prefs.setWatermarkText(text) }
    fun setWatermarkFont(font: WatermarkFont) = editWords { prefs.setWatermarkFont(font) }
    fun setWatermarkSize(size: WatermarkSize) = editWords { prefs.setWatermarkSize(size) }
    fun setWatermarkColor(color: WatermarkColor) = editWords { prefs.setWatermarkColor(color) }
    fun setWatermarkPosition(x: Float, y: Float) = editWords { prefs.setWatermarkPosition(x, y) }
    fun resetWatermarkPosition() = editWords { prefs.resetWatermarkPosition() }
    fun setWatermarkTilt(tilt: Boolean) = editWords { prefs.setWatermarkTilt(tilt) }
    fun setWatermarkOpacity(opacity: Float) = editWords { prefs.setWatermarkOpacity(opacity) }
    /** Saves, then refreshes the wallpaper in one coroutine so the refresh always sees the saved text. */
    fun commitWatermarkText(text: String) = editWords { prefs.setWatermarkText(text) }
    fun refreshWords() = viewModelScope.launch { refresh() }
    fun setLineFont(font: LineFont) = editWords { prefs.setLineFont(font) }
    fun setLineSize(size: LineSize) = editWords { prefs.setLineSize(size) }
    fun saveLine(line: LockLine) = editWords {
        val lines = prefs.current().lockLines
        prefs.setLockLines(if (lines.any { it.id == line.id }) lines.map { if (it.id == line.id) line else it } else lines + line)
    }
    fun deleteLine(line: LockLine) = editWords { prefs.setLockLines(prefs.current().lockLines.filterNot { it.id == line.id }) }
    fun restoreLine(line: LockLine, index: Int) = editWords {
        val lines = prefs.current().lockLines.filterNot { it.id == line.id }.toMutableList()
        lines.add(index.coerceIn(0, lines.size), line)
        prefs.setLockLines(lines)
    }

    fun apply() = viewModelScope.launch {
        _applyStatus.value = ApplyStatus.Applying
        _applyStatus.value = try {
            WallpaperRefresher.apply(getApplication())
            if (prefs.current().automaticUpdates) MatrixSyncWorker.scheduleNext(getApplication())
            ApplyStatus.Applied
        } catch (error: Exception) {
            ApplyStatus.Error(error.message ?: "Could not set the lock screen wallpaper")
        }
    }

    private fun edit(block: suspend () -> Unit) = viewModelScope.launch { block(); _applyStatus.value = ApplyStatus.Idle }

    private suspend fun refresh() {
        WidgetRefresher.refresh(getApplication())
        runCatching { WallpaperRefresher.refreshIfEnabled(getApplication()) }
    }
}
