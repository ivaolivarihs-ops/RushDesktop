package com.rush.flashcards.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.FormatSize
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.rush.flashcards.ui.components.RushApkgIconBadge
import com.rush.flashcards.ui.components.RushBrandIcon
import com.rush.flashcards.ui.components.RushFileIconBadge
import com.rush.flashcards.ui.components.RushGlassSubSurface
import com.rush.flashcards.ui.components.RushModernCard
import com.rush.flashcards.ui.components.previewTokensFor
import com.rush.flashcards.ui.theme.LocalRushThemeTokens
import com.rush.flashcards.ui.theme.RushAppTheme
import com.rush.flashcards.ui.theme.colorSchemeFor
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.rush.flashcards.data.drive.DriveBackupFile
import com.rush.flashcards.data.drive.DriveBackupFileType
import com.rush.flashcards.data.drive.DriveFolderRole
import com.rush.flashcards.data.drive.SyncState
import kotlin.math.roundToInt
import com.rush.flashcards.data.drive.DriveBackupStatus
import com.rush.flashcards.data.drive.GoogleDriveLinkParser
import java.text.DateFormat
import java.util.Date
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import com.rush.flashcards.domain.GuideCatalog
import com.rush.flashcards.domain.GuideDefinition
import com.rush.flashcards.domain.GuideTargets
import com.rush.flashcards.ui.components.RushDialog
import com.rush.flashcards.ui.guide.guideTarget

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    themeMode: String,
    onSetThemeMode: (String) -> Unit,
    textScale: Float = 1.0f,
    onSetTextScale: (Float) -> Unit = {},
    driveStatus: DriveBackupStatus,
    onConnectDriveFolder: (String) -> Unit,
    onDisconnectDriveFolder: () -> Unit,
    onBackupNow: () -> Unit,
    onRefreshDriveBackups: () -> Unit,
    onToggleAutoSync: (Boolean) -> Unit,
    onRestoreDriveFile: (DriveBackupFile) -> Unit,
    onMassImportDriveFiles: (List<DriveBackupFile>) -> Unit = {},
    onConfirmRestoreConflict: (Boolean) -> Unit,
    onCancelRestoreConflict: () -> Unit,
    completedGuideIds: Set<String> = emptySet(),
    onStartGuide: (String) -> Unit = {},
    onResetGuideProgress: () -> Unit = {}
) {
    val clipboard = LocalClipboardManager.current
    var folderLinkInput by remember(driveStatus.folderUrl) {
        mutableStateOf(driveStatus.folderUrl.orEmpty())
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        val systemDark = isSystemInDarkTheme()
        val activeTheme = remember(themeMode, systemDark) { RushAppTheme.fromKey(themeMode, systemDark) }
        var previewThemeKey by rememberSaveable(activeTheme.key) { mutableStateOf(activeTheme.key) }
        val previewTheme = remember(previewThemeKey, systemDark) {
            RushAppTheme.fromKey(previewThemeKey, systemDark)
        }
        var isThemePanelExpanded by rememberSaveable { mutableStateOf(false) }

        RushModernCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        RushBrandIcon(themeOverride = activeTheme, size = 34.dp)
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                "Theme Customization",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                "Active: ${activeTheme.displayName}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    SettingsExpandToggleButton(
                        expanded = isThemePanelExpanded,
                        collapsedLabel = "Show Themes",
                        expandedLabel = "Hide",
                        onClick = { isThemePanelExpanded = !isThemePanelExpanded }
                    )
                }

                AnimatedVisibility(
                    visible = isThemePanelExpanded,
                    enter = expandVertically(animationSpec = tween(220)) + fadeIn(animationSpec = tween(180)),
                    exit = shrinkVertically(animationSpec = tween(200)) + fadeOut(animationSpec = tween(140))
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            "Preview each theme, its matching app icon, and apply it across RUSH.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            RushAppTheme.entries.forEach { theme ->
                                val isPreviewing = previewTheme == theme
                                val isApplied = activeTheme == theme
                                val itemShape = RoundedCornerShape(16.dp)
                                RushGlassSubSurface(
                                    highlighted = isPreviewing,
                                    shape = itemShape,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { previewThemeKey = theme.key }
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        modifier = Modifier.padding(12.dp)
                                    ) {
                                        RushBrandIcon(
                                            themeOverride = theme,
                                            size = 44.dp
                                        )
                                        Column(
                                            verticalArrangement = Arrangement.spacedBy(6.dp),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                    modifier = Modifier.weight(1f)
                                                ) {
                                                    Text(
                                                        theme.displayName,
                                                        style = MaterialTheme.typography.titleSmall,
                                                        fontWeight = FontWeight.Bold,
                                                        color = MaterialTheme.colorScheme.onSurface
                                                    )
                                                    if (theme.isGlossy) {
                                                        Surface(
                                                            color = MaterialTheme.colorScheme.secondaryContainer,
                                                            shape = RoundedCornerShape(6.dp)
                                                        ) {
                                                            Text(
                                                                "Glossy",
                                                                style = MaterialTheme.typography.labelSmall,
                                                                fontWeight = FontWeight.SemiBold,
                                                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                            )
                                                        }
                                                    }
                                                }
                                                if (isApplied) {
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                                    ) {
                                                        Icon(
                                                            Icons.Rounded.CheckCircle,
                                                            contentDescription = "Active",
                                                            tint = MaterialTheme.colorScheme.primary,
                                                            modifier = Modifier.size(16.dp)
                                                        )
                                                        Text(
                                                            "Active",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            fontWeight = FontWeight.Bold,
                                                            color = MaterialTheme.colorScheme.primary
                                                        )
                                                    }
                                                }
                                            }
                                            Text(
                                                theme.subtitle,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                theme.paletteSwatches.forEach { (_, swatchColor) ->
                                                    Box(
                                                        modifier = Modifier
                                                            .size(18.dp)
                                                            .clip(CircleShape)
                                                            .background(swatchColor)
                                                            .border(
                                                                BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                                                CircleShape
                                                            )
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Visual Preview of the selected theme and its dynamic app icon before applying
                        Text(
                            "Preview: ${previewTheme.displayName}",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        ThemeVisualPreviewCard(theme = previewTheme)

                        Button(
                            onClick = { onSetThemeMode(previewTheme.key) },
                            enabled = previewTheme != activeTheme,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp)
                        ) {
                            Text(
                                if (previewTheme == activeTheme) {
                                    "${previewTheme.displayName} Applied"
                                } else {
                                    "Apply ${previewTheme.displayName}"
                                }
                            )
                        }
                    }
                }
            }
        }

        // Compact Global Text Size Settings
        RushModernCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            Icons.Rounded.FormatSize,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            "Text Size",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(
                                text = "${(textScale * 100).roundToInt()}%",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                    TextButton(
                        onClick = { onSetTextScale(1.0f) },
                        enabled = textScale != 1.0f,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        modifier = Modifier.heightIn(min = 32.dp)
                    ) {
                        Text("Reset", style = MaterialTheme.typography.labelMedium)
                    }
                }
                Slider(
                    value = textScale.coerceIn(0.85f, 1.35f),
                    onValueChange = { raw ->
                        val snapped = (raw * 20f).roundToInt() / 20f
                        onSetTextScale(snapped.coerceIn(0.85f, 1.35f))
                    },
                    valueRange = 0.85f..1.35f,
                    steps = 9,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(32.dp)
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    val presets = listOf(
                        "Smaller" to 0.85f,
                        "Default" to 1.0f,
                        "Larger" to 1.15f,
                        "XL" to 1.30f
                    )
                    presets.forEach { (label, value) ->
                        val selected = kotlin.math.abs(textScale - value) < 0.03f
                        FilterChip(
                            selected = selected,
                            onClick = { onSetTextScale(value) },
                            label = {
                                Text(
                                    label,
                                    style = MaterialTheme.typography.labelMedium
                                )
                            },
                            shape = RoundedCornerShape(10.dp),
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                labelColor = MaterialTheme.colorScheme.onSurface
                            ),
                            modifier = Modifier.heightIn(min = 30.dp)
                        )
                    }
                }
            }
        }

        // Expandable Google Drive Backup & Sync (matching Theme Customization's presentation)
        var isDrivePanelExpanded by rememberSaveable { mutableStateOf(false) }
        var isBackupsListExpanded by rememberSaveable { mutableStateOf(false) }

        RushModernCard(
            modifier = Modifier
                .fillMaxWidth()
                .guideTarget(GuideTargets.SETTINGS_DRIVE_CARD)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        val icon = when {
                            driveStatus.isSyncing || driveStatus.isRestoring -> Icons.Rounded.CloudSync
                            !driveStatus.isOnline || !driveStatus.isConnected -> Icons.Rounded.CloudOff
                            else -> Icons.Rounded.CloudDone
                        }
                        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.weight(1f)) {
                            Text(
                                "Google Drive Backup & Sync",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = driveStatus.statusText,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (driveStatus.lastSyncError != null) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.primary
                                }
                            )
                        }
                    }

                    SettingsExpandToggleButton(
                        expanded = isDrivePanelExpanded,
                        collapsedLabel = "Show Drive",
                        expandedLabel = "Hide",
                        onClick = { isDrivePanelExpanded = !isDrivePanelExpanded }
                    )
                }

                AnimatedVisibility(
                    visible = isDrivePanelExpanded,
                    enter = expandVertically(animationSpec = tween(220)) + fadeIn(animationSpec = tween(180)),
                    exit = shrinkVertically(animationSpec = tween(200)) + fadeOut(animationSpec = tween(140))
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                "Create a folder in Google Drive, copy its folder link, and paste it below. " +
                                    "RUSH automatically synchronizes decks, flashcards, cloze/MCQ cards, images, notes, FSRS/Cram scheduling, and study history in native .rush format (also restores legacy .apkg backups).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            RushFileIconBadge(size = 28.dp)
                        }

                        OutlinedTextField(
                            value = folderLinkInput,
                            onValueChange = { newText ->
                                folderLinkInput = newText
                                if (!driveStatus.isConnected &&
                                    !driveStatus.isConnecting &&
                                    newText.contains("drive.google.com", ignoreCase = true) &&
                                    GoogleDriveLinkParser.extractFolderId(newText) != null
                                ) {
                                    onConnectDriveFolder(newText)
                                }
                            },
                            label = { Text("Google Drive Folder Link") },
                            placeholder = { Text("https://drive.google.com/drive/folders/...") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(
                                onClick = { onConnectDriveFolder(folderLinkInput) },
                                enabled = folderLinkInput.isNotBlank() && !driveStatus.isConnecting,
                                modifier = Modifier.weight(1f)
                            ) {
                                if (driveStatus.isConnecting) {
                                    CircularProgressIndicator(
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(16.dp),
                                        color = MaterialTheme.colorScheme.onPrimary
                                    )
                                    Spacer(Modifier.width(8.dp))
                                }
                                Text(if (driveStatus.isConnected) "Reconnect Folder" else "Connect Folder")
                            }

                            if (driveStatus.isConnected) {
                                OutlinedButton(
                                    onClick = onDisconnectDriveFolder,
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)
                                ) {
                                    Text("Disconnect")
                                }
                            }
                        }

                        if (driveStatus.lastSyncError != null) {
                            Surface(
                                color = MaterialTheme.colorScheme.errorContainer,
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = driveStatus.lastSyncError,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }

                        if (driveStatus.needsApiConsoleSetup) {
                            RushGlassSubSurface(
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.padding(12.dp)
                                ) {
                                    Text(
                                        "One-Time Google Cloud Setup",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        "1. Open Google Cloud Console → Enable 'Google Drive API'.\n" +
                                            "2. Configure OAuth Consent Screen (External → add your email as Test User).\n" +
                                            "3. Create Credentials → OAuth Client ID → Android.\n" +
                                            "4. Enter this Package Name and SHA-1:",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        "Package: ${driveStatus.appPackageName}",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    if (!driveStatus.appSha1.isNullOrBlank()) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text(
                                                "SHA-1: ${driveStatus.appSha1}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                modifier = Modifier.weight(1f)
                                            )
                                            TextButton(
                                                onClick = { clipboard.setText(AnnotatedString(driveStatus.appSha1)) }
                                            ) {
                                                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text("Copy")
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (driveStatus.isConnected) {
                            HorizontalDivider()

                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    "Connected Folder: ${driveStatus.folderName ?: driveStatus.folderId}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                if (driveStatus.syncFolderId != null && driveStatus.backupsFolderId != null) {
                                    Text(
                                        "Auto-sync: RUSH/Sync • Manual backups: RUSH/Backups",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (!driveStatus.accountName.isNullOrBlank()) {
                                    Text(
                                        "Account: ${driveStatus.accountName}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    text = "Last auto-sync: ${
                                        driveStatus.lastSyncedAt?.let { formatTimestamp(it) } ?: "Never"
                                    }",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "Last manual backup: ${
                                        driveStatus.lastSuccessfulBackupAt?.let { formatTimestamp(it) } ?: "Never"
                                    }",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "Auto-sync changes",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        "Updates rolling sync file automatically when online (never creates dated snapshots)",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = driveStatus.autoSyncEnabled,
                                    onCheckedChange = onToggleAutoSync
                                )
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                Button(
                                    onClick = onBackupNow,
                                    enabled = !driveStatus.isSyncing && !driveStatus.isRestoring,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Rounded.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (driveStatus.isSyncing) "Backing up..." else "Backup Now")
                                }
                                OutlinedButton(
                                    onClick = onRefreshDriveBackups,
                                    enabled = !driveStatus.isSyncing && !driveStatus.isRestoring,
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)
                                ) {
                                    Icon(Icons.Rounded.Refresh, contentDescription = "Refresh", modifier = Modifier.size(18.dp))
                                }
                            }

                            HorizontalDivider()

                            // Hoist checkbox selection above AnimatedVisibility so collapsing preserves user choices.
                            var selectedIds by remember(driveStatus.availableBackups) {
                                mutableStateOf(
                                    driveStatus.availableBackups
                                        .filter {
                                            it.folderRole != DriveFolderRole.BACKUPS &&
                                                it.folderRole != DriveFolderRole.SYNC &&
                                                !it.name.contains(" RUSH Backup", ignoreCase = true) &&
                                                !it.name.endsWith(" RUSH.rush") &&
                                                !it.name.endsWith(" RUSH.apkg") &&
                                                !it.name.startsWith("RUSH_Backup_") &&
                                                !it.name.equals("rush_sync_latest.rush", ignoreCase = true) &&
                                                !it.name.equals("rush_sync_latest.apkg", ignoreCase = true)
                                        }
                                        .map { it.id }
                                        .toSet()
                                )
                            }
                            val selectedFiles = driveStatus.availableBackups.filter { it.id in selectedIds }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(
                                        "Available Backups (${driveStatus.availableBackups.size})",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = if (driveStatus.availableBackups.isEmpty()) {
                                            "No backups detected yet"
                                        } else if (isBackupsListExpanded) {
                                            "Select files to mass import or restore individually"
                                        } else {
                                            "${driveStatus.availableBackups.size} file(s) available in folder"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }

                                if (driveStatus.availableBackups.isNotEmpty()) {
                                    SettingsExpandToggleButton(
                                        expanded = isBackupsListExpanded,
                                        collapsedLabel = "Show List",
                                        expandedLabel = "Hide",
                                        onClick = { isBackupsListExpanded = !isBackupsListExpanded }
                                    )
                                }
                            }

                            if (driveStatus.availableBackups.isEmpty()) {
                                Text(
                                    "No backups detected in this folder yet. Tap Backup Now to create one.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                AnimatedVisibility(
                                    visible = isBackupsListExpanded,
                                    enter = expandVertically(animationSpec = tween(220)) + fadeIn(animationSpec = tween(180)),
                                    exit = shrinkVertically(animationSpec = tween(200)) + fadeOut(animationSpec = tween(140))
                                ) {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            OutlinedButton(
                                                onClick = {
                                                    val targets = if (selectedFiles.isNotEmpty()) selectedFiles else driveStatus.availableBackups
                                                    onMassImportDriveFiles(targets)
                                                },
                                                enabled = !driveStatus.isRestoring && !driveStatus.isSyncing && driveStatus.availableBackups.isNotEmpty(),
                                                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)
                                            ) {
                                                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(6.dp))
                                                Text(
                                                    if (selectedFiles.isNotEmpty()) {
                                                        "Mass Import (${selectedFiles.size})"
                                                    } else {
                                                        "Mass Import All (${driveStatus.availableBackups.size})"
                                                    }
                                                )
                                            }
                                        }

                                        val listModifier = if (driveStatus.availableBackups.size > 4) {
                                            Modifier
                                                .fillMaxWidth()
                                                .heightIn(max = 320.dp)
                                                .verticalScroll(rememberScrollState())
                                        } else {
                                            Modifier.fillMaxWidth()
                                        }
                                        Column(
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                            modifier = listModifier
                                        ) {
                                            driveStatus.availableBackups.forEach { file ->
                                                val isChecked = file.id in selectedIds
                                                val isRushFile = file.type == DriveBackupFileType.RUSH ||
                                                    file.name.endsWith(".rush", ignoreCase = true) ||
                                                    file.name.endsWith(".apkj", ignoreCase = true)
                                                RushGlassSubSurface(
                                                    highlighted = isChecked,
                                                    shape = RoundedCornerShape(12.dp),
                                                    modifier = Modifier.fillMaxWidth()
                                                ) {
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.SpaceBetween,
                                                        modifier = Modifier.padding(6.dp)
                                                    ) {
                                                        Checkbox(
                                                            checked = isChecked,
                                                            onCheckedChange = { checked ->
                                                                selectedIds = if (checked) selectedIds + file.id else selectedIds - file.id
                                                            },
                                                            enabled = !driveStatus.isRestoring && !driveStatus.isSyncing
                                                        )
                                                        if (isRushFile) {
                                                            RushFileIconBadge(size = 34.dp)
                                                        } else {
                                                            RushApkgIconBadge(size = 34.dp)
                                                        }
                                                        Spacer(Modifier.width(8.dp))
                                                        Column(modifier = Modifier.weight(1f)) {
                                                            Text(
                                                                file.name,
                                                                style = MaterialTheme.typography.bodyMedium,
                                                                fontWeight = FontWeight.Medium,
                                                                color = MaterialTheme.colorScheme.onSurface
                                                            )
                                                            val kind = when {
                                                                file.folderRole == DriveFolderRole.BACKUPS ||
                                                                    file.name.contains(" RUSH Backup", ignoreCase = true) ->
                                                                    "Manual backup"
                                                                file.folderRole == DriveFolderRole.SYNC ||
                                                                    file.name.equals("rush_sync_latest.rush", ignoreCase = true) ||
                                                                    file.name.equals("rush_sync_latest.apkg", ignoreCase = true) ->
                                                                    "Auto-sync snapshot"
                                                                file.name.endsWith(" RUSH.rush") ||
                                                                    file.name.endsWith(" RUSH.apkg") ||
                                                                    file.name.startsWith("RUSH_Backup_") ->
                                                                    "Dated snapshot"
                                                                isRushFile -> "RUSH package"
                                                                else -> "APKG package"
                                                            }
                                                            Text(
                                                                "$kind • ${formatSize(file.sizeBytes)} • ${
                                                                    if (file.modifiedAtMs > 0L) formatTimestamp(file.modifiedAtMs) else "Unknown date"
                                                                }",
                                                                style = MaterialTheme.typography.labelSmall,
                                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                                            )
                                                        }
                                                        TextButton(
                                                            onClick = { onRestoreDriveFile(file) },
                                                            enabled = !driveStatus.isRestoring && !driveStatus.isSyncing
                                                        ) {
                                                            Icon(Icons.Rounded.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                                                            Spacer(Modifier.width(4.dp))
                                                            Text("Restore")
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        GuidesSectionCard(
            completedGuideIds = completedGuideIds,
            onStartGuide = onStartGuide,
            onResetGuideProgress = onResetGuideProgress
        )
    }

    val conflict = driveStatus.pendingRestoreConflict
    if (conflict != null) {
        RushDialog(
            onDismissRequest = onCancelRestoreConflict,
            icon = {
                Icon(
                    Icons.Rounded.Warning,
                    contentDescription = null,
                    tint = if (conflict.isBackupOlderThanLocal) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                )
            },
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (
                        conflict.driveFile.type == DriveBackupFileType.RUSH ||
                        conflict.driveFile.name.endsWith(".rush", ignoreCase = true) ||
                        conflict.driveFile.name.endsWith(".apkj", ignoreCase = true)
                    ) {
                        RushFileIconBadge(size = 28.dp)
                    } else {
                        RushApkgIconBadge(size = 28.dp)
                    }
                    Text(
                        if (conflict.isBackupOlderThanLocal) "Older Backup Warning" else "Confirm Restore Backup"
                    )
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (conflict.isBackupOlderThanLocal) {
                        Text(
                            "Your current device data has newer study activity than this backup. " +
                                "Replacing local data will overwrite newer progress.",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Text(
                        "Current device: ${conflict.localDeckCount} deck(s), ${conflict.localCardCount} card(s), " +
                            "${conflict.localReviewCount} review(s)\n" +
                            "Last activity: ${if (conflict.localLatestActivityAt > 0L) formatTimestamp(conflict.localLatestActivityAt) else "None"}",
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (conflict.validatedSyncMeta != null) {
                        Text(
                            "Backup (${conflict.driveFile.name}): ${conflict.backupDeckCount} deck(s), " +
                                "${conflict.backupCardCount} card(s), ${conflict.backupReviewCount} review(s)\n" +
                                "Backup date: ${formatTimestamp(conflict.backupTimestampMs)}",
                            style = MaterialTheme.typography.bodySmall
                        )
                    } else {
                        Text(
                            "Backup (${conflict.driveFile.name})\nBackup date: ${formatTimestamp(conflict.backupTimestampMs)}",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = { onConfirmRestoreConflict(true) },
                    colors = if (conflict.isBackupOlderThanLocal) {
                        ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError
                        )
                    } else {
                        ButtonDefaults.buttonColors()
                    }
                ) {
                    Text("Restore & Replace")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (conflict.validatedSyncMeta != null) {
                        TextButton(onClick = { onConfirmRestoreConflict(false) }) {
                            Text("Merge")
                        }
                    }
                    TextButton(onClick = onCancelRestoreConflict) {
                        Text("Cancel")
                    }
                }
            }
        )
    }
}

private fun formatTimestamp(epochMs: Long): String {
    return DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(epochMs))
}

private fun formatSize(bytes: Long): String {
    return when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> "${bytes / 1024L} KB"
        else -> String.format("%.1f MB", bytes / (1024.0 * 1024.0))
    }
}


@Composable
private fun ThemeVisualPreviewCard(theme: RushAppTheme) {
    val previewScheme = remember(theme) { colorSchemeFor(theme) }
    val previewTokens = remember(theme) { previewTokensFor(theme) }
    val outerShape = RoundedCornerShape(18.dp)
    MaterialTheme(colorScheme = previewScheme) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(outerShape)
                .background(Brush.verticalGradient(previewTokens.backdropGradient))
                .border(1.dp, previewTokens.borderTop.copy(alpha = 0.7f), outerShape)
                .padding(14.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        RushBrandIcon(themeOverride = theme, size = 34.dp)
                        Column {
                            Text(
                                "RUSH • Study Preview",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = previewScheme.onBackground
                            )
                            Text(
                                if (theme.isGlossy) "Glossy surface & matching icon" else "Standard crisp finish",
                                style = MaterialTheme.typography.labelSmall,
                                color = previewScheme.onSurfaceVariant
                            )
                        }
                    }
                    Surface(
                        color = previewScheme.secondaryContainer,
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            "12 due",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = previewScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }

                LinearProgressIndicator(
                    progress = { 0.65f },
                    color = previewScheme.primary,
                    trackColor = previewScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp))
                )

                RushModernCard(
                    tokensOverride = previewTokens,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(14.dp)
                    ) {
                        Text(
                            "Sample Flashcard",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = previewScheme.onSurface
                        )
                        Text(
                            "Readable contrast across backgrounds, glass highlights, cards, and controls.",
                            style = MaterialTheme.typography.bodySmall,
                            color = previewScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Surface(
                                color = previewScheme.primary,
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text(
                                    "RECALL",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = previewScheme.onPrimary,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                            Surface(
                                color = previewScheme.primaryContainer,
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text(
                                    "CRAM",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = previewScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}


@Composable
private fun GuidesSectionCard(
    completedGuideIds: Set<String>,
    onStartGuide: (String) -> Unit,
    onResetGuideProgress: () -> Unit
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var showResetConfirm by remember { mutableStateOf(false) }
    val grouped = remember { GuideCatalog.groupedByCategory() }
    val totalCount = GuideCatalog.guides.size
    val completedCount = completedGuideIds.count { id -> GuideCatalog.findById(id) != null }

    RushModernCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        Icons.AutoMirrored.Rounded.HelpOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Column {
                        Text(
                            "Guidelines",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            if (completedCount > 0) {
                                "$completedCount / $totalCount completed • Interactive walkthroughs"
                            } else {
                                "Interactive step-by-step feature guides"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Icon(
                    if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (expanded) "Collapse" else "Expand",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (expanded) {
                HorizontalDivider()
                if (completedCount > 0) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Tap any guide to start or repeat it anytime.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = { showResetConfirm = true },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text("Reset Progress", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
                grouped.forEach { (category, items) ->
                    val catDone = items.count { it.id in completedGuideIds }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp, bottom = 2.dp)
                    ) {
                        Text(
                            text = category.displayName,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "$catDone / ${items.size}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items.forEach { guide ->
                            InteractiveGuideRow(
                                guide = guide,
                                isCompleted = guide.id in completedGuideIds,
                                onStart = { onStartGuide(guide.id) }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showResetConfirm) {
        RushDialog(
            onDismissRequest = { showResetConfirm = false },
            title = { Text("Reset Guide Progress?") },
            text = {
                Text("This clears all completion checkmarks in Settings → Guidelines. Your decks, cards, and study progress are not affected.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showResetConfirm = false
                        onResetGuideProgress()
                    }
                ) {
                    Text("Reset")
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun InteractiveGuideRow(
    guide: GuideDefinition,
    isCompleted: Boolean,
    onStart: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            width = 1.dp,
            color = if (isCompleted) {
                Color(0xFF16A34A).copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onStart)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.weight(1f)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = guide.title,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (isCompleted) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = "Completed",
                            tint = Color(0xFF16A34A),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
                Text(
                    text = guide.intro,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "${guide.steps.size} steps • ${guide.learns}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f)
                )
            }
            if (isCompleted) {
                OutlinedButton(
                    onClick = onStart,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.heightIn(min = 34.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Replay,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("Repeat", style = MaterialTheme.typography.labelMedium)
                }
            } else {
                FilledTonalButton(
                    onClick = onStart,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.heightIn(min = 34.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(Modifier.width(2.dp))
                    Text("Start", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
private fun SettingsExpandToggleButton(
    expanded: Boolean,
    collapsedLabel: String,
    expandedLabel: String = "Hide",
    onClick: () -> Unit
) {
    FilledTonalButton(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Text(
            text = if (expanded) expandedLabel else collapsedLabel,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.width(4.dp))
        Icon(
            imageVector = if (expanded) {
                Icons.Rounded.ExpandLess
            } else {
                Icons.Rounded.ExpandMore
            },
            contentDescription = if (expanded) expandedLabel else collapsedLabel,
            modifier = Modifier.size(18.dp)
        )
    }
}

