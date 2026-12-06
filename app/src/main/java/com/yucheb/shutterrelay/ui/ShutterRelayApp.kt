package com.yucheb.shutterrelay.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.yucheb.shutterrelay.ui.screens.ConnectScreen
import com.yucheb.shutterrelay.ui.screens.GalleryScreen
import com.yucheb.shutterrelay.ui.screens.RemoteScreen
import com.yucheb.shutterrelay.ui.screens.SettingsScreen
import com.yucheb.shutterrelay.ui.screens.TransfersScreen

private enum class Screen(val label: String, val icon: ImageVector) {
    CONNECT("连接", Icons.Outlined.Wifi),
    GALLERY("相册", Icons.Outlined.PhotoLibrary),
    TRANSFERS("传输", Icons.Outlined.SwapVert),
    REMOTE("遥控", Icons.Outlined.CameraAlt),
    SETTINGS("设置", Icons.Outlined.Settings),
}

@Composable
fun ShutterRelayApp(viewModel: AppViewModel = viewModel()) {
    var screen by remember { mutableStateOf(Screen.CONNECT) }
    val snackbar = remember { SnackbarHostState() }
    val connection by viewModel.connection.collectAsStateWithLifecycle()
    val transferCount by viewModel.transfers.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.messages.collect { snackbar.showSnackbar(it) }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                Screen.entries.forEach { item ->
                    NavigationBarItem(
                        selected = screen == item,
                        onClick = { screen = item },
                        icon = { Icon(item.icon, contentDescription = item.label) },
                        label = {
                            val active = item == Screen.TRANSFERS &&
                                transferCount.any { it.status.name == "RUNNING" || it.status.name == "QUEUED" }
                            Text(if (active) "传输 •" else item.label)
                        },
                    )
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (screen) {
                Screen.CONNECT -> ConnectScreen(
                    vm = viewModel,
                    onOpenGallery = { screen = Screen.GALLERY },
                )
                Screen.GALLERY -> GalleryScreen(viewModel)
                Screen.TRANSFERS -> TransfersScreen(viewModel)
                Screen.REMOTE -> RemoteScreen(viewModel)
                Screen.SETTINGS -> SettingsScreen(viewModel)
            }
        }
    }
}
