package com.cloudvault.app.ui.navigation

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.cloudvault.app.ui.dashboard.DashboardScreen
import com.cloudvault.app.ui.gallery.GalleryScreen
import com.cloudvault.app.ui.queue.QueueScreen
import com.cloudvault.app.ui.settings.SettingsScreen

@Composable
fun CloudVaultAppScaffold(
    modifier: Modifier = Modifier,
) {
    var currentDestination by rememberSaveable { mutableStateOf(AppDestination.GALLERY) }
    var dashboardTab by rememberSaveable { mutableIntStateOf(0) }

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            NavigationBar(
                containerColor = MaterialTheme.colorScheme.surface,
                tonalElevation = 2.dp,
            ) {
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
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            selectedTextColor = MaterialTheme.colorScheme.primary,
                            indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                    )
                }
            }
        },
    ) { innerPadding ->
        when (currentDestination) {
            AppDestination.GALLERY -> GalleryScreen(modifier = Modifier.padding(innerPadding))
            AppDestination.DASHBOARD -> Column(
                modifier = Modifier
                    .padding(innerPadding)
                    .fillMaxSize(),
            ) {
                PrimaryTabRow(
                    selectedTabIndex = dashboardTab,
                    containerColor = MaterialTheme.colorScheme.surface,
                ) {
                    Tab(
                        selected = dashboardTab == 0,
                        onClick = { dashboardTab = 0 },
                        text = { Text("Overview") },
                    )
                    Tab(
                        selected = dashboardTab == 1,
                        onClick = { dashboardTab = 1 },
                        text = { Text("Uploads") },
                    )
                }
                if (dashboardTab == 0) {
                    DashboardScreen(modifier = Modifier.weight(1f))
                } else {
                    QueueScreen(modifier = Modifier.weight(1f))
                }
            }
            AppDestination.SETTINGS -> SettingsScreen(modifier = Modifier.padding(innerPadding))
        }
    }
}
