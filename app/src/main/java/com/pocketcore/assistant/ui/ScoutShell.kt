package com.pocketcore.assistant.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.pocketcore.assistant.ui.theme.ScoutSerif

/** Field Notes top bar: serif tab title, Settings gear and Close (both kept from the old bar). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScoutTopBar(
    title: String,
    settingsSelected: Boolean,
    onSettings: () -> Unit,
    onClose: () -> Unit
) {
    TopAppBar(
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall.copy(fontFamily = ScoutSerif)
            )
        },
        actions = {
            IconButton(onClick = onSettings) {
                Icon(
                    imageVector = Icons.Default.Settings,
                    contentDescription = "Settings",
                    tint = if (settingsSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = onClose) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Close",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.background,
            scrolledContainerColor = MaterialTheme.colorScheme.background,
            titleContentColor = MaterialTheme.colorScheme.onBackground
        )
    )
}

private data class ScoutTab(val label: String, val icon: ImageVector)

private val ScoutTabs = listOf(
    ScoutTab("Home", Icons.Default.Home),
    ScoutTab("AI", Icons.Default.AutoAwesome),
    ScoutTab("Library", Icons.Default.Folder),
    ScoutTab("Tools", Icons.Default.Build)
)

/**
 * Field Notes bottom bar: flat, 1dp top hairline, accent line over the selected tab.
 * Tab indices 0..3 are unchanged. selectedTab == 4 (Settings) shows no tab selected, as before.
 */
@Composable
fun ScoutBottomBar(
    selectedTab: Int,
    onSelect: (Int) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.navigationBars)
    ) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        Row(modifier = Modifier.fillMaxWidth().height(64.dp)) {
            ScoutTabs.forEachIndexed { index, tab ->
                val selected = selectedTab == index
                val tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .selectable(selected = selected, role = Role.Tab, onClick = { onSelect(index) }),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp)
                            .background(if (selected) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.Transparent)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Icon(tab.icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(text = tab.label, style = MaterialTheme.typography.labelMedium, color = tint, maxLines = 1)
                }
            }
        }
    }
}
