package com.v2ray.ang.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.lifecycleScope
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.extension.toastError
import com.v2ray.ang.extension.toastSuccess
import com.v2ray.ang.handler.AngConfigManager
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.helper.MessageHelper
import com.v2ray.ang.ui.mobile.base.BaseComponentActivity
import com.v2ray.ang.ui.mobile.compose.ConfirmDialog
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.SubscriptionUrlPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * HAMIN SECURITY-01: asks the user, for one operation, whether subscriptions the proxy could not download may be
 * downloaded directly, without the VPN. A direct download shows the subscription server the device's own address and
 * lets the network see which server is contacted, so it never happens on its own: it is off by default and this
 * dialog, naming the hosts, is the only way to allow it, for the subscriptions listed here and this time only.
 * It keeps the first setup possible: before any VPN exists there is no proxy to download through.
 */
class DirectFetchConsentActivity : BaseComponentActivity() {

    private var hosts by mutableStateOf<List<String>?>(null)
    private var subIds: List<String> = emptyList()
    private var working = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        subIds = intent.getStringArrayExtra(EXTRA_SUB_IDS)?.toList().orEmpty()
        if (subIds.isEmpty()) {
            finish()
            return
        }
        lifecycleScope.launch {
            val found = withContext(Dispatchers.IO) {
                val wanted = subIds.toSet()
                MmkvManager.decodeSubscriptions()
                    .filter { it.guid in wanted }
                    .mapNotNull { SubscriptionUrlPolicy.displayHost(it.subscription.url) }
                    .distinct()
            }
            if (found.isEmpty()) finish() else hosts = found
        }
    }

    private fun fetchDirectly() {
        if (working) return
        working = true
        hosts = null
        val ids = subIds
        val app = applicationContext
        lifecycleScope.launch {
            val result = withContext(NonCancellable + Dispatchers.IO) {
                try {
                    AngConfigManager.updateNewSubscriptions(ids, allowDirect = true)
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "Direct subscription download failed", e)
                    null
                }
            }
            if (result != null && result.configCount > 0) {
                MessageHelper.sendMsg2UI(app, AppConfig.MSG_SERVERS_CHANGED, "")
                app.toastSuccess(R.string.toast_success)
            } else {
                app.toastError(R.string.toast_failure)
            }
            finish()
        }
    }

    @Composable
    override fun ScreenContent() {
        val shown = hosts ?: return
        var confirmed = false
        ConfirmDialog(
            title = stringResource(R.string.direct_fetch_title),
            message = stringResource(R.string.direct_fetch_message, shown.joinToString("\n")),
            confirmText = stringResource(R.string.direct_fetch_confirm),
            onConfirm = {
                confirmed = true
                fetchDirectly()
            },
            onDismiss = {
                // ConfirmDialog calls onDismiss after onConfirm too: only a dismissal without confirming ends here.
                if (!confirmed && !working) finish()
            }
        )
    }

    companion object {
        private const val EXTRA_SUB_IDS = "${AppConfig.ANG_PACKAGE}.extra.DIRECT_FETCH_SUB_IDS"

        /** Asks the user about a direct download of the subscriptions of [subIds]; nothing happens without a yes. */
        fun request(context: Context, subIds: List<String>) {
            if (subIds.isEmpty()) return
            try {
                context.startActivity(Intent(context, DirectFetchConsentActivity::class.java).apply {
                    putExtra(EXTRA_SUB_IDS, subIds.distinct().toTypedArray())
                    if (context !is android.app.Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                })
            } catch (e: Exception) {
                // Refused, as from the background: the subscriptions stay stored and can be updated later.
                LogUtil.e(AppConfig.TAG, "Could not ask about a direct subscription download", e)
            }
        }
    }
}
