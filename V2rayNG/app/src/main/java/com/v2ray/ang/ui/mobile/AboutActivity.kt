package com.v2ray.ang.ui.mobile

import android.content.Intent
import android.os.Bundle
import android.webkit.WebView
import androidx.activity.viewModels
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.v2ray.ang.R
import com.v2ray.ang.ui.TranslatorsActivity
import com.v2ray.ang.ui.mobile.base.BaseComponentActivity
import com.v2ray.ang.ui.mobile.hamin.GlassCard
import com.v2ray.ang.ui.mobile.hamin.HaminColors
import com.v2ray.ang.ui.mobile.hamin.HaminListRow
import com.v2ray.ang.ui.mobile.hamin.HaminSectionLabel
import com.v2ray.ang.vm.AboutViewModel

/**
 * HAMIN About page: brand, version name/code, build number, core versions, What's new, Privacy policy and Open-source
 * licenses (with the attribution GPL-3.0 / AGPL-3.0 require). No update check or support link is shown until a real
 * target exists (see KNOWN_ISSUES.md).
 */
class AboutActivity : BaseComponentActivity() {

    private val viewModel: AboutViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
    }

    @Composable
    override fun ScreenContent() {
        AboutScreen(
            viewModel = viewModel,
            onBackClick = { finish() },
            onPrivacyClick = { startActivity(Intent(this, PrivacyPolicyActivity::class.java)) },
            onTranslatorsClick = { startActivity(Intent(this, TranslatorsActivity::class.java)) }
        )
    }
}

@Composable
fun HaminScreenScaffold(title: String, onBackClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(HaminColors.backgroundBrush)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBars)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBackClick) {
                    Icon(painterResource(R.drawable.ic_arrow_back_24dp), stringResource(R.string.hamin_back), tint = HaminColors.TextPrimary)
                }
                Text(title, color = HaminColors.TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            }
            content()
        }
    }
}

@Composable
fun AboutScreen(
    viewModel: AboutViewModel,
    onBackClick: () -> Unit,
    onPrivacyClick: () -> Unit,
    onTranslatorsClick: () -> Unit,
) {
    var showWhatsNew by rememberSaveable { mutableStateOf(false) }
    var showLicenses by rememberSaveable { mutableStateOf(false) }
    var showLibraryLicenses by rememberSaveable { mutableStateOf(false) }

    HaminScreenScaffold(title = stringResource(R.string.hamin_about_title), onBackClick = onBackClick) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(12.dp))
            Image(painter = painterResource(R.drawable.h_glass), contentDescription = null, modifier = Modifier.size(96.dp))
            Spacer(Modifier.height(10.dp))
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("HAMIN VPN", color = HaminColors.TextPrimary, fontSize = 26.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                    Text("AURORA EDITION", color = HaminColors.Teal, fontSize = 13.sp, letterSpacing = 3.sp)
                    Spacer(Modifier.height(4.dp))
                    Text("Powered by HAMIN AI", color = HaminColors.TextSecondary, fontSize = 12.sp)
                    Spacer(Modifier.height(6.dp))
                    Text("HAMIN VPN Aurora ${viewModel.versionName}", color = HaminColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                }
            }

            HaminSectionLabel(stringResource(R.string.hamin_about_version_section), modifier = Modifier.fillMaxWidth())
            GlassCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                InfoLine(stringResource(R.string.hamin_about_version_name), viewModel.versionName)
                InfoLine(stringResource(R.string.hamin_about_version_code), viewModel.versionCode)
                InfoLine(stringResource(R.string.hamin_about_build_number), viewModel.buildNumber)
                InfoLine(stringResource(R.string.hamin_about_app_id), viewModel.appIdText)
            }

            HaminSectionLabel(stringResource(R.string.hamin_about_cores_section), modifier = Modifier.fillMaxWidth())
            GlassCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                viewModel.coreVersions.forEach { (name, version) -> InfoLine(name, version) }
            }

            HaminSectionLabel(stringResource(R.string.hamin_settings_about), modifier = Modifier.fillMaxWidth())
            GlassCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
                HaminListRow(R.drawable.ic_description_24dp, stringResource(R.string.hamin_whats_new_title)) { showWhatsNew = true }
                HaminListRow(R.drawable.ic_privacy_24dp, stringResource(R.string.hamin_privacy_title)) { onPrivacyClick() }
                HaminListRow(R.drawable.license_24px, stringResource(R.string.hamin_licenses_title)) { showLicenses = true }
            }
        }
    }

    if (showWhatsNew) {
        TextDialog(
            title = stringResource(R.string.hamin_whats_new_title),
            body = stringResource(R.string.hamin_whats_new_body),
            onDismiss = { showWhatsNew = false }
        )
    }

    if (showLicenses) {
        AlertDialog(
            onDismissRequest = { showLicenses = false },
            containerColor = HaminColors.SheetBackground,
            title = { Text(stringResource(R.string.hamin_licenses_title), color = HaminColors.TextPrimary) },
            text = {
                Column(modifier = Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Text(HAMIN_ATTRIBUTIONS, color = HaminColors.TextSecondary, fontSize = 12.sp)
                    }
                    Spacer(Modifier.height(10.dp))
                    TextButton(onClick = { showLibraryLicenses = true }) {
                        Text(stringResource(R.string.hamin_licenses_libraries), color = HaminColors.Teal)
                    }
                    TextButton(onClick = onTranslatorsClick) {
                        Text(stringResource(R.string.title_translators), color = HaminColors.Teal)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showLicenses = false }) { Text(stringResource(R.string.action_ok), color = HaminColors.Teal) }
            }
        )
    }

    if (showLibraryLicenses) {
        AlertDialog(
            onDismissRequest = { showLibraryLicenses = false },
            title = { Text(stringResource(R.string.hamin_licenses_libraries)) },
            text = {
                AndroidView(
                    factory = { ctx -> WebView(ctx).apply { loadUrl("file:///android_asset/open_source_licenses.html") } },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 300.dp)
                )
            },
            confirmButton = {
                TextButton(onClick = { showLibraryLicenses = false }) { Text(stringResource(R.string.action_ok)) }
            },
            modifier = Modifier.padding(bottom = 60.dp)
        )
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = HaminColors.TextSecondary, fontSize = 13.sp, modifier = Modifier.weight(1f))
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Text(value, color = HaminColors.TextPrimary, fontSize = 13.sp, textAlign = TextAlign.End, modifier = Modifier.padding(start = 12.dp))
        }
    }
}

