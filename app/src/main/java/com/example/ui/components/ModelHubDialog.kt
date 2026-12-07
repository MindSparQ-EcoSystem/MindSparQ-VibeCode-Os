package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.ai.LocalAiProviderConfig
import com.example.model.AiModelCatalogItem
import com.example.model.AiProviderType
import com.example.model.ProviderStatus
import com.example.model.ValidationState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class ModelHubTab(val label: String) {
    KEYS("API Keys"),
    ALL("All Models"),
    GEMINI("Gemini"),
    OPENROUTER("OpenRouter"),
    OPENCODE("OpenCode")
}

private fun formatSyncTime(epochMs: Long): String {
    if (epochMs <= 0L) return "Auto-syncs daily"
    val fmt = SimpleDateFormat("MMM d, HH:mm", Locale.US)
    return "Synced ${fmt.format(Date(epochMs))}"
}

@Composable
fun ModelHubDialog(
    selectedModelId: String,
    modelCatalog: List<AiModelCatalogItem>,
    isSyncingOpenRouter: Boolean,
    isSyncingOpenCode: Boolean,
    providerConfig: LocalAiProviderConfig,
    geminiKeyStatus: ProviderStatus,
    openRouterKeyStatus: ProviderStatus,
    openCodeStatus: ProviderStatus,
    initialTab: ModelHubTab = ModelHubTab.KEYS,
    onSelectModelId: (String) -> Unit,
    onSyncOpenRouterModels: () -> Unit,
    onSyncOpenCodeModels: () -> Unit,
    onToggleAutoFailover: (Boolean) -> Unit,
    onSaveValidateGeminiKey: (String) -> Unit,
    onSaveValidateOpenRouterKey: (String) -> Unit,
    onSaveValidateOpenCode: (String, String, String) -> Unit,
    onDismiss: () -> Unit
) {
    var activeTab by remember(initialTab) { mutableStateOf(initialTab) }
    var searchQuery by remember { mutableStateOf("") }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(22.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .heightIn(max = 650.dp)
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(
                            imageVector = Icons.Filled.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(19.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Column {
                            Text(
                                text = "AI Model Hub (${modelCatalog.size} Models)",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = if (providerConfig.autoFailoverEnabled) {
                                    "Daily Free Auto-Sync • Auto-Failover ON"
                                } else {
                                    "Daily Free Auto-Sync • Manual Mode"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Filled.Close, contentDescription = "Close Model Hub")
                    }
                }

                Spacer(Modifier.height(8.dp))

                // Compact Provider Tabs
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ModelHubTab.entries.forEach { tab ->
                        val selected = activeTab == tab
                        val count = when (tab) {
                            ModelHubTab.ALL -> modelCatalog.size
                            ModelHubTab.GEMINI -> modelCatalog.count {
                                it.provider == AiProviderType.FIREBASE_GEMINI || it.provider == AiProviderType.GEMINI_API_KEY
                            }
                            ModelHubTab.OPENROUTER -> modelCatalog.count { it.provider == AiProviderType.OPENROUTER }
                            ModelHubTab.OPENCODE -> modelCatalog.count { it.provider == AiProviderType.OPENCODE }
                            ModelHubTab.KEYS -> null
                        }
                        Surface(
                            color = if (selected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            },
                            shape = RoundedCornerShape(9.dp),
                            modifier = Modifier
                                .clickable { activeTab = tab }
                                .testTag("model_hub_tab_${tab.name.lowercase()}")
                        ) {
                            Text(
                                text = if (count != null) "${tab.label} ($count)" else tab.label,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = if (selected) {
                                    MaterialTheme.colorScheme.onPrimary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Spacer(Modifier.height(8.dp))

                // Optional Search Filter for Model Lists
                if (activeTab != ModelHubTab.KEYS) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("Search ${modelCatalog.size} latest models (Gemini, Qwen, DeepSeek, Llama, OpenCode)...", style = MaterialTheme.typography.labelSmall) },
                        leadingIcon = {
                            Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                }

                val q = searchQuery.trim().lowercase()
                fun List<AiModelCatalogItem>.filterByQuery(): List<AiModelCatalogItem> =
                    if (q.isBlank()) this else filter {
                        it.displayName.lowercase().contains(q) ||
                            it.id.lowercase().contains(q) ||
                            it.badge.lowercase().contains(q) ||
                            it.provider.label.lowercase().contains(q)
                    }

                when (activeTab) {
                    ModelHubTab.ALL -> {
                        val allModels = modelCatalog.filterByQuery()
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Latest Gemini + Daily Free OSS (${allModels.size})",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedButton(
                                onClick = {
                                    onSyncOpenRouterModels()
                                    onSyncOpenCodeModels()
                                },
                                enabled = !isSyncingOpenRouter && !isSyncingOpenCode,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.height(30.dp).testTag("sync_all_daily_button")
                            ) {
                                if (isSyncingOpenRouter || isSyncingOpenCode) {
                                    CircularProgressIndicator(modifier = Modifier.size(12.dp), strokeWidth = 2.dp)
                                } else {
                                    Icon(Icons.Filled.Refresh, contentDescription = "Sync daily", modifier = Modifier.size(14.dp))
                                }
                                Spacer(Modifier.width(4.dp))
                                Text("Sync Daily", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        LazyColumn(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            items(allModels, key = { it.id }) { item ->
                                ModelOptionRow(
                                    item = item,
                                    selected = item.id == selectedModelId,
                                    onSelect = {
                                        onSelectModelId(item.id)
                                        onDismiss()
                                    }
                                )
                            }
                        }
                    }

                    ModelHubTab.GEMINI -> {
                        val geminiModels = modelCatalog.filter {
                            it.provider == AiProviderType.FIREBASE_GEMINI || it.provider == AiProviderType.GEMINI_API_KEY
                        }.filterByQuery()
                        Text(
                            text = "Latest Gemini 4 & 3.x models work keyless via Built-in Cloud; Gemini 2.5 Pro/Flash use your validated API key in 'API Keys'.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(6.dp))
                        LazyColumn(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            items(geminiModels, key = { it.id }) { item ->
                                ModelOptionRow(
                                    item = item,
                                    selected = item.id == selectedModelId,
                                    onSelect = {
                                        onSelectModelId(item.id)
                                        onDismiss()
                                    }
                                )
                            }
                        }
                    }

                    ModelHubTab.OPENROUTER -> {
                        val orModels = modelCatalog.filter { it.provider == AiProviderType.OPENROUTER }.filterByQuery()
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "OpenRouter Free OSS (${orModels.size}) • ${formatSyncTime(providerConfig.openRouterLastSyncedMs)}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = if (providerConfig.openRouterApiKey.isBlank()) {
                                        "Validate & Save your OpenRouter key in 'API Keys' to run directly."
                                    } else {
                                        "OpenRouter API Key Validated ✓"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (providerConfig.openRouterApiKey.isBlank()) {
                                        MaterialTheme.colorScheme.tertiary
                                    } else {
                                        MaterialTheme.colorScheme.secondary
                                    }
                                )
                            }
                            OutlinedButton(
                                onClick = onSyncOpenRouterModels,
                                enabled = !isSyncingOpenRouter,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.height(30.dp).testTag("sync_openrouter_button")
                            ) {
                                if (isSyncingOpenRouter) {
                                    CircularProgressIndicator(modifier = Modifier.size(12.dp), strokeWidth = 2.dp)
                                } else {
                                    Icon(Icons.Filled.Refresh, contentDescription = "Sync daily models", modifier = Modifier.size(14.dp))
                                }
                                Spacer(Modifier.width(4.dp))
                                Text("Sync", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        LazyColumn(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            items(orModels, key = { it.id }) { item ->
                                ModelOptionRow(
                                    item = item,
                                    selected = item.id == selectedModelId,
                                    onSelect = {
                                        onSelectModelId(item.id)
                                        onDismiss()
                                    }
                                )
                            }
                        }
                    }

                    ModelHubTab.OPENCODE -> {
                        val openCodeModels = modelCatalog.filter { it.provider == AiProviderType.OPENCODE }.filterByQuery()
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "OpenCode Daily Free OSS (${openCodeModels.size})",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = formatSyncTime(providerConfig.openCodeLastSyncedMs),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                            }
                            OutlinedButton(
                                onClick = onSyncOpenCodeModels,
                                enabled = !isSyncingOpenCode,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.height(30.dp).testTag("sync_opencode_button")
                            ) {
                                if (isSyncingOpenCode) {
                                    CircularProgressIndicator(modifier = Modifier.size(12.dp), strokeWidth = 2.dp)
                                } else {
                                    Icon(Icons.Filled.Refresh, contentDescription = "Sync OpenCode daily", modifier = Modifier.size(14.dp))
                                }
                                Spacer(Modifier.width(4.dp))
                                Text("Sync", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        LazyColumn(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            items(openCodeModels, key = { it.id }) { item ->
                                ModelOptionRow(
                                    item = item,
                                    selected = item.id == selectedModelId,
                                    onSelect = {
                                        onSelectModelId(item.id)
                                        onDismiss()
                                    }
                                )
                            }
                        }
                    }

                    ModelHubTab.KEYS -> {
                        var geminiInput by remember(providerConfig.geminiApiKey) {
                            mutableStateOf(providerConfig.geminiApiKey)
                        }
                        var orInput by remember(providerConfig.openRouterApiKey) {
                            mutableStateOf(providerConfig.openRouterApiKey)
                        }
                        var ocUrlInput by remember(providerConfig.openCodeBaseUrl) {
                            mutableStateOf(providerConfig.openCodeBaseUrl)
                        }
                        var ocModelInput by remember(providerConfig.openCodeModelId) {
                            mutableStateOf(providerConfig.openCodeModelId)
                        }
                        var ocKeyInput by remember(providerConfig.openCodeApiKey) {
                            mutableStateOf(providerConfig.openCodeApiKey)
                        }

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            // Auto-Failover Switch Card
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.SwapHoriz,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.secondary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Column {
                                            Text(
                                                text = "Auto-Failover Switch",
                                                style = MaterialTheme.typography.titleSmall
                                            )
                                            Text(
                                                text = "Auto-switches to next healthy model if quota is exhausted or an error occurs.",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    Switch(
                                        checked = providerConfig.autoFailoverEnabled,
                                        onCheckedChange = onToggleAutoFailover,
                                        modifier = Modifier.testTag("auto_failover_switch")
                                    )
                                }
                            }

                            // 1. Gemini API Key — Strict Validate & Save
                            KeyEntrySection(
                                title = "Google Gemini API Key",
                                subtitle = "Verified live against Google AI before saving. Built-in Gemini Cloud works without any key.",
                                value = geminiInput,
                                onValueChange = { geminiInput = it },
                                placeholder = "AIzaSy...",
                                hasSavedKey = providerConfig.geminiApiKey.isNotBlank(),
                                status = geminiKeyStatus,
                                onValidateSave = { onSaveValidateGeminiKey(geminiInput) },
                                onClear = {
                                    geminiInput = ""
                                    onSaveValidateGeminiKey("")
                                },
                                testTagPrefix = "gemini_key"
                            )

                            // 2. OpenRouter API Key — Strict Validate & Save
                            KeyEntrySection(
                                title = "OpenRouter API Key (Daily Free OSS)",
                                subtitle = "Verified live against openrouter.ai before saving & immediately refreshes daily free models.",
                                value = orInput,
                                onValueChange = { orInput = it },
                                placeholder = "sk-or-v1-...",
                                hasSavedKey = providerConfig.openRouterApiKey.isNotBlank(),
                                status = openRouterKeyStatus,
                                onValidateSave = { onSaveValidateOpenRouterKey(orInput) },
                                onClear = {
                                    orInput = ""
                                    onSaveValidateOpenRouterKey("")
                                },
                                testTagPrefix = "openrouter_key"
                            )

                            // 3. OpenCode / Custom OSS Endpoint — Strict Validate & Save
                            Surface(
                                color = MaterialTheme.colorScheme.background,
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            imageVector = Icons.Filled.Key,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = "OpenCode Zen / Custom OSS Endpoint",
                                            style = MaterialTheme.typography.titleSmall
                                        )
                                    }
                                    Text(
                                        text = "Live endpoint check validates connectivity & syncs daily free OpenCode models before saving.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    OutlinedTextField(
                                        value = ocUrlInput,
                                        onValueChange = { ocUrlInput = it },
                                        label = { Text("Base URL") },
                                        singleLine = true,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    OutlinedTextField(
                                        value = ocModelInput,
                                        onValueChange = { ocModelInput = it },
                                        label = { Text("Default Model ID") },
                                        singleLine = true,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    OutlinedTextField(
                                        value = ocKeyInput,
                                        onValueChange = { ocKeyInput = it },
                                        label = { Text("API Key (optional for free tier)") },
                                        visualTransformation = PasswordVisualTransformation(),
                                        singleLine = true,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    ProviderStatusLine(openCodeStatus)
                                    Button(
                                        onClick = { onSaveValidateOpenCode(ocUrlInput, ocKeyInput, ocModelInput) },
                                        enabled = openCodeStatus.state != ValidationState.VALIDATING && ocUrlInput.isNotBlank(),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("opencode_validate_save_button")
                                    ) {
                                        if (openCodeStatus.state == ValidationState.VALIDATING) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(15.dp),
                                                color = MaterialTheme.colorScheme.onPrimary,
                                                strokeWidth = 2.dp
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            Text("Validating Endpoint...")
                                        } else {
                                            Icon(Icons.Filled.VerifiedUser, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Validate & Save", fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }

                            Text(
                                text = "Keys are validated via live HTTPS check before saving locally on-device and are never uploaded to Firestore.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ModelOptionRow(
    item: AiModelCatalogItem,
    selected: Boolean,
    onSelect: () -> Unit
) {
    Surface(
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        } else {
            MaterialTheme.colorScheme.background
        },
        shape = RoundedCornerShape(11.dp),
        border = BorderStroke(
            1.dp,
            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(11.dp))
            .clickable(onClick = onSelect)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RadioButton(selected = selected, onClick = onSelect)
            Spacer(Modifier.width(4.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        text = item.displayName,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = RoundedCornerShape(5.dp)
                    ) {
                        Text(
                            text = item.badge,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                }
                Text(
                    text = item.description,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun KeyEntrySection(
    title: String,
    subtitle: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    hasSavedKey: Boolean,
    status: ProviderStatus,
    onValidateSave: () -> Unit,
    onClear: () -> Unit,
    testTagPrefix: String
) {
    Surface(
        color = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(
            1.dp,
            if (hasSavedKey || status.state == ValidationState.VALID) {
                MaterialTheme.colorScheme.secondary.copy(alpha = 0.55f)
            } else {
                MaterialTheme.colorScheme.outlineVariant
            }
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Filled.Key,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(text = title, style = MaterialTheme.typography.titleSmall)
                }
                if (hasSavedKey) {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = "SAVED ✓",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedTextField(
                value = value,
                onValueChange = onValueChange,
                placeholder = { Text(placeholder) },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("${testTagPrefix}_input")
            )
            ProviderStatusLine(status)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onValidateSave,
                    enabled = status.state != ValidationState.VALIDATING && value.isNotBlank(),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("${testTagPrefix}_validate_button")
                ) {
                    if (status.state == ValidationState.VALIDATING) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(15.dp),
                            color = MaterialTheme.colorScheme.onPrimary,
                            strokeWidth = 2.dp
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Validating...")
                    } else {
                        Icon(Icons.Filled.VerifiedUser, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Validate & Save", fontWeight = FontWeight.Bold)
                    }
                }
                if (hasSavedKey) {
                    OutlinedButton(
                        onClick = onClear,
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        Text("Remove", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}

@Composable
private fun ProviderStatusLine(status: ProviderStatus) {
    if (status.message.isBlank()) return
    val (color, icon) = when (status.state) {
        ValidationState.VALID -> MaterialTheme.colorScheme.secondary to Icons.Filled.CheckCircle
        ValidationState.INVALID -> MaterialTheme.colorScheme.error to Icons.Filled.ErrorOutline
        ValidationState.VALIDATING -> MaterialTheme.colorScheme.primary to null
        ValidationState.IDLE -> MaterialTheme.colorScheme.onSurfaceVariant to null
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(5.dp))
        }
        Text(text = status.message, style = MaterialTheme.typography.labelSmall, color = color)
    }
}
