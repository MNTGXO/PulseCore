package com.mntgxo.pulsecore.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.mntgxo.pulsecore.ui.theme.PulseCoreTheme

@Composable
fun DashboardScreen(
    state: PulseCoreState,
    viewModel: PulseCoreViewModel,
    onNavigateApps: () -> Unit,
    onNavigateSystem: () -> Unit,
    onNavigateLab: () -> Unit,
    onNavigateSettings: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        // Dashboard content implementation
    }
}

@Composable
fun AppsScreen(
    state: PulseCoreState,
    viewModel: PulseCoreViewModel
) {
    Column(modifier = Modifier.fillMaxSize()) {
        // Apps screen content
    }
}

@Composable
fun SystemScreen(
    state: PulseCoreState,
    viewModel: PulseCoreViewModel
) {
    Column(modifier = Modifier.fillMaxSize()) {
        // System screen content
    }
}

@Composable
fun PulseLabScreen(
    state: PulseCoreState,
    viewModel: PulseCoreViewModel
) {
    Column(modifier = Modifier.fillMaxSize()) {
        // Pulse Lab screen content
    }
}

@Composable
fun SettingsScreen(
    state: PulseCoreState,
    viewModel: PulseCoreViewModel,
    onBack: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        // Settings screen content
    }
    viewModel: PulseCoreViewModel,
    onNavigateApps: () -> Unit,
    onNavigateSystem: () -> Unit,
    onNavigateLab: () -> Unit,
    onNavigateSettings: () -> Unit
) {
    // TODO: Implement dashboard UI
    Text("Dashboard Screen")
}

@Composable
fun AppsScreen(
    state: PulseCoreState,
    viewModel: PulseCoreViewModel
) {
    // TODO: Implement apps UI 
    Text("Apps Screen")
}

@Composable 
fun SystemScreen(
    state: PulseCoreState,
    viewModel: PulseCoreViewModel
) {
    // TODO: Implement system UI
    Text("System Screen")
}

@Composable
fun PulseLabScreen(
    state: PulseCoreState,
    viewModel: PulseCoreViewModel
) {
    // TODO: Implement lab UI
    Text("Pulse Lab Screen")
}

@Composable
fun SettingsScreen(
    state: PulseCoreState,
    viewModel: PulseCoreViewModel,
    onBack: () -> Unit
) {
    // TODO: Implement settings UI
    Text("Settings Screen")
}
    viewModel: PulseCoreViewModel,
    onNavigateApps: () -> Unit,
    onNavigateSystem: () -> Unit,
    onNavigateLab: () -> Unit,
    onNavigateSettings: () -> Unit
) {
    // Dashboard UI implementation
}

@Composable
fun AppsScreen(
    state: PulseCoreState,
    viewModel: PulseCoreViewModel
) {
    // Apps UI implementation
}

@Composable
fun SystemScreen(
    state: PulseCoreState,
    viewModel: PulseCoreViewModel
) {
    // System UI implementation
}

@Composable
fun PulseLabScreen(
    state: PulseCoreState,
    viewModel: PulseCoreViewModel
) {
    // Pulse Lab UI implementation
}

@Composable
fun SettingsScreen(
    state: PulseCoreState,
    viewModel: PulseCoreViewModel,
    onBack: () -> Unit
) {
    // Settings UI implementation
}
    viewModel: PulseCoreViewModel,
    onNavigateApps: () -> Unit,
    onNavigateSystem: () -> Unit, 
    onNavigateLab: () -> Unit,
    onNavigateSettings: () -> Unit
) {
    // TODO: Implement dashboard UI
}

@Composable
fun AppsScreen(
    state: PulseCoreState,
    viewModel: PulseCoreViewModel
) {
    // TODO: Implement apps UI  
}

@Composable 
fun SystemScreen(
    state: PulseCoreState,
    viewModel: PulseCoreViewModel
) {
    // TODO: Implement system UI
}

@Composable
fun PulseLabScreen(
    state: PulseCoreState,
    viewModel: PulseCoreViewModel  
) {
    // TODO: Implement lab UI
}

@Composable
fun SettingsScreen(
    state: PulseCoreState,
    viewModel: PulseCoreViewModel,
    onBack: () -> Unit
) {
    // TODO: Implement settings UI
}
    modifier: Modifier = Modifier
) {
    // Dashboard UI implementation
}

