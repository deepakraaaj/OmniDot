package com.omnidot.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import com.omnidot.ui.theme.extras
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

val MaxContentWidth = 640.dp

enum class AppTab(val label: String, val icon: ImageVector) {
    GOALS("Goals", Icons.Rounded.Flag),
    WORKFLOWS("Workflows", Icons.Rounded.AccountTree),
    SETTINGS("Settings", Icons.Rounded.Settings),
}

@Composable
fun OmniDotApp(
    initialTab: AppTab,
    workflows: @Composable (PaddingValues, SnackbarHostState, (Boolean) -> Unit) -> Unit,
    goals: @Composable (PaddingValues, SnackbarHostState) -> Unit,
    settings: @Composable (PaddingValues, SnackbarHostState) -> Unit,
) {
    var tab by rememberSaveable(initialTab) { mutableStateOf(initialTab) }
    var hideBar by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (!hideBar) OmniBottomBar(selected = tab, onSelect = { tab = it })
        },
    ) { padding ->
        // Keep a readable column on tablets, foldables and landscape; phones use the full width.
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Box(Modifier.fillMaxHeight().widthIn(max = MaxContentWidth).fillMaxWidth()) {
                when (tab) {
                    AppTab.WORKFLOWS -> workflows(padding, snackbar) { hideBar = it }
                    AppTab.GOALS -> goals(padding, snackbar)
                    AppTab.SETTINGS -> settings(padding, snackbar)
                }
            }
        }
    }
}

private val BarEdge = 3.dp
private val PillRadius = 20.dp

/** Bottom bar with one raised pill that springs between equal-width tabs. */
@Composable
fun OmniBottomBar(selected: AppTab, onSelect: (AppTab) -> Unit) {
    val pillIndex = animateFloatAsState(
        targetValue = selected.ordinal.toFloat(),
        animationSpec = spring(),
        label = "pillIndex",
    )
    val colors = MaterialTheme.colorScheme
    val edgeColor = MaterialTheme.extras.edge
    val pillFace = colors.primaryContainer
    val pillEdge = edgeColor
    Column(Modifier.background(colors.surface).navigationBarsPadding()) {
        Box(Modifier.fillMaxWidth().height(2.dp).background(edgeColor))
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp)
                .selectableGroup()
                .drawBehind {
                    val slot = size.width / AppTab.entries.size
                    val edgePx = BarEdge.toPx()
                    val x = pillIndex.value * slot
                    val corner = CornerRadius(PillRadius.toPx())
                    drawRoundRect(pillEdge, Offset(x, edgePx), Size(slot, size.height - edgePx), corner)
                    drawRoundRect(pillFace, Offset(x, 0f), Size(slot, size.height - edgePx), corner)
                },
        ) {
            AppTab.entries.forEach { item ->
                val isSelected = item == selected
                val tint = if (isSelected) colors.onPrimaryContainer else colors.onSurfaceVariant
                Column(
                    Modifier
                        .weight(1f)
                        .heightIn(min = 56.dp)
                        .selectable(
                            selected = isSelected,
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            role = Role.Tab,
                            onClick = { onSelect(item) },
                        ),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
                ) {
                    Icon(item.icon, contentDescription = null, tint = tint)
                    Text(item.label, style = MaterialTheme.typography.labelMedium, color = tint, textAlign = TextAlign.Center)
                }
            }
        }
    }
}
