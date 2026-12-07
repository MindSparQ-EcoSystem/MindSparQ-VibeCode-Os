package com.example.ui.screens

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.InstallMobile
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.data.ContextMemoryEngine
import com.example.model.DevProject
import com.example.model.ProjectFile
import com.example.model.UiState
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.viewmodel.ConsoleEntry
import com.example.viewmodel.StudioTransientUiState

private class PreviewConsoleBridge(
    private val onLog: (String, String) -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())

    @JavascriptInterface
    fun onConsole(level: String, message: String) {
        mainHandler.post {
            onLog(level, message)
        }
    }
}

@Composable
fun CodeIdeScreen(
    activeProject: DevProject?,
    filesState: UiState<List<ProjectFile>>,
    activeFile: ProjectFile?,
    ui: StudioTransientUiState,
    onSelectFile: (ProjectFile) -> Unit,
    onUpdateDraft: (String) -> Unit,
    onInsertSnippet: (String) -> Unit,
    onUndoDraft: () -> Unit,
    onSaveFile: () -> Unit,
    onCreateFile: (String) -> Unit,
    onDeleteFile: (ProjectFile) -> Unit,
    onTogglePreview: (Boolean) -> Unit,
    onRefreshPreview: () -> Unit,
    onConsoleLog: (String, String) -> Unit,
    onClearConsole: () -> Unit,
    onFixErrorWithGemini: (String) -> Unit,
    onAskAiEditFile: () -> Unit,
    onInstallApp: (DevProject) -> Unit,
    onOpenFolder: (DevProject) -> Unit,
    onExportProject: (DevProject) -> Unit,
    onGoToHub: () -> Unit
) {
    if (activeProject == null) {
        EmptyWorkspacePrompt(
            title = "No Active Workspace",
            subtitle = "Open or generate a mobile app in the Project Hub to edit code and run live previews on your phone.",
            actionLabel = "Go to Hub",
            onAction = onGoToHub
        )
        return
    }

    val files = (filesState as? UiState.Success)?.data.orEmpty()
    var showNewFileDialog by remember { mutableStateOf(false) }
    var showConsolePanel by remember { mutableStateOf(true) }

    // Combine saved files with active unsaved draft so live preview reflects edits immediately
    val previewFiles = remember(files, activeFile?.id, ui.editorDraft, ui.hasUnsavedChanges) {
        if (activeFile != null && ui.hasUnsavedChanges) {
            files.map { f -> if (f.id == activeFile.id) f.copy(content = ui.editorDraft) else f }
        } else {
            files
        }
    }
    val liveHtml = remember(activeProject.name, previewFiles, ui.previewRefreshNonce) {
        ContextMemoryEngine.buildLivePreviewHtml(activeProject.name, previewFiles)
    }

    Column(
        modifier = Modifier.fillMaxSize()
    ) {
        // IDE Top Bar
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Segmented Code / Live Preview Toggle
                    Surface(
                        color = MaterialTheme.colorScheme.background,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Row(modifier = Modifier.padding(3.dp)) {
                            ModeTogglePill(
                                label = "Code",
                                icon = Icons.Filled.Code,
                                selected = !ui.showLivePreview,
                                onClick = { onTogglePreview(false) },
                                modifier = Modifier.testTag("toggle_code_button")
                            )
                            ModeTogglePill(
                                label = "Live App",
                                icon = Icons.Filled.PhoneAndroid,
                                selected = ui.showLivePreview,
                                onClick = { onTogglePreview(true) },
                                modifier = Modifier.testTag("toggle_preview_button")
                            )
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (!ui.showLivePreview) {
                            IconButton(
                                onClick = onUndoDraft,
                                enabled = ui.editorUndoSnapshot != null
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Undo,
                                    contentDescription = "Undo edit",
                                    tint = if (ui.editorUndoSnapshot != null) {
                                        MaterialTheme.colorScheme.onSurface
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                                    }
                                )
                            }
                            IconButton(
                                onClick = onSaveFile,
                                enabled = activeFile != null,
                                modifier = Modifier.testTag("save_file_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Save,
                                    contentDescription = "Save file to cloud",
                                    tint = if (ui.hasUnsavedChanges) {
                                        MaterialTheme.colorScheme.tertiary
                                    } else {
                                        MaterialTheme.colorScheme.secondary
                                    }
                                )
                            }
                        } else {
                            IconButton(
                                onClick = { onInstallApp(activeProject) },
                                modifier = Modifier.testTag("ide_install_app_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.InstallMobile,
                                    contentDescription = "Install app to phone",
                                    tint = MaterialTheme.colorScheme.secondary
                                )
                            }
                            IconButton(
                                onClick = { onOpenFolder(activeProject) },
                                modifier = Modifier.testTag("ide_open_folder_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.FolderOpen,
                                    contentDescription = "Open local project folder",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                            IconButton(
                                onClick = { onExportProject(activeProject) },
                                modifier = Modifier.size(36.dp).testTag("ide_export_icon_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.IosShare,
                                    contentDescription = "Export project",
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            IconButton(
                                onClick = onRefreshPreview,
                                modifier = Modifier.testTag("refresh_preview_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Refresh,
                                    contentDescription = "Reload live preview",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        IconButton(
                            onClick = { showNewFileDialog = true },
                            modifier = Modifier.testTag("new_file_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Add,
                                contentDescription = "Create new file",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }

                // File Tabs Strip (ONLY shown in Code editor mode — never clutters Live App preview!)
                if (!ui.showLivePreview && files.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        files.forEach { file ->
                            val selected = file.id == activeFile?.id
                            Surface(
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant
                                },
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                                ),
                                modifier = Modifier.clickable { onSelectFile(file) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 5.dp, bottom = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = file.path.substringAfterLast('/'),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        }
                                    )
                                    if (selected && ui.hasUnsavedChanges) {
                                        Spacer(Modifier.width(4.dp))
                                        Text(
                                            text = "●",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.tertiary
                                        )
                                    }
                                    if (files.size > 1) {
                                        Icon(
                                            imageVector = Icons.Filled.Close,
                                            contentDescription = "Delete ${file.path}",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier
                                                .padding(start = 4.dp)
                                                .size(16.dp)
                                                .clickable { onDeleteFile(file) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }

        // Main Workspace Area: Code Editor OR Live Mobile Preview
        if (filesState is UiState.Loading) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            }
        } else if (ui.showLivePreview) {
            // Live Sandboxed Mobile App Preview + Live JS Console
            Column(modifier = Modifier.weight(1f).fillMaxWidth()) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    LiveAppWebView(
                        htmlContent = liveHtml,
                        refreshNonce = ui.previewRefreshNonce,
                        onConsoleLog = onConsoleLog
                    )
                }

                // Live Console Strip — ONLY shown when actual runtime logs or errors exist (zero idle black bar!)
                if (ui.consoleLogs.isNotEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showConsolePanel = !showConsolePanel }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Filled.BugReport,
                                    contentDescription = "Live Console",
                                    tint = if (ui.consoleLogs.any { it.level == "ERROR" }) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.secondary
                                    },
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "Live Console (${ui.consoleLogs.size})",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                val latestError = ui.consoleLogs.lastOrNull { it.level == "ERROR" }
                                if (latestError != null) {
                                    TextButton(
                                        onClick = { onFixErrorWithGemini(latestError.message) },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.AutoFixHigh,
                                            contentDescription = null,
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text("Fix with Gemini", style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                                if (ui.consoleLogs.isNotEmpty()) {
                                    IconButton(
                                        onClick = onClearConsole,
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.DeleteSweep,
                                            contentDescription = "Clear console",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }

                        if (showConsolePanel && ui.consoleLogs.isNotEmpty()) {
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 120.dp)
                                    .background(MaterialTheme.colorScheme.background)
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                items(ui.consoleLogs) { entry ->
                                    ConsoleLogRow(entry = entry)
                                }
                            }
                        }
                    }
                }
                }
            }
        } else {
            // Mobile JetBrains Mono Code Editor
            Column(modifier = Modifier.weight(1f).fillMaxWidth()) {
                if (activeFile != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                            .padding(horizontal = 12.dp, vertical = 5.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${activeFile.path} (${activeFile.language})",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "~${ContextMemoryEngine.estimateTokens(ui.editorDraft)} tok",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    val verticalScroll = rememberScrollState()
                    val lineCount = remember(ui.editorDraft) {
                        ui.editorDraft.lines().size.coerceAtLeast(1)
                    }

                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.background)
                            .verticalScroll(verticalScroll)
                            .padding(vertical = 10.dp)
                    ) {
                        // Line number gutter
                        Column(
                            modifier = Modifier
                                .padding(start = 10.dp, end = 10.dp),
                            horizontalAlignment = Alignment.End
                        ) {
                            for (i in 1..lineCount) {
                                Text(
                                    text = i.toString(),
                                    style = TextStyle(
                                        fontFamily = JetBrainsMonoFontFamily,
                                        fontSize = 13.sp,
                                        lineHeight = 20.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                                    )
                                )
                            }
                        }

                        // Editable monospace code buffer
                        BasicTextField(
                            value = ui.editorDraft,
                            onValueChange = onUpdateDraft,
                            textStyle = TextStyle(
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 13.sp,
                                lineHeight = 20.sp,
                                color = MaterialTheme.colorScheme.onBackground
                            ),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .padding(end = 12.dp)
                                .testTag("code_editor_input")
                        )
                    }

                    // Mobile Coding Accessory Bar
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val keys = listOf("  ", "{ }", "( )", "[ ]", "=>", "< />", "val ", "fun ", "const ")
                            keys.forEach { snippet ->
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.clickable { onInsertSnippet(snippet) }
                                ) {
                                    Text(
                                        text = if (snippet == "  ") "TAB" else snippet.trim(),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                                    )
                                }
                            }
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer,
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .clickable { onAskAiEditFile() }
                                    .testTag("ai_edit_file_button")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.AutoFixHigh,
                                        contentDescription = "Ask Gemini to edit this file",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = "AI Edit",
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                } else {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = "Tap + to add your first code file",
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }

    if (showNewFileDialog) {
        var newPath by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNewFileDialog = false },
            title = { Text("Create Workspace File") },
            text = {
                OutlinedTextField(
                    value = newPath,
                    onValueChange = { newPath = it },
                    label = { Text("File path (e.g. components/Card.js)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (newPath.isNotBlank()) {
                            onCreateFile(newPath.trim())
                            showNewFileDialog = false
                        }
                    }
                ) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showNewFileDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun ModeTogglePill(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(9.dp),
        modifier = modifier.clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(5.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun LiveAppWebView(
    htmlContent: String,
    refreshNonce: Int,
    onConsoleLog: (String, String) -> Unit
) {
    val bridge = remember(onConsoleLog) { PreviewConsoleBridge(onConsoleLog) }
    val lastRenderedKey = remember { mutableStateOf("") }

    AndroidView(
        factory = { context ->
            WebView(context).apply {
                setBackgroundColor(android.graphics.Color.parseColor("#0E1626"))
                isVerticalScrollBarEnabled = false
                isHorizontalScrollBarEnabled = false
                overScrollMode = WebView.OVER_SCROLL_NEVER
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.useWideViewPort = true
                settings.loadWithOverviewMode = true
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                webViewClient = WebViewClient()
                webChromeClient = WebChromeClient()
                addJavascriptInterface(bridge, "VibeBridge")
            }
        },
        update = { webView ->
            val renderKey = "${refreshNonce}_${htmlContent.hashCode()}"
            if (lastRenderedKey.value != renderKey) {
                lastRenderedKey.value = renderKey
                webView.loadDataWithBaseURL(
                    "https://vibecode.local/",
                    htmlContent,
                    "text/html",
                    "UTF-8",
                    null
                )
            }
        },
        modifier = Modifier
            .fillMaxSize()
            .testTag("live_preview_webview")
    )
}

@Composable
private fun ConsoleLogRow(entry: ConsoleEntry) {
    val badgeColor = when (entry.level) {
        "ERROR" -> MaterialTheme.colorScheme.error
        "WARN" -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.secondary
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = "[${entry.level}] ",
            style = MaterialTheme.typography.labelSmall,
            color = badgeColor
        )
        Text(
            text = entry.message,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

/**
 * Full-screen standalone runner launched when a user taps a Home-Screen-installed
 * VibeCode app shortcut on their phone.
 */
@Composable
fun StandaloneAppRunnerScreen(
    project: DevProject?,
    filesState: UiState<List<ProjectFile>>,
    refreshNonce: Int,
    onRefresh: () -> Unit,
    onOpenInStudio: () -> Unit
) {
    val files = (filesState as? UiState.Success)?.data.orEmpty()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = project?.name ?: "Loading App...",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onRefresh, modifier = Modifier.size(34.dp)) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = "Reload app",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    TextButton(onClick = onOpenInStudio) {
                        Text("Studio", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (project == null || filesState is UiState.Loading) {
                CircularProgressIndicator(
                    modifier = Modifier.align(Alignment.Center),
                    color = MaterialTheme.colorScheme.primary
                )
            } else {
                val html = remember(project.name, files, refreshNonce) {
                    ContextMemoryEngine.buildLivePreviewHtml(project.name, files)
                }
                LiveAppWebView(
                    htmlContent = html,
                    refreshNonce = refreshNonce,
                    onConsoleLog = { _, _ -> }
                )
            }
        }
    }
}
