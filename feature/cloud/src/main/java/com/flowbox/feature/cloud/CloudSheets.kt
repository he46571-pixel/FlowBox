package com.flowbox.feature.cloud

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.flowbox.core.data.GoogleOAuthCallbackBus
import com.flowbox.core.data.RemoteCredentials
import com.flowbox.core.designsystem.FlowBoxColors
import com.flowbox.core.designsystem.FlowBoxGlassCard
import com.flowbox.core.designsystem.LocalFlowBoxColors
import com.flowbox.core.model.AutoArchiveRule
import com.flowbox.core.model.RemoteAccount
import com.flowbox.core.model.RemoteProtocol
import com.flowbox.feature.cloud.provider.DiscoveredSmbHost
import com.flowbox.feature.cloud.provider.GoogleDriveProvider
import com.flowbox.feature.cloud.provider.ParsedRcloneDriveConfig
import com.flowbox.feature.cloud.provider.RcloneConfigParser
import com.flowbox.feature.cloud.provider.RcloneLoopbackOAuthServer

private const val EXTRA_CUSTOM_TABS_SESSION = "android.support.customtabs.extra.SESSION"
private const val EXTRA_CUSTOM_TABS_URLBAR_HIDING = "android.support.customtabs.extra.ENABLE_URLBAR_HIDING"
private const val EXTRA_CUSTOM_TABS_TITLE_VISIBILITY = "android.support.customtabs.extra.TITLE_VISIBILITY"

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun AddMountBottomSheet(
    uiState: CloudUiState,
    editingAccount: RemoteAccount? = null,
    editingCredentials: RemoteCredentials? = null,
    onDismiss: () -> Unit,
    onScanLanSmb: () -> Unit,
    onExchangeDriveCode: (clientId: String, clientSecret: String, authCode: String, onTokens: (String, String) -> Unit) -> Unit,
    onTestAndSave: (
        protocol: RemoteProtocol,
        displayName: String,
        hostOrEndpoint: String,
        portText: String,
        shareName: String,
        rootPath: String,
        username: String,
        password: String,
        domain: String,
        useTls: Boolean,
        customClientId: String,
        accessToken: String,
        refreshToken: String,
        existingAccountId: String?,
    ) -> Unit,
) {
    val colors = LocalFlowBoxColors.current
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val formKey = editingAccount?.id ?: "__new__"
    val isEditing = editingAccount != null

    var selectedProtocol by rememberSaveable(formKey) {
        mutableStateOf(editingAccount?.protocol ?: RemoteProtocol.SMB)
    }
    var displayName by rememberSaveable(formKey) {
        mutableStateOf(editingAccount?.displayName.orEmpty())
    }
    var hostOrEndpoint by rememberSaveable(formKey) {
        mutableStateOf(
            if (editingAccount?.protocol == RemoteProtocol.GOOGLE_DRIVE) {
                ""
            } else {
                editingAccount?.hostOrEndpoint.orEmpty()
            },
        )
    }
    var portText by rememberSaveable(formKey) {
        mutableStateOf(
            editingAccount?.port?.toString()
                ?: when (editingAccount?.protocol) {
                    RemoteProtocol.SMB -> "445"
                    RemoteProtocol.WEBDAV -> ""
                    RemoteProtocol.GOOGLE_DRIVE -> ""
                    null -> "445"
                },
        )
    }
    var shareName by rememberSaveable(formKey) {
        mutableStateOf(editingAccount?.shareName.orEmpty())
    }
    var rootPath by rememberSaveable(formKey) {
        mutableStateOf(editingAccount?.rootPath ?: "/")
    }
    var username by rememberSaveable(formKey) {
        mutableStateOf(editingCredentials?.username ?: editingAccount?.username.orEmpty())
    }
    var password by rememberSaveable(formKey) {
        mutableStateOf(editingCredentials?.password.orEmpty())
    }
    var domain by rememberSaveable(formKey) {
        mutableStateOf(editingCredentials?.domain.orEmpty())
    }
    var useTls by rememberSaveable(formKey) {
        mutableStateOf(editingAccount?.useTls ?: true)
    }
    var customClientId by rememberSaveable(formKey) {
        mutableStateOf(editingAccount?.customClientId.orEmpty())
    }
    var authCode by rememberSaveable(formKey) { mutableStateOf("") }
    var accessToken by rememberSaveable(formKey) {
        mutableStateOf(editingCredentials?.accessToken.orEmpty())
    }
    var refreshToken by rememberSaveable(formKey) {
        mutableStateOf(editingCredentials?.refreshToken.orEmpty())
    }
    var useRcloneLoopbackOAuth by rememberSaveable(formKey) { mutableStateOf(true) }
    var showRcloneImportBox by rememberSaveable(formKey) { mutableStateOf(false) }
    var rclonePasteText by rememberSaveable(formKey) { mutableStateOf("") }
    var parsedRcloneChoices by remember { mutableStateOf<List<ParsedRcloneDriveConfig>>(emptyList()) }
    var driveLocalHint by remember { mutableStateOf<String?>(null) }
    var activeLoopbackServer by remember { mutableStateOf<RcloneLoopbackOAuthServer?>(null) }

    val applyRcloneConfig: (ParsedRcloneDriveConfig) -> Unit = { parsed ->
        if (!parsed.remoteName.isNullOrBlank() && displayName.isBlank()) {
            displayName = parsed.remoteName
        }
        parsed.clientId?.let { customClientId = it }
        parsed.clientSecret?.let { password = it }
        parsed.accessToken?.let { accessToken = it }
        parsed.refreshToken?.let { refreshToken = it }
        parsed.rootFolderId?.let { rootPath = "driveId://$it" }
        parsedRcloneChoices = emptyList()
        showRcloneImportBox = false
        val label = parsed.remoteName ?: "Drive"
        driveLocalHint = "已匯入「$label」rclone 設定與權杖，請點下方「${if (isEditing) "測試連線並儲存" else "測試連線並掛載"}」"
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { activeLoopbackServer?.stop() }
            activeLoopbackServer = null
        }
    }

    val oauthRedirect by GoogleOAuthCallbackBus.pendingResult.collectAsStateWithLifecycle()
    LaunchedEffect(oauthRedirect) {
        val result = oauthRedirect ?: return@LaunchedEffect
        val receivedCode = result.code
        val receivedErr = result.error
        GoogleOAuthCallbackBus.consume()
        if (!receivedErr.isNullOrBlank()) {
            driveLocalHint = "Google 授權失敗：$receivedErr"
            return@LaunchedEffect
        }
        if (!receivedCode.isNullOrBlank()) {
            selectedProtocol = RemoteProtocol.GOOGLE_DRIVE
            authCode = receivedCode
            driveLocalHint = "已收到 Google 授權碼，正在換發 Token..."
            if (customClientId.isNotBlank()) {
                onExchangeDriveCode(customClientId, password, receivedCode) { at, rt ->
                    accessToken = at
                    if (rt.isNotBlank()) refreshToken = rt
                    driveLocalHint = "已成功取得 Google OAuth Token，請點下方「${if (isEditing) "測試連線並儲存" else "測試連線並掛載"}」！"
                }
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = if (colors.isDark) Color(0xFF13161E) else colors.background,
        contentColor = colors.onBackground,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = if (isEditing) "編輯遠端空間" else "掛載遠端空間",
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = colors.onBackground,
            )

            // Segmented protocol switcher (concise non-truncating labels, adaptive on large font scale)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(colors.glassSurface)
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                listOf(
                    Triple(RemoteProtocol.SMB, "SMB", 1f),
                    Triple(RemoteProtocol.WEBDAV, "WebDAV", 1.15f),
                    Triple(RemoteProtocol.GOOGLE_DRIVE, "Drive", 1f),
                ).forEach { (protocol, label, segmentWeight) ->
                    val active = selectedProtocol == protocol
                    Box(
                        modifier = Modifier
                            .weight(segmentWeight)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (active) colors.primary.copy(alpha = 0.22f) else Color.Transparent)
                            .clickable(enabled = !isEditing) {
                                selectedProtocol = protocol
                                portText = when (protocol) {
                                    RemoteProtocol.SMB -> "445"
                                    RemoteProtocol.WEBDAV -> if (useTls) "443" else "5005"
                                    RemoteProtocol.GOOGLE_DRIVE -> ""
                                }
                            }
                            .padding(horizontal = 6.dp, vertical = 9.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            fontSize = 12.sp,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (active) colors.primary else colors.onSurfaceMuted,
                        )
                    }
                }
            }

            CloudTextField(
                value = displayName,
                onValueChange = { displayName = it },
                label = "顯示名稱（選填）",
                placeholder = "例：Synology NAS",
                colors = colors,
            )

            when (selectedProtocol) {
                RemoteProtocol.SMB -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "區網自動探索",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(8.dp))
                        OutlinedButton(
                            onClick = onScanLanSmb,
                            enabled = !uiState.isScanningLan,
                            shape = RoundedCornerShape(99.dp),
                            border = BorderStroke(0.5.dp, colors.glassBorder),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        ) {
                            if (uiState.isScanningLan) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp,
                                    color = colors.primary,
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("掃描中...", fontSize = 12.sp, color = colors.primary, maxLines = 1, softWrap = false)
                            } else {
                                Icon(Icons.Rounded.Radar, contentDescription = null, modifier = Modifier.size(16.dp), tint = colors.primary)
                                Spacer(Modifier.width(6.dp))
                                Text("掃描區網 SMB", fontSize = 12.sp, color = colors.primary, maxLines = 1, softWrap = false)
                            }
                        }
                    }

                    if (uiState.discoveredHosts.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            uiState.discoveredHosts.forEach { host: DiscoveredSmbHost ->
                                Surface(
                                    shape = RoundedCornerShape(99.dp),
                                    color = colors.primary.copy(alpha = 0.14f),
                                    border = BorderStroke(0.5.dp, colors.primary.copy(alpha = 0.4f)),
                                    modifier = Modifier.clickable {
                                        hostOrEndpoint = host.host
                                        portText = host.port.toString()
                                        if (displayName.isBlank()) displayName = host.displayName
                                    },
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Icon(Icons.Rounded.Devices, contentDescription = null, modifier = Modifier.size(14.dp), tint = colors.primary)
                                        Text(
                                            text = "${host.displayName} (${host.host})",
                                            fontSize = 12.sp,
                                            color = colors.onBackground,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CloudTextField(
                            value = hostOrEndpoint,
                            onValueChange = { hostOrEndpoint = it },
                            label = "主機 IP / 名稱",
                            colors = colors,
                            modifier = Modifier.weight(2f),
                        )
                        CloudTextField(
                            value = portText,
                            onValueChange = { portText = it },
                            label = "埠號",
                            colors = colors,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    CloudTextField(
                        value = shareName,
                        onValueChange = { shareName = it },
                        label = "共用資料夾（選填）",
                        supportingText = "留空可自動列舉伺服器全部共用資料夾",
                        colors = colors,
                    )
                    CloudTextField(
                        value = rootPath,
                        onValueChange = { rootPath = it },
                        label = "起始路徑（選填）",
                        placeholder = "/",
                        supportingText = "預設為 / 根目錄",
                        colors = colors,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CloudTextField(
                            value = username,
                            onValueChange = { username = it },
                            label = "帳號（選填）",
                            colors = colors,
                            modifier = Modifier.weight(1f),
                        )
                        CloudTextField(
                            value = domain,
                            onValueChange = { domain = it },
                            label = "網域（選填）",
                            colors = colors,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    CloudTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = "密碼（選填）",
                        supportingText = "本機加密儲存，無密碼或訪客存取可留空",
                        colors = colors,
                        isPassword = true,
                    )
                }

                RemoteProtocol.WEBDAV -> {
                    CloudTextField(
                        value = hostOrEndpoint,
                        onValueChange = { hostOrEndpoint = it },
                        label = "WebDAV 網址",
                        placeholder = "https://... 或 http://192.168.1.10:5005",
                        supportingText = "私網區網自動允許 HTTP 與自簽 HTTPS 憑證",
                        colors = colors,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "啟用 HTTPS 加密連線 (TLS)",
                            fontSize = 13.sp,
                            color = colors.onBackground,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(12.dp))
                        Switch(
                            checked = useTls,
                            onCheckedChange = {
                                useTls = it
                                if (portText == "443" || portText == "5005" || portText == "5006") {
                                    portText = if (it) "443" else "5005"
                                }
                            },
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CloudTextField(
                            value = portText,
                            onValueChange = { portText = it },
                            label = "埠號",
                            placeholder = "選填",
                            colors = colors,
                            modifier = Modifier.weight(1f),
                        )
                        CloudTextField(
                            value = rootPath,
                            onValueChange = { rootPath = it },
                            label = "根目錄（選填）",
                            placeholder = "/",
                            colors = colors,
                            modifier = Modifier.weight(2f),
                        )
                    }
                    CloudTextField(
                        value = username,
                        onValueChange = { username = it },
                        label = "帳號（選填）",
                        colors = colors,
                    )
                    CloudTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = "密碼（選填）",
                        supportingText = "本機加密儲存，支援無密碼帳號",
                        colors = colors,
                        isPassword = true,
                    )
                }

                RemoteProtocol.GOOGLE_DRIVE -> {
                    FlowBoxGlassCard(cornerRadius = 14.dp) {
                        Column(
                            modifier = Modifier.padding(11.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = "支援 rclone OAuth（Custom Tabs + 本機 127.0.0.1:53682 回調）或直接貼上 rclone.conf / rclone authorize \"drive\" 權杖。",
                                fontSize = 11.5.sp,
                                color = colors.onSurfaceMuted,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedButton(
                                    onClick = { showRcloneImportBox = !showRcloneImportBox },
                                    shape = RoundedCornerShape(99.dp),
                                    border = BorderStroke(0.5.dp, colors.primary.copy(alpha = 0.5f)),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text(
                                        text = if (showRcloneImportBox) "收合 rclone 匯入" else "貼上 rclone.conf / Token",
                                        fontSize = 11.5.sp,
                                        color = colors.primary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }

                    if (showRcloneImportBox) {
                        OutlinedTextField(
                            value = rclonePasteText,
                            onValueChange = {
                                rclonePasteText = it
                                parsedRcloneChoices = emptyList()
                            },
                            label = {
                                Text(
                                    text = "貼上 rclone.conf 或 Token JSON",
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            minLines = 3,
                            maxLines = 6,
                            shape = RoundedCornerShape(14.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = colors.onBackground,
                                unfocusedTextColor = colors.onBackground,
                                focusedBorderColor = colors.primary,
                                unfocusedBorderColor = colors.glassBorder,
                                focusedLabelColor = colors.primary,
                                unfocusedLabelColor = colors.onSurfaceMuted,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Button(
                            onClick = {
                                val sections = RcloneConfigParser.parseAll(rclonePasteText)
                                when {
                                    sections.isEmpty() -> {
                                        parsedRcloneChoices = emptyList()
                                        driveLocalHint = "無法解析貼上內容，請確認包含 Google Drive 的 rclone token JSON 或 client_id"
                                    }
                                    sections.size == 1 -> {
                                        applyRcloneConfig(sections.first())
                                    }
                                    else -> {
                                        parsedRcloneChoices = sections
                                        driveLocalHint = "偵測到 ${sections.size} 個 Google Drive 設定區段，請點選要匯入的項目："
                                    }
                                }
                            },
                            shape = RoundedCornerShape(99.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = colors.primary),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("解析並套用 rclone 設定", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }

                        if (parsedRcloneChoices.size > 1) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                parsedRcloneChoices.forEachIndexed { index, cfg ->
                                    val title = cfg.remoteName?.takeIf { it.isNotBlank() } ?: "Drive #${index + 1}"
                                    val detail = buildString {
                                        cfg.rootFolderId?.let { append("目錄 ID: ${it.take(12)}…  ") }
                                        cfg.clientId?.let { append("Client: ${it.take(14)}…") }
                                        if (isEmpty()) append("含 OAuth Token")
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = colors.primary.copy(alpha = 0.14f),
                                        border = BorderStroke(0.5.dp, colors.primary.copy(alpha = 0.45f)),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { applyRcloneConfig(cfg) },
                                    ) {
                                        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                                            Text(
                                                text = "[$title]",
                                                fontSize = 12.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = colors.primary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                text = detail,
                                                fontSize = 11.sp,
                                                color = colors.onSurfaceMuted,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    CloudTextField(
                        value = customClientId,
                        onValueChange = { customClientId = it },
                        label = "OAuth Client ID",
                        supportingText = "支援 rclone 或桌面版 OAuth Client ID",
                        colors = colors,
                    )
                    CloudTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = "Client Secret（選填）",
                        supportingText = "Desktop / rclone Client 若有提供再填寫",
                        colors = colors,
                        isPassword = true,
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.glassSurface)
                            .padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        listOf(
                            true to "rclone 53682",
                            false to "App Deep Link",
                        ).forEach { (isLoopback, label) ->
                            val active = useRcloneLoopbackOAuth == isLoopback
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (active) colors.primary.copy(alpha = 0.2f) else Color.Transparent)
                                    .clickable { useRcloneLoopbackOAuth = isLoopback }
                                    .padding(horizontal = 6.dp, vertical = 7.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = label,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (active) colors.primary else colors.onSurfaceMuted,
                                )
                            }
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            if (customClientId.isBlank()) {
                                driveLocalHint = "請先填入 Google OAuth Client ID，或使用上方「貼上 rclone.conf / Token」直接匯入。"
                                return@OutlinedButton
                            }
                            driveLocalHint = null
                            val verifier = GoogleDriveProvider.generatePkceCodeVerifier()
                            val challenge = GoogleDriveProvider.computePkceCodeChallenge(verifier)
                            val oauthState = GoogleDriveProvider.generateOAuthState()
                            val redirectUri = if (useRcloneLoopbackOAuth) {
                                runCatching { activeLoopbackServer?.stop() }
                                val server = RcloneLoopbackOAuthServer.startWithFallback(oauthState)
                                activeLoopbackServer = server
                                if (server != null) {
                                    "http://127.0.0.1:${server.listeningPort}/"
                                } else {
                                    "com.flowbox.app:/oauth2redirect"
                                }
                            } else {
                                "com.flowbox.app:/oauth2redirect"
                            }
                            GoogleOAuthCallbackBus.setCodeVerifier(
                                verifier = verifier,
                                redirectUri = redirectUri,
                                state = oauthState,
                            )
                            val url = GoogleDriveProvider.buildOAuthAuthorizeUrl(
                                clientId = customClientId,
                                redirectUri = redirectUri,
                                codeChallenge = challenge,
                                state = oauthState,
                            )
                            launchOAuthCustomTab(context, url) { errMsg ->
                                driveLocalHint = "無法開啟手機瀏覽器：$errMsg"
                            }
                        },
                        shape = RoundedCornerShape(99.dp),
                        border = BorderStroke(0.5.dp, colors.primary.copy(alpha = 0.55f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp), tint = colors.primary)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (useRcloneLoopbackOAuth) "登入 Google 帳號 (rclone)" else "登入 Google 帳號 (Deep Link)",
                            fontSize = 12.5.sp,
                            color = colors.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    if (!driveLocalHint.isNullOrBlank()) {
                        Text(
                            text = driveLocalHint.orEmpty(),
                            fontSize = 11.5.sp,
                            color = colors.primary,
                        )
                    }

                    if (customClientId.isNotBlank()) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CloudTextField(
                                value = authCode,
                                onValueChange = { authCode = it },
                                label = "授權碼",
                                placeholder = "自動填入或手動貼上",
                                colors = colors,
                                modifier = Modifier.weight(1f),
                            )
                            OutlinedButton(
                                onClick = {
                                    onExchangeDriveCode(customClientId, password, authCode) { at, rt ->
                                        accessToken = at
                                        if (rt.isNotBlank()) refreshToken = rt
                                    }
                                },
                                enabled = authCode.isNotBlank() && !uiState.isTestingConnection,
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                            ) {
                                Text("交換 Token", fontSize = 12.sp, maxLines = 1, softWrap = false)
                            }
                        }
                    }
                    CloudTextField(
                        value = accessToken,
                        onValueChange = { accessToken = it },
                        label = "Access Token",
                        colors = colors,
                    )
                    CloudTextField(
                        value = refreshToken,
                        onValueChange = { refreshToken = it },
                        label = "Refresh Token（選填）",
                        supportingText = "用於自動續期 Google OAuth 授權",
                        colors = colors,
                    )
                    CloudTextField(
                        value = rootPath,
                        onValueChange = { rootPath = it },
                        label = "預設目錄（選填）",
                        supportingText = "設為 / 可見我的雲端、與我共用與共用硬碟",
                        colors = colors,
                    )
                }
            }

            if (uiState.mountError != null) {
                Text(
                    text = uiState.mountError,
                    fontSize = 12.sp,
                    color = Color(0xFFFF453A),
                )
            }

            Button(
                onClick = {
                    onTestAndSave(
                        selectedProtocol,
                        displayName,
                        hostOrEndpoint,
                        portText,
                        shareName,
                        rootPath,
                        username,
                        password,
                        domain,
                        useTls,
                        customClientId,
                        accessToken,
                        refreshToken,
                        editingAccount?.id,
                    )
                },
                enabled = !uiState.isTestingConnection,
                shape = RoundedCornerShape(99.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.primary,
                    contentColor = if (colors.isDark) Color(0xFF0B0D12) else Color.White,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
            ) {
                if (uiState.isTestingConnection) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = if (colors.isDark) Color(0xFF0B0D12) else Color.White,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("驗證連線中...", fontWeight = FontWeight.SemiBold)
                } else {
                    Text(if (isEditing) "測試連線並儲存" else "測試連線並掛載", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

private fun launchOAuthCustomTab(
    context: Context,
    url: String,
    onError: (String) -> Unit,
) {
    val parsedUri = Uri.parse(url)
    val activity = context.findActivity()
    val customTabIntent = Intent(Intent.ACTION_VIEW, parsedUri).apply {
        val extras = Bundle().apply {
            putBinder(EXTRA_CUSTOM_TABS_SESSION, null)
        }
        putExtras(extras)
        putExtra(EXTRA_CUSTOM_TABS_URLBAR_HIDING, true)
        putExtra(EXTRA_CUSTOM_TABS_TITLE_VISIBILITY, 1)
        if (activity == null) {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
    val targetContext = activity ?: context
    runCatching {
        targetContext.startActivity(customTabIntent)
    }.onFailure {
        val fallback = Intent(Intent.ACTION_VIEW, parsedUri).apply {
            if (activity == null) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching {
            targetContext.startActivity(fallback)
        }.onFailure { err ->
            onError(err.message ?: "找不到瀏覽器")
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun AutoArchiveBottomSheet(
    rules: List<AutoArchiveRule>,
    accounts: List<RemoteAccount>,
    onDismiss: () -> Unit,
    onCreateRule: (name: String, accountId: String, remoteFolder: String, deleteLocal: Boolean) -> Unit,
    onToggleRule: (AutoArchiveRule) -> Unit,
    onDeleteRule: (String) -> Unit,
) {
    val colors = LocalFlowBoxColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var ruleName by remember { mutableStateOf("下載完成自動備份") }
    var selectedAccountId by remember(accounts) { mutableStateOf(accounts.firstOrNull()?.id.orEmpty()) }
    var remoteFolder by remember { mutableStateOf("/FlowBoxArchive") }
    var deleteLocalAfterUpload by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = if (colors.isDark) Color(0xFF13161E) else colors.background,
        contentColor = colors.onBackground,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "自動歸檔與釋放空間規則",
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = colors.onBackground,
            )

            if (rules.isEmpty()) {
                FlowBoxGlassCard(cornerRadius = 16.dp) {
                    Text(
                        text = "尚未建立自動歸檔規則，可將下載完成的影音背景同步到 NAS / 雲端硬碟。",
                        fontSize = 13.sp,
                        color = colors.onSurfaceMuted,
                        modifier = Modifier.padding(14.dp),
                    )
                }
            } else {
                rules.forEach { rule ->
                    val targetName = accounts.firstOrNull { it.id == rule.targetAccountId }?.displayName ?: rule.targetAccountId
                    FlowBoxGlassCard(cornerRadius = 18.dp) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = rule.name,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.onBackground,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "$targetName › ${rule.targetRemoteFolder}" +
                                        if (rule.deleteLocalAfterUpload) " · 校驗後刪本機" else " · 保留本機",
                                    fontSize = 12.sp,
                                    color = colors.onSurfaceMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Switch(
                                checked = rule.enabled,
                                onCheckedChange = { onToggleRule(rule) },
                            )
                            IconButton(onClick = { onDeleteRule(rule.id) }) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "刪除規則", tint = colors.onSurfaceMuted)
                            }
                        }
                    }
                }
            }

            if (accounts.isNotEmpty()) {
                Text(
                    text = "新增規則",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onBackground,
                )
                CloudTextField(
                    value = ruleName,
                    onValueChange = { ruleName = it },
                    label = "規則名稱",
                    colors = colors,
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    accounts.forEach { account ->
                        val selected = account.id == selectedAccountId
                        Surface(
                            shape = RoundedCornerShape(99.dp),
                            color = if (selected) colors.primary.copy(alpha = 0.2f) else colors.glassSurface,
                            border = BorderStroke(0.5.dp, if (selected) colors.primary else colors.glassBorder),
                            modifier = Modifier.clickable { selectedAccountId = account.id },
                        ) {
                            Text(
                                text = account.displayName,
                                fontSize = 12.sp,
                                color = if (selected) colors.primary else colors.onBackground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            )
                        }
                    }
                }
                CloudTextField(
                    value = remoteFolder,
                    onValueChange = { remoteFolder = it },
                    label = "目標遠端資料夾",
                    colors = colors,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("校驗成功後自動刪除手機本機檔案", fontSize = 13.sp, color = colors.onBackground)
                        Text("僅於遠端位元組大小比對成功後執行刪除", fontSize = 11.sp, color = colors.onSurfaceMuted)
                    }
                    Switch(
                        checked = deleteLocalAfterUpload,
                        onCheckedChange = { deleteLocalAfterUpload = it },
                    )
                }
                Button(
                    onClick = {
                        if (selectedAccountId.isNotBlank()) {
                            onCreateRule(ruleName, selectedAccountId, remoteFolder, deleteLocalAfterUpload)
                        }
                    },
                    shape = RoundedCornerShape(99.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.primary,
                        contentColor = if (colors.isDark) Color(0xFF0B0D12) else Color.White,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("加入自動歸檔規則", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
internal fun TextInputDialog(
    title: String,
    initialValue: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    val colors = LocalFlowBoxColors.current
    var text by remember { mutableStateOf(initialValue) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = if (colors.isDark) Color(0xFF1C202A) else colors.background,
        title = { Text(title, color = colors.onBackground, fontWeight = FontWeight.SemiBold) },
        text = {
            CloudTextField(
                value = text,
                onValueChange = { text = it },
                label = "名稱",
                colors = colors,
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(text) }) {
                Text(confirmLabel, color = colors.primary, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = colors.onSurfaceMuted)
            }
        },
    )
}

@Composable
internal fun ConfirmDeleteDialog(
    title: String,
    message: String,
    confirmLabel: String = "刪除",
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val colors = LocalFlowBoxColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = if (colors.isDark) Color(0xFF1C202A) else colors.background,
        title = { Text(title, color = colors.onBackground, fontWeight = FontWeight.SemiBold) },
        text = { Text(message, fontSize = 13.sp, color = colors.onSurfaceMuted) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(confirmLabel, color = Color(0xFFFF453A), fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = colors.onSurfaceMuted)
            }
        },
    )
}

@Composable
private fun CloudTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    colors: FlowBoxColors,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    supportingText: String? = null,
    isPassword: Boolean = false,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = {
            Text(
                text = label,
                fontSize = 11.sp,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        },
        placeholder = placeholder?.let { hint ->
            {
                Text(
                    text = hint,
                    fontSize = 12.sp,
                    color = colors.onSurfaceMuted.copy(alpha = 0.72f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        supportingText = supportingText?.let { help ->
            {
                Text(
                    text = help,
                    fontSize = 11.sp,
                    color = colors.onSurfaceMuted,
                    lineHeight = 14.sp,
                )
            }
        },
        singleLine = true,
        visualTransformation = if (isPassword) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        shape = RoundedCornerShape(14.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = colors.onBackground,
            unfocusedTextColor = colors.onBackground,
            focusedBorderColor = colors.primary,
            unfocusedBorderColor = colors.glassBorder,
            focusedLabelColor = colors.primary,
            unfocusedLabelColor = colors.onSurfaceMuted,
            cursorColor = colors.primary,
        ),
        modifier = modifier.fillMaxWidth(),
    )
}
