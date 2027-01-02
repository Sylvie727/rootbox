package dev.rootbox.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.rootbox.app.ui.MainViewModel
import dev.rootbox.app.ui.RootBoxUiState
import dev.rootbox.app.ui.ToolsSubTab

@Composable
fun ToolsHubScreen(
    state: RootBoxUiState,
    viewModel: MainViewModel
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ToolsSubTab.entries.forEach { sub ->
                FilterChip(
                    selected = state.toolsSubTab == sub,
                    onClick = { viewModel.selectToolsSubTab(sub) },
                    label = { Text(sub.label, maxLines = 1) }
                )
            }
        }

        Box(modifier = Modifier.weight(1f)) {
            when (state.toolsSubTab) {
                ToolsSubTab.TWEAKS -> ScriptsScreen(state = state, viewModel = viewModel)
                ToolsSubTab.APPS -> AppsScreen(state = state, viewModel = viewModel)
                ToolsSubTab.MODULES -> ModulesScreen(state = state, viewModel = viewModel)
                ToolsSubTab.SAFETY -> SafetyScreen(state = state, viewModel = viewModel)
            }
        }
    }
}