@Composable
fun TextDialog(title: String, body: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = HaminColors.SheetBackground,
        title = { Text(title, color = HaminColors.TextPrimary) },
        text = {
            Column(modifier = Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                Text(body, color = HaminColors.TextSecondary, fontSize = 13.sp)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_ok), color = HaminColors.Teal) }
        }
    )
}

/**
 * Attribution of the open-source projects HAMIN VPN is built from, as their licences require. HAMIN VPN as a whole is
 * distributed under GPL-3.0 (inherited from v2rayNG / PattNG); the Aether core is AGPL-3.0. Kept in English, as licence
 * texts are.
 */
private const val HAMIN_ATTRIBUTIONS = """HAMIN VPN is free software under the GNU General Public License v3.0 (GPL-3.0). It is a modified version of the following projects; their copyright notices and licences apply:

• v2rayNG — Copyright 2dust and contributors — GPL-3.0 — github.com/2dust/v2rayNG
• PattNG (v2rayNG fork) — Copyright patterniha and contributors — GPL-3.0
• Xray-core (patched fork, built from source) — Project X / XTLS and contributors — MPL-2.0 — github.com/XTLS/Xray-core
• AndroidLibXrayLite (libv2ray) — 2dust, patterniha and contributors — licence: see github.com/2dust/AndroidLibXrayLite
• Aether core — CluvexStudio and contributors — AGPL-3.0 — source: github.com/CluvexStudio/aether
• hev-socks5-tunnel — heiher — MIT
• Psiphon tunnel core — Psiphon Inc. — GPL-3.0
• lyrebird (Tor pluggable transports) — The Tor Project and contributors — BSD licence
• Geo data: Loyalsoldier/v2ray-rules-dat, FDeghy Iran rules — see their repositories

The complete corresponding source code of this build is available from the HAMIN VPN maintainer on request, as GPL-3.0 section 6 requires. Library licences of the Android components are listed below."""
