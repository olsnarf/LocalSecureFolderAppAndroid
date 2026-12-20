package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Password
import androidx.compose.material.icons.rounded.ScreenshotMonitor
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.security.RemoveOriginalsMode
import com.example.data.security.VaultSecurityPrefs
import com.example.ui.theme.LocalVaultColors
import com.example.ui.theme.ThemeMode
import com.example.ui.util.formatBytes
import com.example.ui.viewmodel.StorageStats

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    prefs: VaultSecurityPrefs,
    storageStats: StorageStats,
    isBiometricAvailable: Boolean,
    onChangePin: () -> Unit,
    onToggleBiometric: (Boolean) -> Unit,
    onSelectAutoLockDelay: (Long) -> Unit,
    onToggleBlockScreenshots: (Boolean) -> Unit,
    onSelectRemoveOriginalsMode: (RemoveOriginalsMode) -> Unit,
    onRegenerateRecoveryCode: () -> Unit,
    onSelectGridColumns: (Int) -> Unit,
    onSelectThemeMode: (ThemeMode) -> Unit,
    onLockVaultNow: () -> Unit
) {
    var showAutoLockDialog by remember { mutableStateOf(false) }
    var showThemeDialog by remember { mutableStateOf(false) }
    var showRemoveOriginalsDialog by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Text(
                    text = stringResource(R.string.settings_title),
                    style = MaterialTheme.typography.headlineSmall
                )
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.background
            )
        )

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .testTag("settings_list"),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                StorageSummaryCard(stats = storageStats)
            }

            item {
                SectionLabel(stringResource(R.string.settings_section_access))
                SettingsGroupCard {
                    SettingsActionRow(
                        icon = Icons.Rounded.Password,
                        title = stringResource(R.string.settings_change_pin),
                        subtitle = "${prefs.pinLength}-digit salted PBKDF2 PIN",
                        testTag = "settings_change_pin",
                        onClick = onChangePin
                    )
                    GroupDivider()
                    SettingsSwitchRow(
                        icon = Icons.Rounded.Fingerprint,
                        title = stringResource(R.string.settings_biometric),
                        subtitle = if (isBiometricAvailable) stringResource(R.string.settings_biometric_sub)
                        else stringResource(R.string.settings_biometric_unavailable),
                        checked = prefs.biometricEnabled && isBiometricAvailable,
                        enabled = isBiometricAvailable,
                        testTag = "settings_biometric_switch",
                        onCheckedChange = onToggleBiometric
                    )
                    GroupDivider()
                    SettingsActionRow(
                        icon = Icons.Rounded.Timer,
                        title = stringResource(R.string.settings_autolock),
                        subtitle = autoLockLabel(prefs.autoLockDelayMs),
                        testTag = "settings_autolock_row",
                        onClick = { showAutoLockDialog = true }
                    )
                    GroupDivider()
                    SettingsSwitchRow(
                        icon = Icons.Rounded.ScreenshotMonitor,
                        title = stringResource(R.string.settings_screen_capture),
                        subtitle = stringResource(R.string.settings_screen_capture_sub),
                        checked = prefs.blockScreenshots,
                        enabled = true,
                        testTag = "settings_flag_secure_switch",
                        onCheckedChange = onToggleBlockScreenshots
                    )
                    GroupDivider()
                    SettingsActionRow(
                        icon = Icons.Rounded.DeleteSweep,
                        title = stringResource(R.string.settings_remove_originals),
                        subtitle = removeOriginalsModeLabel(prefs.removeOriginalsMode),
                        testTag = "settings_remove_originals_row",
                        onClick = { showRemoveOriginalsDialog = true }
                    )
                }
            }

            item {
                SectionLabel(stringResource(R.string.settings_section_recovery))
                SettingsGroupCard {
                    SettingsActionRow(
                        icon = Icons.Rounded.Key,
                        title = stringResource(R.string.settings_regen_recovery),
                        subtitle = stringResource(R.string.settings_regen_recovery_sub),
                        testTag = "settings_regen_recovery",
                        onClick = onRegenerateRecoveryCode
                    )
                }
            }

            item {
                SectionLabel(stringResource(R.string.settings_section_display))
                SettingsGroupCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.settings_grid_columns),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        SingleChoiceSegmentedButtonRow(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                        ) {
                            listOf(2, 3, 4).forEachIndexed { idx, cols ->
                                SegmentedButton(
                                    selected = prefs.gridColumns == cols,
                                    onClick = { onSelectGridColumns(cols) },
                                    shape = SegmentedButtonDefaults.itemShape(index = idx, count = 3),
                                    modifier = Modifier.testTag("grid_col_$cols")
                                ) {
                                    Text("$cols")
                                }
                            }
                        }
                    }
                    GroupDivider()
                    SettingsActionRow(
                        icon = Icons.Rounded.Palette,
                        title = stringResource(R.string.settings_theme),
                        subtitle = themeLabel(prefs.themeMode),
                        testTag = "settings_theme_row",
                        onClick = { showThemeDialog = true }
                    )
                }
            }

            item {
                SectionLabel(stringResource(R.string.settings_section_privacy))
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = LocalVaultColors.current.verifiedContainer,
                    border = BorderStroke(1.dp, LocalVaultColors.current.verified.copy(alpha = 0.25f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Shield,
                            contentDescription = null,
                            tint = LocalVaultColors.current.verified,
                            modifier = Modifier
                                .padding(top = 2.dp)
                                .size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = stringResource(R.string.settings_privacy_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            item {
                Spacer(modifier = Modifier.height(4.dp))
                Button(
                    onClick = onLockVaultNow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("settings_lock_now_button"),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                ) {
                    Icon(Icons.Rounded.Lock, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.settings_lock_vault_button),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }

    if (showAutoLockDialog) {
        val options = listOf(
            0L to stringResource(R.string.autolock_immediate),
            30_000L to stringResource(R.string.autolock_30s),
            60_000L to stringResource(R.string.autolock_1m),
            300_000L to stringResource(R.string.autolock_5m)
        )
        AlertDialog(
            onDismissRequest = { showAutoLockDialog = false },
            title = { Text(stringResource(R.string.settings_autolock)) },
            text = {
                Column {
                    options.forEach { (ms, label) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    onSelectAutoLockDelay(ms)
                                    showAutoLockDialog = false
                                }
                                .padding(vertical = 8.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = prefs.autoLockDelayMs == ms, onClick = null)
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(label, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAutoLockDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    if (showThemeDialog) {
        val options = listOf(
            ThemeMode.DARK to stringResource(R.string.theme_dark),
            ThemeMode.LIGHT to stringResource(R.string.theme_light),
            ThemeMode.SYSTEM to stringResource(R.string.theme_system)
        )
        AlertDialog(
            onDismissRequest = { showThemeDialog = false },
            title = { Text(stringResource(R.string.settings_theme)) },
            text = {
                Column {
                    options.forEach { (mode, label) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    onSelectThemeMode(mode)
                                    showThemeDialog = false
                                }
                                .padding(vertical = 8.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = prefs.themeMode == mode, onClick = null)
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(label, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showThemeDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    if (showRemoveOriginalsDialog) {
        val options = listOf(
            RemoveOriginalsMode.ASK to stringResource(R.string.remove_mode_ask),
            RemoveOriginalsMode.ALWAYS to stringResource(R.string.remove_mode_always),
            RemoveOriginalsMode.NEVER to stringResource(R.string.remove_mode_never)
        )
        AlertDialog(
            onDismissRequest = { showRemoveOriginalsDialog = false },
            title = { Text(stringResource(R.string.settings_remove_originals)) },
            text = {
                Column {
                    options.forEach { (mode, label) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    onSelectRemoveOriginalsMode(mode)
                                    showRemoveOriginalsDialog = false
                                }
                                .padding(vertical = 8.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = prefs.removeOriginalsMode == mode, onClick = null)
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(label, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showRemoveOriginalsDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
private fun StorageSummaryCard(stats: StorageStats) {
    val photoColor = MaterialTheme.colorScheme.primary
    val videoColor = LocalVaultColors.current.verified
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHigh

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = stringResource(R.string.settings_storage_title),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = formatBytes(stats.totalBytes),
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Text(
                        text = "${stats.totalCount} encrypted",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .clip(RoundedCornerShape(5.dp))
            ) {
                drawRoundRect(color = trackColor, cornerRadius = CornerRadius(size.height / 2f))
                if (stats.totalBytes > 0L) {
                    val photoFrac = (stats.photoBytes.toFloat() / stats.totalBytes.toFloat()).coerceIn(0f, 1f)
                    val videoFrac = (stats.videoBytes.toFloat() / stats.totalBytes.toFloat()).coerceIn(0f, 1f - photoFrac)
                    val photoW = size.width * photoFrac
                    val videoW = size.width * videoFrac
                    if (photoW > 0f) {
                        drawRect(color = photoColor, topLeft = Offset.Zero, size = Size(photoW, size.height))
                    }
                    if (videoW > 0f) {
                        drawRect(color = videoColor, topLeft = Offset(photoW, 0f), size = Size(videoW, size.height))
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                LegendChip(
                    color = photoColor,
                    label = "${stats.photoCount} Photos",
                    bytes = formatBytes(stats.photoBytes)
                )
                LegendChip(
                    color = videoColor,
                    label = "${stats.videoCount} Videos",
                    bytes = formatBytes(stats.videoBytes)
                )
            }
        }
    }
}

@Composable
private fun LegendChip(
    color: androidx.compose.ui.graphics.Color,
    label: String,
    bytes: String
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Surface(
            modifier = Modifier.size(10.dp),
            shape = CircleShape,
            color = color
        ) {}
        Spacer(modifier = Modifier.width(8.dp))
        Column {
            Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
            Text(bytes, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 6.dp, bottom = 6.dp)
    )
}

@Composable
private fun SettingsGroupCard(content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            content()
        }
    }
}

@Composable
private fun GroupDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 16.dp),
        color = MaterialTheme.colorScheme.outlineVariant
    )
}

@Composable
private fun SettingsActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    testTag: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier.size(36.dp),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp)
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun SettingsSwitchRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier.size(36.dp),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (enabled) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                modifier = Modifier.size(22.dp)
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                color = if (enabled) MaterialTheme.colorScheme.onSurface
                else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(modifier = Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled
        )
    }
}

@Composable
private fun autoLockLabel(delayMs: Long): String = when (delayMs) {
    0L -> stringResource(R.string.autolock_immediate)
    30_000L -> stringResource(R.string.autolock_30s)
    60_000L -> stringResource(R.string.autolock_1m)
    300_000L -> stringResource(R.string.autolock_5m)
    else -> stringResource(R.string.autolock_immediate)
}

@Composable
private fun themeLabel(mode: ThemeMode): String = when (mode) {
    ThemeMode.DARK -> stringResource(R.string.theme_dark)
    ThemeMode.LIGHT -> stringResource(R.string.theme_light)
    ThemeMode.SYSTEM -> stringResource(R.string.theme_system)
}

@Composable
private fun removeOriginalsModeLabel(mode: RemoveOriginalsMode): String = when (mode) {
    RemoveOriginalsMode.ASK -> stringResource(R.string.remove_mode_ask)
    RemoveOriginalsMode.ALWAYS -> stringResource(R.string.remove_mode_always)
    RemoveOriginalsMode.NEVER -> stringResource(R.string.remove_mode_never)
}
