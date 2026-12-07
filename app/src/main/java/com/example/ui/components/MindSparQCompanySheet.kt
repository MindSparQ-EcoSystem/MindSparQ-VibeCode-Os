package com.example.ui.components

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.School
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R

data class MindSparQContactInfo(
    val address: String = "Butwal, Rupandehi, Nepal",
    val email: String = "info@mindsparq.com",
    val phone: String = "",
    val website: String = "https://mindsparq.com",
    val githubUrl: String = "https://github.com/roadofriot"
)

private object MindSparQContactStore {
    private const val PREF_NAME = "mindsparq_company_prefs"

    fun load(context: Context): MindSparQContactInfo {
        val sp = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        return MindSparQContactInfo(
            address = sp.getString("address", "Butwal, Rupandehi, Nepal") ?: "Butwal, Rupandehi, Nepal",
            email = sp.getString("email", "info@mindsparq.com") ?: "info@mindsparq.com",
            phone = sp.getString("phone", "") ?: "",
            website = sp.getString("website", "https://mindsparq.com") ?: "https://mindsparq.com",
            githubUrl = sp.getString("githubUrl", "https://github.com/roadofriot") ?: "https://github.com/roadofriot"
        )
    }

    fun save(context: Context, info: MindSparQContactInfo) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putString("address", info.address.trim())
            .putString("email", info.email.trim())
            .putString("phone", info.phone.trim())
            .putString("website", info.website.trim())
            .putString("githubUrl", info.githubUrl.trim())
            .apply()
    }
}

/**
 * Compact, high-craft MindSparQ Education and Technology showcase card with banner artwork.
 */
@Composable
fun MindSparQBrandCard(
    onOpenDetails: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenDetails)
            .testTag("mindsparq_brand_card")
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(132.dp)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_mindsparq_banner_1796576731138),
                    contentDescription = "MindSparQ Education and Technology",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)
                                ),
                                startY = 140f
                            )
                        )
                )
            }

            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "MindSparQ Education & Technology",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "AI Innovation • Mobile Engineering • Tech Education • Butwal, Nepal",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = "Contact",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * Full Company Profile & Interactive Contact Details Dialog for MindSparQ Education and Technology.
 */
