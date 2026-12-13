package com.example.beyond.ui.admin

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.example.beyond.business.BeyondBusinessViewModel
import com.example.beyond.business.WebsiteIntegrationConfig
import com.example.beyond.website.WebsiteAdPopupBlocker

@Composable
fun AdminWebsiteIntegrationSection(
    businessViewModel: BeyondBusinessViewModel
) {
    val cs = MaterialTheme.colorScheme
    val state by businessViewModel.state.collectAsState()
    val adminWebsiteCfg by businessViewModel.adminWebsiteIntegration.collectAsState()
    val isAdminBusy by businessViewModel.isAdminBusy.collectAsState()
    val isUploadingLogo by businessViewModel.isWebsiteLogoUploading.collectAsState()

    val effectiveConfig = remember(state.globalConfig.websiteIntegrationConfig, adminWebsiteCfg) {
        if (adminWebsiteCfg.updatedAt.isNotBlank() ||
            adminWebsiteCfg.websiteUrl.isNotBlank() ||
            adminWebsiteCfg.fgCode.isNotBlank() ||
            adminWebsiteCfg.enabled
        ) {
            adminWebsiteCfg
        } else {
            state.globalConfig.websiteIntegrationConfig
        }
    }

    var enabled by remember(effectiveConfig) { mutableStateOf(effectiveConfig.enabled) }
    var nativeLiveEnabled by remember(effectiveConfig) { mutableStateOf(effectiveConfig.nativeLiveTvEnabled) }
    var displayName by remember(effectiveConfig) { mutableStateOf(effectiveConfig.displayName) }
    var websiteUrl by remember(effectiveConfig) { mutableStateOf(effectiveConfig.websiteUrl) }
    var logoUrl by remember(effectiveConfig) { mutableStateOf(effectiveConfig.logoUrl) }
    var fgCode by remember(effectiveConfig) { mutableStateOf(effectiveConfig.fgCode) }
    var shareFgCodeWithUsers by remember(effectiveConfig) { mutableStateOf(effectiveConfig.shareFgCodeWithUsers) }
    var allowUserFgCode by remember(effectiveConfig) { mutableStateOf(effectiveConfig.allowUserFgCode) }
    var adBlockEnabled by remember(effectiveConfig) { mutableStateOf(effectiveConfig.adBlockEnabled) }
    var popupBlockEnabled by remember(effectiveConfig) { mutableStateOf(effectiveConfig.popupBlockEnabled) }

    var validationError by remember { mutableStateOf<String?>(null) }
    var showDeleteConfirm by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        businessViewModel.loadWebsiteIntegrationForAdmin()
    }

    val logoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            businessViewModel.adminUploadWebsiteLogo(uri) { uploadedUrl ->
                if (!uploadedUrl.isNullOrBlank()) {
                    logoUrl = uploadedUrl
                }
            }
        }
    }

    fun buildDraftConfig(): WebsiteIntegrationConfig = WebsiteIntegrationConfig(
        enabled = enabled,
        nativeLiveTvEnabled = nativeLiveEnabled,
        websiteUrl = websiteUrl.trim(),
        displayName = displayName.trim(),
        logoUrl = logoUrl.trim(),
        fgCode = fgCode.trim(),
        shareFgCodeWithUsers = shareFgCodeWithUsers,
        allowUserFgCode = allowUserFgCode,
        adBlockEnabled = adBlockEnabled,
        popupBlockEnabled = popupBlockEnabled,
        updatedAt = effectiveConfig.updatedAt
    )

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("admin_website_integration_section"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Card 1: Independent System Activation Switches
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(cs.surfaceVariant)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.LiveTv,
                            contentDescription = null,
                            tint = Color(0xFF0EA5E9),
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "Beyond Live Systems",
                            color = cs.onSurface,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    val badgeColor = if (enabled && websiteUrl.isNotBlank()) Color(0xFF22C55E) else Color(0xFF64748B)
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = badgeColor.copy(alpha = 0.16f),
                        modifier = Modifier.testTag("website_integration_status_pill")
                    ) {
                        Text(
                            text = if (enabled && websiteUrl.isNotBlank()) "Website Active" else if (enabled) "URL Needed" else "Website Off",
                            color = badgeColor,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }

                Text(
                    text = "Control Native Live TV and Website Integration independently. Disabling Website Integration hides it completely without affecting existing Live channels.",
                    color = cs.onSurfaceVariant,
                    fontSize = 12.sp,
                    lineHeight = 17.sp
                )

                HorizontalDivider(color = cs.outlineVariant)

                WebsiteConfigSwitchRow(
                    title = "Enable Website Integration",
                    subtitle = "Show configured website channels inside Beyond Live",
                    checked = enabled,
                    testTag = "admin_website_enable_switch",
                    onCheckedChange = {
                        enabled = it
                        validationError = null
                    }
                )

                WebsiteConfigSwitchRow(
                    title = "Enable Native Live TV",
                    subtitle = "Keep existing playlists, categories & IPTV channels active",
                    checked = nativeLiveEnabled,
                    testTag = "admin_native_live_enable_switch",
                    onCheckedChange = { nativeLiveEnabled = it }
                )
            }
        }

        // Card 2: Website URL, Display Name & Logo
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(cs.surfaceVariant)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Language,
                        contentDescription = null,
                        tint = Color(0xFF14B8A6),
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "Website Configuration",
                        color = cs.onSurface,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                OutlinedTextField(
                    value = displayName,
                    onValueChange = { displayName = it },
                    label = { Text("Website Display Name") },
                    placeholder = { Text("e.g. Beyond Sports Portal") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("admin_website_name_input")
                )

                OutlinedTextField(
                    value = websiteUrl,
                    onValueChange = {
                        websiteUrl = it
                        validationError = null
                    },
                    label = { Text("Website URL (https://...)") },
                    placeholder = { Text("https://example.com/live") },
                    singleLine = true,
                    isError = !validationError.isNullOrBlank(),
                    trailingIcon = if (websiteUrl.isNotBlank()) {
                        {
                            IconButton(
                                onClick = {
                                    websiteUrl = ""
                                    validationError = null
                                },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("admin_website_clear_url_button")
                            ) {
                                Icon(Icons.Rounded.Clear, contentDescription = "Clear Website URL")
                            }
                        }
                    } else null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("admin_website_url_input")
                )

                if (!validationError.isNullOrBlank()) {
                    Text(
                        text = validationError!!,
                        color = cs.error,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.testTag("website_url_validation_error")
                    )
                }

                HorizontalDivider(color = cs.outlineVariant)

                Text(
                    text = "Website Logo",
                    color = cs.onSurface,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(cs.surface),
                        contentAlignment = Alignment.Center
                    ) {
                        if (logoUrl.isNotBlank()) {
                            AsyncImage(
                                model = logoUrl,
                                contentDescription = displayName.ifBlank { "Website Logo" },
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Language,
                                contentDescription = "No website logo",
                                tint = cs.onSurfaceVariant,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                    }

                    Button(
                        onClick = {
                            logoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        enabled = !isUploadingLogo && !isAdminBusy,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("admin_website_upload_logo_button")
                    ) {
                        if (isUploadingLogo) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = cs.onPrimary
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.PhotoLibrary,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (isUploadingLogo) "Uploading..." else "Upload Logo",
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (logoUrl.isNotBlank()) {
                        IconButton(
                            onClick = { logoUrl = "" },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("admin_website_clear_logo_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "Remove logo",
                                tint = cs.error
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = logoUrl,
                    onValueChange = { logoUrl = it },
                    label = { Text("Logo Image URL (Optional)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("admin_website_logo_url_input")
                )
            }
        }

        // Card 3: FG Code Management
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(cs.surfaceVariant)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Key,
                        contentDescription = null,
                        tint = Color(0xFFF59E0B),
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "FG Code Access",
                        color = cs.onSurface,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                OutlinedTextField(
                    value = fgCode,
                    onValueChange = { fgCode = it },
                    label = { Text("Administrator FG Code") },
                    placeholder = { Text("Enter FG Code to apply on supported sites") },
                    singleLine = true,
                    trailingIcon = if (fgCode.isNotBlank()) {
                        {
                            IconButton(
                                onClick = { fgCode = "" },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("admin_website_clear_fg_button")
                            ) {
                                Icon(Icons.Rounded.Clear, contentDescription = "Clear FG Code")
                            }
                        }
                    } else null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("admin_website_fg_code_input")
                )

                WebsiteConfigSwitchRow(
                    title = "Share Admin FG Code with Users",
                    subtitle = "Automatically apply this FG Code inside user sessions",
                    checked = shareFgCodeWithUsers,
                    testTag = "admin_website_share_fg_switch",
                    onCheckedChange = { shareFgCodeWithUsers = it }
                )

                WebsiteConfigSwitchRow(
                    title = "Allow Users to Enter Own FG Code",
                    subtitle = "Show a Beyond FG Code prompt card if users can supply their own",
                    checked = allowUserFgCode,
                    testTag = "admin_website_allow_user_fg_switch",
                    onCheckedChange = { allowUserFgCode = it }
                )
            }
        }

        // Card 4: Ad & Popup Blocking
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(cs.surfaceVariant)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shield,
                        contentDescription = null,
                        tint = Color(0xFF22C55E),
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "Ad & Popup Filtering",
                        color = cs.onSurface,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                WebsiteConfigSwitchRow(
                    title = "Block Website Ads & Trackers",
                    subtitle = "Filter ad networks, banners, overlays & tracking scripts",
                    checked = adBlockEnabled,
                    testTag = "admin_website_ad_block_switch",
                    onCheckedChange = { adBlockEnabled = it }
                )

                WebsiteConfigSwitchRow(
                    title = "Block Popups & Forced Redirects",
                    subtitle = "Prevent new windows, pop-unders & unsolicited redirects",
                    checked = popupBlockEnabled,
                    testTag = "admin_website_popup_block_switch",
                    onCheckedChange = { popupBlockEnabled = it }
                )
            }
        }

        // Card 5: Save & Delete Actions
        item {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = {
                        val trimmedUrl = websiteUrl.trim()
                        if (enabled && trimmedUrl.isBlank()) {
                            validationError = "Please enter a public http:// or https:// website URL before enabling."
                            return@Button
                        }
                        if (trimmedUrl.isNotBlank()) {
                            val urlErr = WebsiteAdPopupBlocker.validateWebsiteUrl(trimmedUrl)
                            if (urlErr != null) {
                                validationError = urlErr
                                return@Button
                            }
                        }
                        if (logoUrl.isNotBlank()) {
                            val logoErr = WebsiteAdPopupBlocker.validateWebsiteUrl(logoUrl.trim())
                            if (logoErr != null) {
                                validationError = "Logo URL: $logoErr"
                                return@Button
                            }
                        }
                        validationError = null
                        businessViewModel.adminSaveWebsiteIntegration(buildDraftConfig())
                    },
                    enabled = !isAdminBusy && !isUploadingLogo,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("admin_website_save_button")
                ) {
                    if (isAdminBusy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = cs.onPrimary
                        )
                    } else {
                        Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Save Website Configuration", fontWeight = FontWeight.Bold)
                }

                OutlinedButton(
                    onClick = { showDeleteConfirm = true },
                    enabled = !isAdminBusy && (websiteUrl.isNotBlank() || displayName.isNotBlank() || fgCode.isNotBlank() || logoUrl.isNotBlank() || enabled),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = cs.error),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("admin_website_delete_button")
                ) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Delete Configured Website", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }

    if (showDeleteConfirm) {
        Dialog(
            onDismissRequest = { showDeleteConfirm = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = cs.surface,
                tonalElevation = 6.dp,
                modifier = Modifier
                    .fillMaxWidth(0.9f)
                    .testTag("admin_website_delete_dialog")
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Block,
                            contentDescription = null,
                            tint = cs.error,
                            modifier = Modifier.size(22.dp)
                        )
                        Text(
                            text = "Delete Website Integration?",
                            color = cs.onSurface,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Text(
                        text = "This removes the website URL, display name, logo, and FG Code configuration and immediately hides Website Live from all users. Native Live TV channels remain untouched.",
                        color = cs.onSurfaceVariant,
                        fontSize = 13.5.sp,
                        lineHeight = 19.sp
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            onClick = { showDeleteConfirm = false },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Text("Cancel")
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = {
                                showDeleteConfirm = false
                                enabled = false
                                websiteUrl = ""
                                displayName = ""
                                logoUrl = ""
                                fgCode = ""
                                validationError = null
                                businessViewModel.adminDeleteWebsiteIntegration(preserveNativeLive = nativeLiveEnabled)
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = cs.error,
                                contentColor = cs.onError
                            ),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("admin_website_delete_confirm_button")
                        ) {
                            Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Delete", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WebsiteConfigSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                color = cs.onSurface,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = subtitle,
                color = cs.onSurfaceVariant,
                fontSize = 11.5.sp,
                lineHeight = 15.sp
            )
        }
        androidx.compose.material3.Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag),
            colors = androidx.compose.material3.SwitchDefaults.colors(
                checkedBorderColor = Color.Transparent,
                uncheckedBorderColor = Color.Transparent
            )
        )
    }
}
