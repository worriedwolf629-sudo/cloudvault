package com.cloudvault.app.ui.navigation

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.cloudvault.app.ui.dashboard.DashboardScreen
import com.cloudvault.app.ui.gallery.GalleryScreen
import com.cloudvault.app.ui.queue.QueueScreen
import com.cloudvault.app.ui.settings.SettingsScreen

@Composable
fun CloudVaultAppScaffold(
    modifier: Modifier = Modifier,
) {
    var currentDestination by rememberSaveable { mutableStateOf(AppDestination.DASHBOARD) }

    Scaffold(
        modifier = modifier,
        bottomBar = {
            NavigationBar {
                AppDestination.entries.forEach { destination ->
                    val selected = destination == currentDestination
                    NavigationBarItem(
                        selected = selected,
                        onClick = { currentDestination = destination },
                        icon = {
                            Icon(
                                imageVector = if (selected) destination.selectedIcon else destination.unselectedIcon,
                                contentDescription = destination.label,
                            )
                        },
                        label = { Text(destination.label) },
                    )
                }
            }
        },
    ) { innerPadding ->
        when (currentDestination) {
            AppDestination.DASHBOARD -> DashboardScreen(modifier = Modifier.padding(innerPadding))
            AppDestination.GALLERY -> GalleryScreen(modifier = Modifier.padding(innerPadding))
            AppDestination.QUEUE -> QueueScreen(modifier = Modifier.padding(innerPadding))
            AppDestination.SETTINGS -> SettingsScreen(modifier = Modifier.padding(innerPadding))
        }
    }
}

