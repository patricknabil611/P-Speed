package com.example.ui.tools.wifiqr

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.core.wifi.WifiJoinHelper
import com.example.core.wifi.WifiJoinPreparation
import com.example.core.wifi.WifiQrCodec
import com.example.core.wifi.WifiSecurityType
import com.example.data.repository.DecryptedWifiProfile
import com.example.ui.components.GradientActionButton
import com.example.ui.components.PSpeedGradientHeader
import com.example.ui.components.PermissionRationaleDialog
import com.example.ui.theme.PSpeedGradients

private enum class WifiQrMode { CREATE, SCAN }

@Composable
fun WifiQrScreen(
    viewModel: WifiQrViewModel,
    onBack: () -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val savedNetworks by viewModel.savedNetworks.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current

    var activeMode by rememberSaveable { mutableStateOf(WifiQrMode.CREATE) }
    var passwordVisible by remember { mutableStateOf(false) }
    var showLocationRationale by remember { mutableStateOf(false) }
    var showCameraRationale by remember { mutableStateOf(false) }
    var cameraScannerEnabled by remember { mutableStateOf(false) }
    var cameraDenied by remember { mutableStateOf(false) }
    var profileToDelete by remember { mutableStateOf<DecryptedWifiProfile?>(null) }

    val savedToast = stringResource(R.string.wifi_qr_saved_toast)
    val joinAddedMsg = stringResource(R.string.wifi_join_added)
    val joinExistsMsg = stringResource(R.string.wifi_join_already_exists)
    val joinFailedMsg = stringResource(R.string.wifi_join_failed)

    val locationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.prefillSsidIfAvailable(overwriteIfBlankOnly = false)
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        cameraScannerEnabled = granted
        cameraDenied = !granted
    }

    val galleryPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.decodeGalleryImage(context, uri)
        }
    }

    val addNetworkLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val codes = result.data?.getIntegerArrayListExtra(Settings.EXTRA_WIFI_NETWORK_RESULT_LIST)
            val firstCode = codes?.firstOrNull()
            when (firstCode) {
                Settings.ADD_WIFI_RESULT_SUCCESS -> onShowMessage(joinAddedMsg)
                Settings.ADD_WIFI_RESULT_ALREADY_EXISTS -> onShowMessage(joinExistsMsg)
                Settings.ADD_WIFI_RESULT_ADD_OR_UPDATE_FAILED -> onShowMessage(joinFailedMsg)
                else -> onShowMessage(joinAddedMsg)
            }
        }
    }

    BackHandler(onBack = onBack)

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            PSpeedGradientHeader(
                title = stringResource(R.string.wifi_qr_title),
                subtitle = stringResource(R.string.wifi_qr_subtitle),
                trailing = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("wifi_qr_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back),
                            tint = Color.White
                        )
                    }
                }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    ModeTabButton(
                        label = stringResource(R.string.wifi_qr_tab_generate),
                        icon = Icons.Rounded.QrCode2,
                        selected = activeMode == WifiQrMode.CREATE,
                        onClick = { activeMode = WifiQrMode.CREATE },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("wifi_qr_tab_create")
                    )
                    ModeTabButton(
                        label = stringResource(R.string.wifi_qr_tab_scan),
                        icon = Icons.Rounded.QrCodeScanner,
                        selected = activeMode == WifiQrMode.SCAN,
                        onClick = { activeMode = WifiQrMode.SCAN },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("wifi_qr_tab_scan")
                    )
                }
            }

            if (activeMode == WifiQrMode.CREATE) {
                // Android saved password policy explanation
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = stringResource(R.string.wifi_qr_android_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }

                // Credentials input card
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 1.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        OutlinedTextField(
                            value = uiState.ssid,
                            onValueChange = viewModel::updateSsid,
                            label = { Text(stringResource(R.string.wifi_qr_ssid_label)) },
                            placeholder = { Text(stringResource(R.string.wifi_qr_ssid_hint)) },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("wifi_ssid_input")
                        )

                        OutlinedButton(
                            onClick = {
                                val filled = viewModel.prefillSsidIfAvailable(overwriteIfBlankOnly = false)
                                if (!filled) {
                                    val hasLoc = ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.ACCESS_FINE_LOCATION
                                    ) == PackageManager.PERMISSION_GRANTED
                                    if (!hasLoc) {
                                        showLocationRationale = true
                                    }
                                }
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("wifi_prefill_ssid_button")
                        ) {
                            Icon(Icons.Rounded.Wifi, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.wifi_qr_prefill_button))
                        }

                        Text(
                            text = stringResource(R.string.wifi_qr_security_label),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            WifiSecurityType.entries.forEach { sec ->
                                FilterChip(
                                    selected = uiState.security == sec,
                                    onClick = { viewModel.updateSecurity(sec) },
                                    label = { Text(securityLabel(sec)) },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.testTag("wifi_sec_${sec.name.lowercase()}")
                                )
                            }
                        }

                        if (uiState.security != WifiSecurityType.OPEN) {
                            OutlinedTextField(
                                value = uiState.password,
                                onValueChange = viewModel::updatePassword,
                                label = { Text(stringResource(R.string.wifi_qr_password_label)) },
                                placeholder = { Text(stringResource(R.string.wifi_qr_password_hint)) },
                                singleLine = true,
                                visualTransformation = if (passwordVisible) {
                                    VisualTransformation.None
                                } else {
                                    PasswordVisualTransformation()
                                },
                                trailingIcon = {
                                    IconButton(onClick = { passwordVisible = !passwordVisible }) {
                                        Icon(
                                            imageVector = if (passwordVisible) Icons.Rounded.VisibilityOff
                                            else Icons.Rounded.Visibility,
                                            contentDescription = stringResource(R.string.cd_toggle_password)
                                        )
                                    }
                                },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("wifi_password_input")
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.wifi_qr_hidden_network),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Switch(
                                checked = uiState.isHidden,
                                onCheckedChange = viewModel::updateHidden,
                                modifier = Modifier.testTag("wifi_hidden_switch")
                            )
                        }

                        if (uiState.validationError != WifiQrValidationError.NONE) {
                            val errText = when (uiState.validationError) {
                                WifiQrValidationError.EMPTY_SSID -> stringResource(R.string.wifi_qr_validation_ssid)
                                WifiQrValidationError.EMPTY_PASSWORD -> stringResource(R.string.wifi_qr_validation_pass)
                                WifiQrValidationError.NONE -> ""
                            }
                            Text(
                                text = errText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            GradientActionButton(
                                text = stringResource(R.string.wifi_qr_generate_button),
                                icon = Icons.Rounded.QrCode2,
                                onClick = { viewModel.generateQr() },
                                brush = PSpeedGradients.actionRed,
                                modifier = Modifier.weight(1f),
                                testTagName = "wifi_generate_qr_button"
                            )
                            OutlinedButton(
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    viewModel.saveCurrentNetworkEncrypted {
                                        onShowMessage(savedToast)
                                    }
                                },
                                shape = RoundedCornerShape(22.dp),
                                modifier = Modifier
                                    .heightIn(min = 56.dp)
                                    .testTag("wifi_save_encrypted_button")
                            ) {
                                Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.wifi_qr_save_button))
                            }
                        }
                    }
                }

                // Generated QR Code Display Card (pure white quiet zone for reliable scanning)
                val qrBmp = uiState.generatedBitmap
                if (qrBmp != null) {
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 1.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("wifi_qr_result_card")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(18.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = uiState.generatedSsid,
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = Color.White,
                                shadowElevation = 2.dp
                            ) {
                                Image(
                                    bitmap = qrBmp.asImageBitmap(),
                                    contentDescription = stringResource(R.string.cd_qr_code),
                                    modifier = Modifier
                                        .padding(14.dp)
                                        .size(230.dp)
                                )
                            }
                            OutlinedButton(
                                onClick = {
                                    WifiQrCodec.shareQrBitmap(
                                        context = context,
                                        bitmap = qrBmp,
                                        ssid = uiState.generatedSsid,
                                        chooserTitle = context.getString(R.string.wifi_qr_share_image)
                                    )
                                },
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("wifi_share_qr_image_button")
                            ) {
                                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(stringResource(R.string.wifi_qr_share_image))
                            }
                        }
                    }
                }

                // Encrypted On-Device Saved Networks List
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 1.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.wifi_qr_saved_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.primaryContainer
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Lock,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        text = stringResource(R.string.wifi_qr_saved_badge),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                            }
                        }

                        if (savedNetworks.isEmpty()) {
                            Text(
                                text = stringResource(R.string.wifi_qr_saved_empty),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            savedNetworks.forEach { profile ->
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(16.dp))
                                        .clickable { viewModel.loadSavedNetwork(profile) }
                                        .testTag("saved_wifi_${profile.id}")
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 12.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Wifi,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = profile.ssid,
                                                    style = MaterialTheme.typography.titleSmall,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = securityLabel(WifiSecurityType.fromKey(profile.securityType)),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                        IconButton(
                                            onClick = { profileToDelete = profile },
                                            modifier = Modifier.testTag("delete_saved_wifi_${profile.id}")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.DeleteOutline,
                                                contentDescription = stringResource(R.string.cd_delete_item),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                // SCAN TAB (CameraX + Photo Picker Gallery Fallback)
                val hasCameraPerm = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.CAMERA
                ) == PackageManager.PERMISSION_GRANTED

                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 1.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = stringResource(R.string.wifi_scan_hint),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        if (cameraScannerEnabled && hasCameraPerm) {
                            CameraXQrScannerBox(
                                active = uiState.pendingJoinCreds == null,
                                onQrTextDetected = { raw ->
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    viewModel.onRawQrScanned(raw)
                                }
                            )
                        } else {
                            if (cameraDenied) {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(14.dp),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Info,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSecondaryContainer
                                        )
                                        Text(
                                            text = stringResource(R.string.wifi_scan_camera_denied),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer
                                        )
                                    }
                                }
                            }

                            GradientActionButton(
                                text = stringResource(R.string.wifi_scan_start_camera),
                                icon = Icons.Rounded.CameraAlt,
                                onClick = {
                                    if (hasCameraPerm) {
                                        cameraScannerEnabled = true
                                    } else {
                                        showCameraRationale = true
                                    }
                                },
                                brush = PSpeedGradients.headerBlueToGrey,
                                modifier = Modifier.fillMaxWidth(),
                                testTagName = "wifi_start_camera_button"
                            )
                        }

                        // Zero-permission Photo Picker gallery scan (always available & camera refusal fallback)
                        OutlinedButton(
                            onClick = {
                                viewModel.clearScanError()
                                galleryPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .testTag("wifi_scan_gallery_button")
                        ) {
                            Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.wifi_scan_from_gallery),
                                style = MaterialTheme.typography.titleSmall
                            )
                        }

                        if (uiState.scanError != WifiScanError.NONE) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.errorContainer,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.WarningAmber,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = stringResource(
                                            when (uiState.scanError) {
                                                WifiScanError.NOT_WIFI_QR -> R.string.wifi_scan_not_wifi_qr
                                                WifiScanError.NO_QR_IN_IMAGE -> R.string.wifi_scan_no_qr_found
                                                WifiScanError.NONE -> R.string.wifi_scan_not_wifi_qr
                                            }
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }

    // Confirm Before Joining Scanned Wi-Fi Network Dialog
    val pendingJoin = uiState.pendingJoinCreds
    if (pendingJoin != null) {
        val secStr = securityLabel(pendingJoin.security)
        AlertDialog(
            onDismissRequest = { viewModel.dismissPendingJoin() },
            shape = RoundedCornerShape(28.dp),
            icon = {
                Icon(
                    imageVector = Icons.Rounded.Wifi,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
            },
            title = { Text(stringResource(R.string.wifi_join_dialog_title)) },
            text = {
                Text(
                    text = stringResource(R.string.wifi_join_dialog_message, pendingJoin.ssid, secStr),
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.dismissPendingJoin()
                        when (val prep = WifiJoinHelper.prepareJoin(context, pendingJoin)) {
                            is WifiJoinPreparation.LaunchAddNetworksIntent -> {
                                addNetworkLauncher.launch(prep.intent)
                            }
                            is WifiJoinPreparation.Android10FallbackDone -> {
                                onShowMessage(context.getString(R.string.wifi_join_android10_sent, prep.ssid))
                            }
                            is WifiJoinPreparation.UnsupportedFallbackOpened -> {
                                onShowMessage(context.getString(R.string.wifi_join_android10_sent, prep.ssid))
                            }
                        }
                    },
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.testTag("wifi_join_confirm_button")
                ) {
                    Text(stringResource(R.string.wifi_join_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.dismissPendingJoin() }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    val pendingDelete = profileToDelete
    if (pendingDelete != null) {
        AlertDialog(
            onDismissRequest = { profileToDelete = null },
            shape = RoundedCornerShape(28.dp),
            title = { Text(stringResource(R.string.wifi_qr_delete_title)) },
            text = { Text(stringResource(R.string.wifi_qr_delete_message, pendingDelete.ssid)) },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteSavedNetwork(pendingDelete.id)
                        profileToDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Text(stringResource(R.string.action_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { profileToDelete = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    if (showLocationRationale) {
        PermissionRationaleDialog(
            title = stringResource(R.string.perm_wifi_ssid_title),
            message = stringResource(R.string.perm_wifi_ssid_rationale),
            icon = Icons.Rounded.LocationOn,
            onAllow = {
                showLocationRationale = false
                locationLauncher.launch(
                    arrayOf(
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION
                    )
                )
            },
            onDismiss = { showLocationRationale = false }
        )
    }

    if (showCameraRationale) {
        PermissionRationaleDialog(
            title = stringResource(R.string.wifi_scan_perm_title),
            message = stringResource(R.string.wifi_scan_perm_rationale),
            icon = Icons.Rounded.CameraAlt,
            onAllow = {
                showCameraRationale = false
                cameraLauncher.launch(Manifest.permission.CAMERA)
            },
            onDismiss = {
                showCameraRationale = false
                cameraDenied = true
            }
        )
    }
}

@Composable
private fun ModeTabButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (selected) Color.White else Color.White.copy(alpha = 0.16f),
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.primary else Color.White,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) Color(0xFF1A1B24) else Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun securityLabel(type: WifiSecurityType): String = when (type) {
    WifiSecurityType.WPA -> stringResource(R.string.wifi_qr_sec_wpa)
    WifiSecurityType.WPA3 -> stringResource(R.string.wifi_qr_sec_wpa3)
    WifiSecurityType.WEP -> stringResource(R.string.wifi_qr_sec_wep)
    WifiSecurityType.OPEN -> stringResource(R.string.wifi_qr_sec_open)
}
