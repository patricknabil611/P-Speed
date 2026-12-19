package com.example.ui.tools.wifiqr

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.network.NetworkMonitor
import com.example.core.wifi.WifiQrCodec
import com.example.core.wifi.WifiQrCredentials
import com.example.core.wifi.WifiSecurityType
import com.example.data.repository.DecryptedWifiProfile
import com.example.data.repository.SavedWifiRepository
import com.example.domain.model.NetworkSnapshot
import com.example.domain.model.NetworkType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class WifiQrValidationError {
    NONE,
    EMPTY_SSID,
    EMPTY_PASSWORD
}

enum class WifiScanError {
    NONE,
    NOT_WIFI_QR,
    NO_QR_IN_IMAGE
}

data class WifiQrUiState(
    val ssid: String = "",
    val password: String = "",
    val security: WifiSecurityType = WifiSecurityType.WPA,
    val isHidden: Boolean = false,
    val generatedPayload: String? = null,
    val generatedBitmap: Bitmap? = null,
    val generatedSsid: String = "",
    val validationError: WifiQrValidationError = WifiQrValidationError.NONE,
    val pendingJoinCreds: WifiQrCredentials? = null,
    val scanError: WifiScanError = WifiScanError.NONE
)

class WifiQrViewModel(
    private val savedWifiRepository: SavedWifiRepository,
    private val networkMonitor: NetworkMonitor
) : ViewModel() {

    val networkSnapshot: StateFlow<NetworkSnapshot> = networkMonitor.snapshot

    val savedNetworks: StateFlow<List<DecryptedWifiProfile>> = savedWifiRepository.allNetworks
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _uiState = MutableStateFlow(WifiQrUiState())
    val uiState: StateFlow<WifiQrUiState> = _uiState.asStateFlow()

    init {
        prefillSsidIfAvailable(overwriteIfBlankOnly = true, triggerRefresh = false)
    }

    fun updateSsid(value: String) {
        _uiState.update { it.copy(ssid = value, validationError = WifiQrValidationError.NONE) }
    }

    fun updatePassword(value: String) {
        _uiState.update { it.copy(password = value, validationError = WifiQrValidationError.NONE) }
    }

    fun updateSecurity(type: WifiSecurityType) {
        _uiState.update {
            it.copy(
                security = type,
                password = if (type == WifiSecurityType.OPEN) "" else it.password,
                validationError = WifiQrValidationError.NONE
            )
        }
    }

    fun updateHidden(hidden: Boolean) {
        _uiState.update { it.copy(isHidden = hidden) }
    }

    fun prefillSsidIfAvailable(
        overwriteIfBlankOnly: Boolean = false,
        triggerRefresh: Boolean = true
    ): Boolean {
        if (triggerRefresh) {
            networkMonitor.refresh()
        }
        val snap = networkMonitor.snapshot.value
        if (snap.type == NetworkType.WIFI && snap.operatorOrSsid.isNotBlank()) {
            val shouldApply = !overwriteIfBlankOnly || _uiState.value.ssid.isBlank()
            if (shouldApply) {
                _uiState.update {
                    it.copy(
                        ssid = snap.operatorOrSsid,
                        validationError = WifiQrValidationError.NONE
                    )
                }
            }
            return true
        }
        return false
    }

    fun generateQr() {
        val creds = validateCurrentForm() ?: return
        renderQrFor(creds)
    }

    fun saveCurrentNetworkEncrypted(onSaved: () -> Unit) {
        val creds = validateCurrentForm() ?: return
        renderQrFor(creds)
        viewModelScope.launch {
            savedWifiRepository.saveNetwork(
                ssid = creds.ssid,
                password = creds.password,
                securityType = creds.security.storageKey,
                isHidden = creds.isHidden
            )
            onSaved()
        }
    }

    fun loadSavedNetwork(profile: DecryptedWifiProfile) {
        val sec = WifiSecurityType.fromKey(profile.securityType)
        val creds = WifiQrCredentials(
            ssid = profile.ssid,
            password = profile.password,
            security = sec,
            isHidden = profile.isHidden
        )
        _uiState.update {
            it.copy(
                ssid = profile.ssid,
                password = profile.password,
                security = sec,
                isHidden = profile.isHidden,
                validationError = WifiQrValidationError.NONE
            )
        }
        renderQrFor(creds)
    }

    fun deleteSavedNetwork(id: Long) {
        viewModelScope.launch {
            savedWifiRepository.deleteNetwork(id)
        }
    }

    fun onRawQrScanned(rawText: String) {
        // Ignore duplicate callbacks while join confirmation dialog is already visible
        if (_uiState.value.pendingJoinCreds != null) return
        val parsed = WifiQrCodec.parsePayload(rawText)
        if (parsed != null) {
            _uiState.update {
                it.copy(
                    pendingJoinCreds = parsed,
                    scanError = WifiScanError.NONE
                )
            }
        } else {
            _uiState.update { it.copy(scanError = WifiScanError.NOT_WIFI_QR) }
        }
    }

    fun decodeGalleryImage(context: Context, uri: Uri) {
        viewModelScope.launch {
            val raw = withContext(Dispatchers.IO) {
                WifiQrCodec.decodeQrFromUri(context, uri)
            }
            if (raw == null) {
                _uiState.update { it.copy(scanError = WifiScanError.NO_QR_IN_IMAGE) }
            } else {
                onRawQrScanned(raw)
            }
        }
    }

    fun dismissPendingJoin() {
        _uiState.update { it.copy(pendingJoinCreds = null) }
    }

    fun clearScanError() {
        _uiState.update { it.copy(scanError = WifiScanError.NONE) }
    }

    private fun validateCurrentForm(): WifiQrCredentials? {
        val state = _uiState.value
        val ssid = state.ssid.trim()
        if (ssid.isBlank()) {
            _uiState.update { it.copy(validationError = WifiQrValidationError.EMPTY_SSID) }
            return null
        }
        if (state.security != WifiSecurityType.OPEN && state.password.isEmpty()) {
            _uiState.update { it.copy(validationError = WifiQrValidationError.EMPTY_PASSWORD) }
            return null
        }
        return WifiQrCredentials(
            ssid = ssid,
            password = if (state.security == WifiSecurityType.OPEN) "" else state.password,
            security = state.security,
            isHidden = state.isHidden
        )
    }

    private fun renderQrFor(creds: WifiQrCredentials) {
        viewModelScope.launch {
            val payload = WifiQrCodec.encodePayload(creds)
            val bmp = withContext(Dispatchers.Default) {
                WifiQrCodec.generateQrBitmap(payload, 720)
            }
            _uiState.update {
                it.copy(
                    generatedPayload = payload,
                    generatedBitmap = bmp,
                    generatedSsid = creds.ssid
                )
            }
        }
    }
}