@Composable
fun MindSparQCompanyDialog(
    onShowFeedback: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var contact by remember { mutableStateOf(MindSparQContactStore.load(context)) }
    var isEditing by remember { mutableStateOf(false) }

    var editAddress by remember(contact) { mutableStateOf(contact.address) }
    var editEmail by remember(contact) { mutableStateOf(contact.email) }
    var editPhone by remember(contact) { mutableStateOf(contact.phone) }
    var editWebsite by remember(contact) { mutableStateOf(contact.website) }
    var editGithub by remember(contact) { mutableStateOf(contact.githubUrl) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(22.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .heightIn(max = 660.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                // Hero Image Banner with Overlay Close & Edit Actions
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(176.dp)
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.img_mindsparq_banner_1796576731138),
                        contentDescription = "MindSparQ Education and Technology Banner",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        Color.Black.copy(alpha = 0.35f),
                                        Color.Transparent,
                                        MaterialTheme.colorScheme.surface
                                    )
                                )
                            )
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                            shape = RoundedCornerShape(9.dp),
                            modifier = Modifier.clickable { isEditing = !isEditing }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Edit,
                                    contentDescription = "Edit contact details",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = if (isEditing) "Cancel" else "Edit",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        Spacer(Modifier.width(6.dp))
                        Surface(
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                            shape = RoundedCornerShape(9.dp),
                            modifier = Modifier.clickable(onClick = onDismiss)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "Close MindSparQ profile",
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(6.dp).size(16.dp)
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Company Identity
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "MindSparQ Education and Technology",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "AI Innovation • Practical Tech Education • Mobile & Agentic Software",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    // Company Overview Box
                    Surface(
                        color = MaterialTheme.colorScheme.background,
                        shape = RoundedCornerShape(13.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "ABOUT THE COMPANY",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.secondary
                            )
                            Text(
                                text = "MindSparQ Education and Technology is a Nepal-based technology, AI research, and developer education initiative building localized intelligent software, multilingual coding tools (English & Nepali), and hands-on engineering training for the next generation of creators.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                PillarPill(icon = Icons.Filled.School, label = "Tech Education", modifier = Modifier.weight(1f))
                                PillarPill(icon = Icons.Filled.Code, label = "AI & Dev Tools", modifier = Modifier.weight(1f))
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    if (isEditing) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "UPDATE CONTACT DETAILS",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.primary
                            )
                            OutlinedTextField(
                                value = editAddress,
                                onValueChange = { editAddress = it },
                                label = { Text("Office Address") },
                                singleLine = true,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = editEmail,
                                onValueChange = { editEmail = it },
                                label = { Text("Contact Email") },
                                singleLine = true,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = editPhone,
                                onValueChange = { editPhone = it },
                                label = { Text("Phone / WhatsApp Number") },
                                placeholder = { Text("+977-98...") },
                                singleLine = true,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = editWebsite,
                                onValueChange = { editWebsite = it },
                                label = { Text("Website URL") },
                                singleLine = true,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = editGithub,
                                onValueChange = { editGithub = it },
                                label = { Text("GitHub / Portfolio URL") },
                                singleLine = true,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(
                                onClick = {
                                    val updated = MindSparQContactInfo(
                                        address = editAddress.ifBlank { "Butwal, Rupandehi, Nepal" },
                                        email = editEmail.ifBlank { "info@mindsparq.com" },
                                        phone = editPhone,
                                        website = editWebsite.ifBlank { "https://mindsparq.com" },
                                        githubUrl = editGithub.ifBlank { "https://github.com/roadofriot" }
                                    )
                                    MindSparQContactStore.save(context, updated)
                                    contact = updated
                                    isEditing = false
                                    onShowFeedback("Saved MindSparQ contact details")
                                },
                                shape = RoundedCornerShape(11.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Save Contact Details", fontWeight = FontWeight.Bold)
                            }
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "CONTACT DETAILS",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.primary
                            )

                            ContactDetailRow(
                                icon = Icons.Filled.LocationOn,
                                label = "Location",
                                value = contact.address,
                                onTap = {
                                    val geo = Uri.parse("geo:0,0?q=${Uri.encode(contact.address)}")
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, geo).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                    }
                                },
                                onCopy = {
                                    clipboard.setText(AnnotatedString(contact.address))
                                    onShowFeedback("Copied address")
                                }
                            )

                            ContactDetailRow(
                                icon = Icons.Filled.Email,
                                label = "Email",
                                value = contact.email,
                                onTap = {
                                    val mail = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:${contact.email}"))
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    runCatching { context.startActivity(mail) }
                                },
                                onCopy = {
                                    clipboard.setText(AnnotatedString(contact.email))
                                    onShowFeedback("Copied email")
                                }
                            )

                            ContactDetailRow(
                                icon = Icons.Filled.Call,
                                label = "Phone",
                                value = contact.phone.ifBlank { "Tap Edit to add phone number" },
                                onTap = {
                                    if (contact.phone.isBlank()) {
                                        isEditing = true
                                    } else {
                                        val dial = Intent(Intent.ACTION_DIAL, Uri.parse("tel:${contact.phone}"))
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        runCatching { context.startActivity(dial) }
                                    }
                                },
                                onCopy = {
                                    if (contact.phone.isNotBlank()) {
                                        clipboard.setText(AnnotatedString(contact.phone))
                                        onShowFeedback("Copied phone number")
                                    } else {
                                        isEditing = true
                                    }
                                }
                            )

                            ContactDetailRow(
                                icon = Icons.Filled.Language,
                                label = "Website",
                                value = contact.website,
                                onTap = {
                                    val url = if (contact.website.startsWith("http")) contact.website else "https://${contact.website}"
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                    }
                                },
                                onCopy = {
                                    clipboard.setText(AnnotatedString(contact.website))
                                    onShowFeedback("Copied website URL")
                                }
                            )

                            ContactDetailRow(
                                icon = Icons.Filled.Code,
                                label = "GitHub & Open Source",
                                value = contact.githubUrl,
                                onTap = {
                                    val url = if (contact.githubUrl.startsWith("http")) contact.githubUrl else "https://${contact.githubUrl}"
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                    }
                                },
                                onCopy = {
                                    clipboard.setText(AnnotatedString(contact.githubUrl))
                                    onShowFeedback("Copied GitHub URL")
                                }
                            )

                            Spacer(Modifier.height(4.dp))
                            OutlinedButton(
                                onClick = {
                                    val fullCard = buildString {
                                        appendLine("MindSparQ Education and Technology")
                                        appendLine("Location: ${contact.address}")
                                        appendLine("Email: ${contact.email}")
                                        if (contact.phone.isNotBlank()) appendLine("Phone: ${contact.phone}")
                                        appendLine("Website: ${contact.website}")
                                        appendLine("GitHub: ${contact.githubUrl}")
                                    }.trim()
                                    clipboard.setText(AnnotatedString(fullCard))
                                    onShowFeedback("Copied full MindSparQ contact card")
                                },
                                shape = RoundedCornerShape(11.dp),
                                contentPadding = PaddingValues(vertical = 10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Copy Company Contact Card", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PillarPill(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(8.dp),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(13.dp)
            )
            Spacer(Modifier.width(5.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ContactDetailRow(
    icon: ImageVector,
    label: String,
    value: String,
    onTap: () -> Unit,
    onCopy: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(11.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(11.dp))
            .clickable(onClick = onTap)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = value,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(
                onClick = onCopy,
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.ContentCopy,
                    contentDescription = "Copy $label",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(15.dp)
                )
            }
        }
    }
}
