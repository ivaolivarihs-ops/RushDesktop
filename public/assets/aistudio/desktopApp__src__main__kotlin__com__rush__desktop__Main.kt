package com.rush.desktop

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import java.awt.Dimension

fun main() = application {
    val state = remember { DesktopAppState() }
    val windowState = rememberWindowState(
        placement = if (state.prefs.isMaximized) WindowPlacement.Maximized else WindowPlacement.Floating,
        size = DpSize(state.prefs.windowWidthDp.coerceAtLeast(960).dp, state.prefs.windowHeightDp.coerceAtLeast(640).dp),
        position = if (state.prefs.windowPosX >= 0 && state.prefs.windowPosY >= 0) {
            WindowPosition(state.prefs.windowPosX.dp, state.prefs.windowPosY.dp)
        } else {
            WindowPosition.PlatformDefault
        }
    )

    // Auto-check Google Drive when launching with a connected folder.
    LaunchedEffect(Unit) {
        if (state.prefs.autoSyncEnabled && !state.prefs.driveFolderId.isNullOrBlank()) {
            state.syncWithGoogleDrive(manual = false)
        }
    }

    Window(
        onCloseRequest = {
            state.updatePrefs {
                it.copy(
                    isMaximized = windowState.placement == WindowPlacement.Maximized,
                    windowWidthDp = windowState.size.width.value.toInt().coerceAtLeast(960),
                    windowHeightDp = windowState.size.height.value.toInt().coerceAtLeast(640),
                    windowPosX = windowState.position.x.value.toInt(),
                    windowPosY = windowState.position.y.value.toInt()
                )
            }
            exitApplication()
        },
        title = "RUSH — Flashcards",
        state = windowState
    ) {
        window.minimumSize = Dimension(960, 640)
        RushDesktopTheme(state.currentTheme) {
            DesktopShell(state = state, window = window)
        }
    }
}
