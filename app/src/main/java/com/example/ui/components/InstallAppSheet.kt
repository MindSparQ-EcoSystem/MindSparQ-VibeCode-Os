package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.InstallMobile
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.RocketLaunch
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.model.DevProject
import com.example.storage.LocalProjectLocation
import com.example.ui.theme.JetBrainsMonoFontFamily

@Composable
fun InstallAppDialog(
    project: DevProject,
    location: LocalProjectLocation,
    onInstallToHomeScreen: () -> Unit,
    onOpenDeviceFolder: () -> Unit,
    onOpenInBrowser: () -> Unit,
    onExportZip: () -> Unit,
    onBuildApkInActions: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(22.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier.fillMaxWidth(0.93f)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Install & Open '${project.name}'",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Device Folder: ${location.publicDocumentsPath}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Filled.Close, contentDescription = "Close Install Dialog")
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                InstallActionTile(
                    icon = Icons.Filled.InstallMobile,
                    title = "Install to Phone Home Screen",
                    subtitle = "Adds a real launcher icon on your phone that launches this app fullscreen.",
                    highlight = true,
                    onClick = {
                        onInstallToHomeScreen()
                        onDismiss()
                    },
                    modifier = Modifier.testTag("install_homescreen_tile")
                )

                InstallActionTile(
                    icon = Icons.Filled.FolderOpen,
                    title = "Open Project Folder on Device",
                    subtitle = "Syncs all source files to ${location.publicDocumentsPath} & opens Files.",
                    highlight = false,
                    onClick = {
                        onOpenDeviceFolder()
                        onDismiss()
                    },
                    modifier = Modifier.testTag("open_device_folder_tile")
                )

                InstallActionTile(
                    icon = Icons.Filled.OpenInBrowser,
                    title = "Run Standalone App in Browser",
                    subtitle = "Opens standalone-app.html in Chrome/Browser for PWA testing or sharing.",
                    highlight = false,
                    onClick = {
                        onOpenInBrowser()
                        onDismiss()
                    },
                    modifier = Modifier.testTag("open_browser_tile")
                )

                InstallActionTile(
                    icon = Icons.Filled.FolderZip,
                    title = "Export Complete Project (.ZIP)",
                    subtitle = "Export HTML, CSS, JS, Compose Kotlin & CI files for Mobile or Desktop IDE.",
                    highlight = false,
                    onClick = {
                        onExportZip()
                        onDismiss()
                    },
                    modifier = Modifier.testTag("export_zip_tile")
                )

                InstallActionTile(
                    icon = Icons.Filled.RocketLaunch,
                    title = "Build Native Android APK (GitHub CI)",
                    subtitle = if (project.hasGithubLink) {
                        "Repo: ${project.githubOwner}/${project.githubRepo} — trigger & download APK."
                    } else {
                        "Connect GitHub in Actions tab to compile & download a signed .apk."
                    },
                    highlight = false,
                    onClick = {
                        onBuildApkInActions()
                        onDismiss()
                    },
                    modifier = Modifier.testTag("build_apk_actions_tile")
                )
            }
        }
    }
}

@Composable
private fun InstallActionTile(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    highlight: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = if (highlight) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f) else MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(13.dp),
        border = BorderStroke(
            1.dp,
            if (highlight) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = title,
                tint = if (highlight) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
                modifier = Modifier.size(22.dp)
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
