package com.tileprint

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.tileprint.ui.HomeScreen
import com.tileprint.ui.MockPreviewScreen
import com.tileprint.ui.PrintersScreen
import com.tileprint.ui.ReceiptEditorScreen
import com.tileprint.ui.TilePrintViewModel
import com.tileprint.ui.TilingStudioScreen

private data class NavTab(val route: String, val label: String, val icon: ImageVector)

class MainActivity : ComponentActivity() {
    private val vm: TilePrintViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleShareIntent(intent)

        val tabs = listOf(
            NavTab("home", "Home", Icons.Default.Home),
            NavTab("tiling", "Tiling", Icons.Default.GridOn),
            NavTab("receipt", "Receipt", Icons.Default.ReceiptLong),
            NavTab("printers", "Printers", Icons.Default.Print),
            NavTab("roll", "Roll", Icons.Default.Visibility)
        )

        setContent {
            MaterialTheme {
                val navController = rememberNavController()
                val backStack by navController.currentBackStackEntryAsState()
                val currentRoute = backStack?.destination?.route ?: "home"
                val snackbarMsg by vm.snackbar.collectAsState()
                val showConnectPopup by vm.showConnectPopup.collectAsState()
                val snackbarHostState = remember { SnackbarHostState() }

                LaunchedEffect(snackbarMsg) {
                    snackbarMsg?.let {
                        snackbarHostState.showSnackbar(it)
                        vm.clearSnackbar()
                    }
                }

                if (showConnectPopup) {
                    com.tileprint.ui.ConnectPrinterPopup(
                        vm = vm,
                        onDismiss = { vm.dismissConnectPopup() }
                    )
                }

                // If launched via Share Sheet, jump straight to Tiling Studio
                LaunchedEffect(intent) {
                    if (intent?.action == Intent.ACTION_SEND) {
                        navController.navigate("tiling") {
                            launchSingleTop = true
                        }
                    }
                }

                Scaffold(
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    bottomBar = {
                        NavigationBar {
                            tabs.forEach { tab ->
                                NavigationBarItem(
                                    selected = currentRoute == tab.route,
                                    onClick = {
                                        navController.navigate(tab.route) {
                                            popUpTo("home") { saveState = true }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    },
                                    icon = { Icon(tab.icon, contentDescription = tab.label) },
                                    label = { Text(tab.label) },
                                    modifier = Modifier.testTag("nav_${tab.route}")
                                )
                            }
                        }
                    }
                ) { innerPadding ->
                    NavHost(
                        navController = navController,
                        startDestination = "home",
                        modifier = Modifier.padding(innerPadding)
                    ) {
                        composable("home") {
                            HomeScreen(vm) { route ->
                                navController.navigate(route) {
                                    popUpTo("home") { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            }
                        }
                        composable("tiling") { TilingStudioScreen(vm) }
                        composable("receipt") { ReceiptEditorScreen(vm) }
                        composable("printers") { PrintersScreen(vm) }
                        composable("roll") { MockPreviewScreen(vm) }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShareIntent(intent)
    }

    private fun handleShareIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND) {
            val uri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(Intent.EXTRA_STREAM)
            }
            uri?.let { vm.importUri(it) }
        }
    }
}
