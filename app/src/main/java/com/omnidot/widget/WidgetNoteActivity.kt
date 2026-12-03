package com.omnidot.widget

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.lifecycle.lifecycleScope
import com.omnidot.core.WallpaperRefresher
import com.omnidot.goals.Goal
import com.omnidot.goals.GoalRepository
import com.omnidot.ui.goals.NoteDialog
import com.omnidot.ui.theme.OmniDotTheme
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

/** The checklist widget's note pop-up: today's note for one goal, shown over the home screen. */
class WidgetNoteActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val goalId = intent.getStringExtra(EXTRA_GOAL_ID) ?: return finish()
        val today = LocalDate.now()
        val repository = GoalRepository(this)
        lifecycleScope.launch {
            val goal: Goal = repository.current().firstOrNull { it.id == goalId && it.activeOn(today) } ?: return@launch finish()
            setContent {
                OmniDotTheme {
                    NoteDialog(goal.title, "Today's note", goal.dayNotes[today].orEmpty(), onDismiss = ::finish) { text ->
                        lifecycleScope.launch {
                            // Finish the write and redraw even if the pop-up goes away first.
                            withContext(NonCancellable) {
                                repository.setDayNote(goalId, today, text, today)
                                WidgetRefresher.refresh(applicationContext, now = true)
                                runCatching { WallpaperRefresher.refreshIfEnabled(applicationContext) }
                            }
                        }
                        finish()
                    }
                }
            }
        }
    }

    companion object {
        const val EXTRA_GOAL_ID = "goal_id"

        fun intent(context: Context, goalId: String): Intent =
            Intent(context, WidgetNoteActivity::class.java).putExtra(EXTRA_GOAL_ID, goalId)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
    }
}
