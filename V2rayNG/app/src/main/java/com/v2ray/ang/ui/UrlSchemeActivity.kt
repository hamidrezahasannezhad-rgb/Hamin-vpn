package com.v2ray.ang.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.ui.mobile.base.BaseComponentActivity
import com.v2ray.ang.ui.mobile.compose.ConfirmDialog
import com.v2ray.ang.ui.mobile.main.MainActivity
import com.v2ray.ang.vm.UrlSchemeViewModel
import kotlinx.coroutines.launch

/**
 * Imports what another app or a web page sends. HAMIN SECURITY-01: only after the user confirms it in a dialog that
 * names the hosts it would contact; until then nothing is fetched or stored.
 */
class UrlSchemeActivity : BaseComponentActivity() {

    private val viewModel: UrlSchemeViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        observeViewModel()
        viewModel.importFromIntent(intent)
    }

    private fun observeViewModel() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.viewModelEvent.collect { event ->
                    when (event) {
                        is UrlSchemeViewModel.UrlSchemeViewModelEvent.ImportFinished -> {
                            startActivity(Intent(this@UrlSchemeActivity, MainActivity::class.java).apply {
                                if (event.imported) putExtra(AppConfig.EXTRA_REFRESH_AFTER_IMPORT, true)
                            })
                            // HAMIN SECURITY-01: a new subscription the proxy could not download waits for the user's
                            // own choice about a direct download (first setup, before any VPN exists).
                            if (event.directBlockedIds.isNotEmpty()) {
                                DirectFetchConsentActivity.request(this@UrlSchemeActivity, event.directBlockedIds)
                            }
                            finish()
                        }
                    }
                }
            }
        }
    }

    @Composable
    override fun ScreenContent() {
        val pending by viewModel.pending.collectAsState()
        val shown = pending ?: return
        val preview = shown.preview
        val parts = ArrayList<String>()
        if (preview.subscriptionCount > 0) {
            parts += stringResource(
                R.string.external_import_subscriptions,
                preview.subscriptionHosts.joinToString("\n").ifEmpty { "?" }
            )
        }
        if (preview.profileCount > 0) {
            parts += stringResource(
                R.string.external_import_profiles,
                preview.profileCount,
                preview.serverHosts.take(MAX_HOSTS_SHOWN).joinToString("\n").ifEmpty { "?" } +
                    if (preview.serverHosts.size > MAX_HOSTS_SHOWN) "\n…" else ""
            )
        }
        if (preview.otherPayload) parts += stringResource(R.string.external_import_other)
        var confirmed = false
        ConfirmDialog(
            title = stringResource(R.string.external_import_title),
            message = stringResource(R.string.external_import_message, parts.joinToString("\n\n")),
            confirmText = stringResource(R.string.external_import_confirm),
            onConfirm = {
                confirmed = true
                viewModel.confirmImport()
            },
            onDismiss = {
                // ConfirmDialog calls onDismiss after onConfirm too: only a dismissal without confirming cancels.
                if (!confirmed) viewModel.cancelImport()
            }
        )
    }

    private companion object {
        const val MAX_HOSTS_SHOWN = 5
    }
}
