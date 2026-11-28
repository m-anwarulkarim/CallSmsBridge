package com.bridge.callcontrol.ui.components

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.bridge.callcontrol.model.WebsiteProfile
import com.bridge.callcontrol.security.CryptoKeyManager
import com.bridge.callcontrol.ui.theme.*

@Composable
fun WebsiteSetupDialog(
    allProfiles: List<WebsiteProfile>,
    existingProfile: WebsiteProfile?,
    onDismiss: () -> Unit,
    onSelectExistingProfile: (String) -> Unit,
    onSaveAndConnect: (existingId: String?, label: String, websiteUrl: String, apiKey: String, apiSecret: String) -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    var editingId by remember { mutableStateOf(existingProfile?.id) }
    var labelInput by remember { mutableStateOf(existingProfile?.label ?: "") }
    var urlInput by remember { mutableStateOf(existingProfile?.websiteUrl ?: "") }
    var apiKey by remember { mutableStateOf(existingProfile?.apiKey ?: CryptoKeyManager.generateApiKey()) }
    var apiSecret by remember { mutableStateOf(existingProfile?.apiSecret ?: CryptoKeyManager.generateApiSecret()) }
    var errorText by remember { mutableStateOf<String?>(null) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = CardDark,
            border = BorderStroke(1.dp, BorderGlass),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Key,
                            contentDescription = null,
                            tint = EmeraldGlow,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (editingId != null) "Website Bridge Setup" else "Add Main Website",
                            color = TextPrimary,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close", tint = TextSecondary)
                    }
                }

                if (allProfiles.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Saved Websites (Tap to Switch or Add New)",
                            color = TextSecondary,
                            fontSize = 11.sp
                        )
                        LazyRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(allProfiles, key = { it.id }) { item ->
                                val isCurrent = item.id == existingProfile?.id && editingId != null
                                FilterChip(
                                    selected = isCurrent,
                                    onClick = { onSelectExistingProfile(item.id) },
                                    label = {
                                        Text(
                                            text = item.label,
                                            fontSize = 11.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = EmeraldGlow.copy(alpha = 0.2f),
                                        selectedLabelColor = EmeraldBright
                                    )
                                )
                            }
                            item {
                                FilterChip(
                                    selected = editingId == null,
                                    onClick = {
                                        editingId = null
                                        labelInput = ""
                                        urlInput = ""
                                        apiKey = CryptoKeyManager.generateApiKey()
                                        apiSecret = CryptoKeyManager.generateApiSecret()
                                        errorText = null
                                    },
                                    label = { Text("+ New", fontSize = 11.sp) }
                                )
                            }
                        }
                    }
                }

                Text(
                    text = "Enter your main website URL. Copy the generated API Key & Secret below into your website's admin panel.",
                    color = TextSecondary,
                    fontSize = 12.sp,
                    lineHeight = 16.sp
                )

                OutlinedTextField(
                    value = urlInput,
                    onValueChange = {
                        urlInput = it
                        errorText = null
                    },
                    label = { Text("Main Website URL", fontSize = 12.sp) },
                    placeholder = { Text("https://yourwebsite.com", color = TextSecondary.copy(alpha = 0.5f)) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = EmeraldGlow,
                        unfocusedBorderColor = BorderSubtle,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    )
                )

                OutlinedTextField(
                    value = labelInput,
                    onValueChange = { labelInput = it },
                    label = { Text("Site Label (Optional)", fontSize = 12.sp) },
                    placeholder = { Text("Main Store", color = TextSecondary.copy(alpha = 0.5f)) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = EmeraldGlow,
                        unfocusedBorderColor = BorderSubtle,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    )
                )

                CredentialCopyCard(
                    title = "Generated API Key",
                    value = apiKey,
                    onCopy = {
                        clipboard.setText(AnnotatedString(apiKey))
                        Toast.makeText(context, "API Key copied", Toast.LENGTH_SHORT).show()
                    }
                )

                CredentialCopyCard(
                    title = "Generated API Secret",
                    value = apiSecret,
                    onCopy = {
                        clipboard.setText(AnnotatedString(apiSecret))
                        Toast.makeText(context, "API Secret copied", Toast.LENGTH_SHORT).show()
                    }
                )

                TextButton(
                    onClick = {
                        apiKey = CryptoKeyManager.generateApiKey()
                        apiSecret = CryptoKeyManager.generateApiSecret()
                        Toast.makeText(context, "New Key & Secret generated", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.align(Alignment.End)
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, tint = CyanAccent, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Regenerate Key & Secret", color = CyanAccent, fontSize = 12.sp)
                }

                if (errorText != null) {
                    Text(text = errorText!!, color = RedOffline, fontSize = 12.sp)
                }

                Button(
                    onClick = {
                        val trimmedUrl = urlInput.trim()
                        if (trimmedUrl.isEmpty()) {
                            errorText = "Please enter your main website URL"
                            return@Button
                        }
                        onSaveAndConnect(editingId, labelInput.trim(), trimmedUrl, apiKey, apiSecret)
                    },
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldGlow),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Icon(Icons.Rounded.Bolt, contentDescription = null, tint = Color(0xFF022C22), modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Save & Connect Website",
                        color = Color(0xFF022C22),
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                }
            }
        }
    }
}

@Composable
fun CredentialCopyCard(
    title: String,
    value: String,
    onCopy: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = CardElevated,
        border = BorderStroke(1.dp, BorderSubtle),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, color = TextSecondary, fontSize = 11.sp)
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = value,
                    color = EmeraldBright,
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = onCopy, modifier = Modifier.size(32.dp)) {
                Icon(
                    imageVector = Icons.Rounded.ContentCopy,
                    contentDescription = "Copy",
                    tint = TextPrimary,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}