@Composable
fun AppsScreen(
    navController: NavHostController,
    modifier: Modifier = Modifier
) {
    // Apps UI implementation
}

@Composable
fun SystemScreen(
    navController: NavHostController,
    modifier: Modifier = Modifier
) {
    // System UI implementation
}

@Composable
fun PulseLabScreen(
    navController: NavHostController,
    modifier: Modifier = Modifier
) {
    // PulseLab UI implementation
}

@Composable
fun SettingsScreen(
    navController: NavHostController,
    modifier: Modifier = Modifier
) {
    // Settings UI implementation
}

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.mntgxo.pulsecore.ui.screens.AppsScreen
import com.mntgxo.pulsecore.ui.screens.DashboardScreen
import com.mntgxo.pulsecore.ui.screens.PulseLabScreen
import com.mntgxo.pulsecore.ui.screens.SettingsScreen
import com.mntgxo.pulsecore.ui.screens.SystemScreen
import com.mntgxo.pulsecore.ui.theme.PulseCoreTheme
import com.mntgxo.pulsecore.ui.theme.LocalPulseColors
import com.mntgxo.pulsecore.ui.viewmodel.PulseViewModel

private data class NavTab(
    val route: String,
    val label: String,
    val icon: ImageVector
)

private val bottomTabs = listOf(
    NavTab("core", "Core", Icons.Rounded.Dashboard),
    NavTab("apps", "Apps", Icons.Rounded.Apps),
    NavTab("system", "System", Icons.Rounded.Memory),
    NavTab("lab", "PulseLab", Icons.Rounded.AutoAwesome)
)

@Composable
fun PulseCoreNavHost(viewModel: PulseViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val navController = rememberNavController()
    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route ?: "core"
    val snackbarHostState = remember { SnackbarHostState() }
    val colors = LocalPulseColors.current

    LaunchedEffect(state.snackbarMessage) {
        val msg = state.snackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg, duration = SnackbarDuration.Short)
        viewModel.clearMessage()
    }

    fun navigateTab(route: String) {
        if (currentRoute == route) return
        navController.navigate(route) {
            popUpTo("core") { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = {
            SnackbarHost(hostState = snackbarHostState) { data ->
                Snackbar(
                    snackbarData = data,
                    containerColor = colors.cardElevated,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    shape = RoundedCornerShape(14.dp)
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = innerPadding.calculateTopPadding())
        ) {
            NavHost(
                navController = navController,
                startDestination = "core",
                modifier = Modifier.fillMaxSize()
            ) {
                composable("core") {
                    DashboardScreen(
                        state = state,
                        viewModel = viewModel,
                        onNavigateApps = { navigateTab("apps") },
                        onNavigateSystem = { navigateTab("system") },
                        onNavigateLab = { navigateTab("lab") },
                        onNavigateSettings = { navController.navigate("settings") }
                    )
                }
                composable("apps") {
                    AppsScreen(state = state, viewModel = viewModel)
                }
                composable("system") {
                    SystemScreen(state = state, viewModel = viewModel)
                }
                composable("lab") {
                    PulseLabScreen(state = state, viewModel = viewModel)
                }
                composable("settings") {
                    SettingsScreen(
                        state = state,
                        viewModel = viewModel,
                        onBack = { navController.popBackStack() }
                    )
                }
            }

            // Floating Glass Bottom Navigation Dock
            if (currentRoute != "settings") {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .windowInsetsPadding(WindowInsets.navigationBars)
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(22.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                        border = BorderStroke(1.dp, colors.cardBorder),
                        shadowElevation = 12.dp
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 7.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            bottomTabs.forEach { tab ->
                                val selected = currentRoute == tab.route
                                val activeColor = if (tab.route == "lab") colors.violet else colors.cyan
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(if (selected) activeColor.copy(alpha = 0.14f) else Color.Transparent)
                                        .clickable { navigateTab(tab.route) }
                                        .padding(vertical = 7.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Icon(
                                        imageVector = tab.icon,
                                        contentDescription = tab.label,
                                        tint = if (selected) activeColor else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(21.dp)
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = tab.label,
                                        fontSize = 10.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (selected) activeColor else MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
