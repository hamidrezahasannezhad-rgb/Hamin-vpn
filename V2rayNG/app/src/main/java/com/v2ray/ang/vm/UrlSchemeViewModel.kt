package com.v2ray.ang.vm

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.viewModelScope
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.handler.AngConfigManager
import com.v2ray.ang.handler.ExternalImportPreview
import com.v2ray.ang.util.LogUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.URLDecoder

/**
 * An import another app or a web page asks for (a v2rayng:// link or a shared text).
 *
 * HAMIN SECURITY-01: nothing is imported on arrival. The text is only parsed, off the main thread, into a
 * [PendingExternalImport] the screen shows with the hosts it names; no network request is made and nothing is stored
 * until the user confirms with [confirmImport]. A subscription the proxy then cannot download is not downloaded
 * directly unless the user agrees to it for this import, see DirectFetchConsentActivity.
 */
class UrlSchemeViewModel(application: Application) : BaseViewModel(application) {

    sealed interface UrlSchemeViewModelEvent : ViewModelEvent {
        data class ImportFinished(val imported: Boolean, val directBlockedIds: List<String> = emptyList()) : UrlSchemeViewModelEvent
    }

    /** HAMIN SECURITY-01: the import waiting for the user's confirmation, with what it would bring. */
    data class PendingExternalImport(val config: String, val preview: ExternalImportPreview)

    private val _pending = MutableStateFlow<PendingExternalImport?>(null)
    val pending: StateFlow<PendingExternalImport?> = _pending.asStateFlow()

    private var handled = false

    /** Reads the import [source] asks for and waits for the user's confirmation; parses only. */
    fun importFromIntent(source: Intent) {
        if (handled) return
        handled = true
        viewModelScope.launch {
            val text = externalImportText(source)
            if (text == null) {
                toastError(R.string.toast_failure)
                _viewModelEvent.send(UrlSchemeViewModelEvent.ImportFinished(false))
                return@launch
            }
            if (text.isEmpty()) {
                _viewModelEvent.send(UrlSchemeViewModelEvent.ImportFinished(false))
                return@launch
            }

            val pending = withContext(Dispatchers.Default) {
                val decoded = try {
                    URLDecoder.decode(text, "UTF-8")
                } catch (e: IllegalArgumentException) {
                    LogUtil.e(AppConfig.TAG, "Malformed encoding in external import", e)
                    return@withContext null
                }
                val fragment = source.data?.fragment.takeIf { source.action == Intent.ACTION_VIEW }
                val config = if (!fragment.isNullOrEmpty() && Uri.parse(decoded).fragment.isNullOrEmpty()) {
                    "$decoded#$fragment"
                } else decoded
                PendingExternalImport(config, AngConfigManager.previewExternalImport(config))
            }
            if (pending == null || pending.preview.isEmpty) {
                toast(R.string.import_subscription_failure)
                _viewModelEvent.send(UrlSchemeViewModelEvent.ImportFinished(false))
                return@launch
            }
            _pending.value = pending
        }
    }

    /** HAMIN SECURITY-01: the user confirmed the import shown: only now is it stored and its new subscriptions fetched. */
    fun confirmImport() {
        val pending = _pending.value ?: return
        _pending.value = null
        viewModelScope.launch {
            var blocked: List<String> = emptyList()
            val imported = withContext(Dispatchers.IO) {
                val (profiles, subscriptions) = AngConfigManager.importBatchConfig(
                    pending.config, "", false, allowDirect = false, onDirectBlocked = { blocked = it }
                )
                profiles > 0 || subscriptions > 0
            }
            toast(if (imported) R.string.import_subscription_success else R.string.import_subscription_failure)
            _viewModelEvent.send(UrlSchemeViewModelEvent.ImportFinished(imported, blocked))
        }
    }

    /** HAMIN SECURITY-01: the user declined: nothing was fetched or stored. */
    fun cancelImport() {
        if (_pending.value == null) return
        _pending.value = null
        viewModelScope.launch { _viewModelEvent.send(UrlSchemeViewModelEvent.ImportFinished(false)) }
    }

    companion object {
        /**
         * The text an import intent carries; "" when it carries none, null for a v2rayng:// link of an unknown kind.
         */
        internal fun externalImportText(source: Intent): String? {
            val uri = source.data
            return when (source.action) {
                Intent.ACTION_SEND -> source.getStringExtra(Intent.EXTRA_TEXT).takeIf { source.type == "text/plain" } ?: ""
                Intent.ACTION_VIEW -> when (uri?.host) {
                    "install-config", "install-sub" -> uri.getQueryParameter("url") ?: ""
                    else -> null
                }

                else -> ""
            }
        }
    }
}
