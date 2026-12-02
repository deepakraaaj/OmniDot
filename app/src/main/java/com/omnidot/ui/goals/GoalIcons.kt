package com.omnidot.ui.goals

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import com.omnidot.goals.Goal
import com.omnidot.goals.GoalIconKey
import com.omnidot.goals.resolveIcon

fun GoalIconKey.vector(): ImageVector = when (this) {
    GoalIconKey.RUN -> Icons.Rounded.DirectionsRun
    GoalIconKey.WALK -> Icons.Rounded.DirectionsWalk
    GoalIconKey.HIKE -> Icons.Rounded.Hiking
    GoalIconKey.BIKE -> Icons.Rounded.DirectionsBike
    GoalIconKey.SWIM -> Icons.Rounded.Pool
    GoalIconKey.GYM -> Icons.Rounded.FitnessCenter
    GoalIconKey.YOGA -> Icons.Rounded.Spa
    GoalIconKey.MEDITATE -> Icons.Rounded.SelfImprovement
    GoalIconKey.SLEEP -> Icons.Rounded.Bedtime
    GoalIconKey.WATER -> Icons.Rounded.WaterDrop
    GoalIconKey.FOOD -> Icons.Rounded.Restaurant
    GoalIconKey.COFFEE -> Icons.Rounded.LocalCafe
    GoalIconKey.BOOK -> Icons.Rounded.MenuBook
    GoalIconKey.STUDY -> Icons.Rounded.School
    GoalIconKey.WRITE -> Icons.Rounded.Draw
    GoalIconKey.CODE -> Icons.Rounded.Code
    GoalIconKey.MUSIC -> Icons.Rounded.MusicNote
    GoalIconKey.ART -> Icons.Rounded.Palette
    GoalIconKey.SAVE_MONEY -> Icons.Rounded.Savings
    GoalIconKey.WORK -> Icons.Rounded.Work
    GoalIconKey.CALL -> Icons.Rounded.Call
    GoalIconKey.FAMILY -> Icons.Rounded.Groups
    GoalIconKey.HEART -> Icons.Rounded.Favorite
    GoalIconKey.SMILE -> Icons.Rounded.SentimentSatisfied
    GoalIconKey.CLEAN -> Icons.Rounded.CleaningServices
    GoalIconKey.PLANT -> Icons.Rounded.Eco
    GoalIconKey.SUN -> Icons.Rounded.WbSunny
    GoalIconKey.MOON -> Icons.Rounded.NightsStay
    GoalIconKey.TARGET -> Icons.Rounded.TrackChanges
    GoalIconKey.STAR -> Icons.Rounded.Star
    GoalIconKey.TROPHY -> Icons.Rounded.EmojiEvents
    GoalIconKey.MOUNTAIN -> Icons.Rounded.Landscape
    GoalIconKey.WAVES -> Icons.Rounded.Waves
    GoalIconKey.TIME -> Icons.Rounded.Schedule
    GoalIconKey.CALENDAR -> Icons.Rounded.CalendarMonth
    GoalIconKey.HEALTH -> Icons.Rounded.MonitorHeart
}

@Composable
fun GoalIcon(key: GoalIconKey, tint: Color, size: Dp = 24.dp, modifier: Modifier = Modifier) {
    Icon(key.vector(), contentDescription = null, tint = tint, modifier = modifier.size(size))
}

@Composable
fun GoalIcon(goal: Goal, tint: Color, size: Dp = 24.dp, modifier: Modifier = Modifier) =
    GoalIcon(resolveIcon(goal), tint, size, modifier)

/** Goal icon in a subtle tinted rounded square. */
@Composable
fun GoalIconBadge(goal: Goal, color: Int, modifier: Modifier = Modifier, box: Dp = 40.dp, size: Dp = 24.dp) {
    val tint = Color(color)
    Box(modifier.size(box).background(tint.copy(alpha = .16f), RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
        GoalIcon(goal, tint, size)
    }
}
