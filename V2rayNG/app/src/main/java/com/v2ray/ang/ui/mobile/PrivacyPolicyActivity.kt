package com.v2ray.ang.ui.mobile

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v2ray.ang.R
import com.v2ray.ang.ui.mobile.base.BaseComponentActivity
import com.v2ray.ang.ui.mobile.hamin.GlassCard
import com.v2ray.ang.ui.mobile.hamin.HaminColors

/** HAMIN privacy policy: a factual description of what this build stores and which requests it makes. */
class PrivacyPolicyActivity : BaseComponentActivity() {
    @Composable
    override fun ScreenContent() {
        HaminScreenScaffold(title = stringResource(R.string.hamin_privacy_title), onBackClick = { finish() }) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(16.dp)
            ) {
                GlassCard {
                    Text(stringResource(R.string.hamin_privacy_body), color = HaminColors.TextSecondary, fontSize = 14.sp)
                }
            }
        }
    }
}
