package com.v2ray.ang.ui.mobile.hamin

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.extension.isComplexType
import com.v2ray.ang.handler.AngConfigManager
import com.v2ray.ang.handler.ImportPreview
import com.v2ray.ang.ui.mobile.main.MainAction
import com.v2ray.ang.ui.mobile.main.component.ImportMenuAction
import com.v2ray.ang.util.Utils
import com.v2ray.ang.vm.MainViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** HAMIN: where an import's text comes from, handed back by the activity (scanner, gallery image, file). */
enum class ImportSource { ScanQr, GalleryQr, File }

/** HAMIN: activity-side actions the tabs need (launchers and screens that live outside Compose). */
interface HaminHost {
    /** Reads text from [source] and hands it to [onText] (null when cancelled or unreadable). */
    fun requestImportText(source: ImportSource, onText: (String?) -> Unit)
    fun addSubscription()
    fun editSubscription(subId: String)
    fun openBackupRestore()
    fun openAbout()
    fun openPrivacyPolicy()
}

/**
 * HAMIN "+" sheet: every import path, with a preview (valid / invalid / duplicate / subscription counts) before
 * anything is stored, a choice of destination group, and an option to skip duplicates.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportSheet(
    mainViewModel: MainViewModel,
    host: HaminHost,
    onAction: (MainAction) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val catalog by mainViewModel.catalogState.collectAsStateWithLifecycle()
    var showManual by remember { mutableStateOf(false) }
    var showPaste by remember { mutableStateOf(false) }
    var pendingText by remember { mutableStateOf<String?>(null) }
    var emptyNotice by remember { mutableStateOf(false) }

    fun receive(text: String?) {
        if (text.isNullOrBlank()) emptyNotice = true else pendingText = text
    }

    pendingText?.let { text ->
        ImportPreviewDialog(
            text = text,
            mainViewModel = mainViewModel,
            existing = catalog.entries.mapNotNull { e -> e.profile.takeIf { !it.configType.isComplexType() }?.duplicateIdentity() }.toSet(),
            subscriptions = catalog.subscriptions.map { it.id to it.name },
            onDone = { pendingText = null; onDismiss() },
            onCancel = { pendingText = null },
        )
    }

    if (emptyNotice) {
        AlertDialog(
            onDismissRequest = { emptyNotice = false },
            containerColor = HaminColors.SheetBackground,
            text = { Text(stringResource(R.string.hamin_import_nothing), color = HaminColors.TextSecondary) },
            confirmButton = { TextButton(onClick = { emptyNotice = false }) { Text(stringResource(R.string.action_ok), color = HaminColors.Teal) } }
        )
    }

    if (showPaste) {
        var value by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showPaste = false },
            containerColor = HaminColors.SheetBackground,
            title = { Text(stringResource(R.string.hamin_import_multiple), color = HaminColors.TextPrimary) },
            text = {
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it },
                    placeholder = { Text(stringResource(R.string.hamin_import_paste_hint)) },
                    minLines = 4,
                    maxLines = 10,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = HaminColors.TextPrimary,
                        unfocusedTextColor = HaminColors.TextPrimary,
                        focusedBorderColor = HaminColors.Teal,
                        unfocusedBorderColor = HaminColors.GlassBorder,
                        cursorColor = HaminColors.Teal
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = { showPaste = false; receive(value) }) { Text(stringResource(R.string.hamin_import_check), color = HaminColors.Teal) }
            },
            dismissButton = {
                TextButton(onClick = { showPaste = false }) { Text(stringResource(R.string.action_cancel), color = HaminColors.TextSecondary) }
            }
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = HaminColors.SheetBackground,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 620.dp)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp)
        ) {
            Text(
                text = stringResource(R.string.hamin_import_title),
                color = HaminColors.TextPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
            )
            if (!showManual) {
                HaminListRow(R.drawable.ic_copy, stringResource(R.string.hamin_import_clipboard)) {
                    receive(runCatching { Utils.getClipboard(context) }.getOrNull())
                }
                HaminListRow(R.drawable.ic_qu_scan_24dp, stringResource(R.string.hamin_import_scan_qr)) {
                    host.requestImportText(ImportSource.ScanQr) { receive(it) }
                }
                HaminListRow(R.drawable.ic_image_24dp, stringResource(R.string.hamin_import_gallery_qr)) {
                    host.requestImportText(ImportSource.GalleryQr) { receive(it) }
                }
                HaminListRow(R.drawable.ic_file_24dp, stringResource(R.string.hamin_import_file)) {
                    host.requestImportText(ImportSource.File) { receive(it) }
                }
                HaminListRow(R.drawable.ic_description_24dp, stringResource(R.string.hamin_import_multiple)) {
                    showPaste = true
                }
                HaminListRow(R.drawable.ic_subscriptions_24dp, stringResource(R.string.hamin_import_subscription)) {
                    onDismiss()
                    host.addSubscription()
                }
                HaminListRow(R.drawable.ic_edit_24dp, stringResource(R.string.hamin_import_manual)) {
                    showManual = true
                }
                HaminListRow(R.drawable.ic_restore_24dp, stringResource(R.string.hamin_import_restore_backup)) {
                    onDismiss()
                    host.openBackupRestore()
                }
            } else {
                TextButton(onClick = { showManual = false }, modifier = Modifier.padding(horizontal = 8.dp)) {
                    Text("← " + stringResource(R.string.hamin_back), color = HaminColors.Teal)
                }
                ImportMenuAction.entries.filter { it.action is MainAction.ImportManually }.forEach { item ->
                    HaminListRow(R.drawable.ic_add_24dp, stringResource(item.labelRes)) {
                        onDismiss()
                        onAction(item.action)
                    }
                }
            }
        }
    }
}

@Composable
private fun ImportPreviewDialog(
    text: String,
    mainViewModel: MainViewModel,
    existing: Set<ProfileItem>,
    subscriptions: List<Pair<String, String>>,
    onDone: () -> Unit,
    onCancel: () -> Unit,
) {
    var preview by remember(text) { mutableStateOf<ImportPreview?>(null) }
    LaunchedEffect(text) {
        preview = withContext(Dispatchers.Default) {
            runCatching { AngConfigManager.previewBatchConfig(text, existing) }.getOrDefault(ImportPreview())
        }
    }
    var target by remember { mutableStateOf(AppConfig.DEFAULT_SUBSCRIPTION_ID) }
    var targetMenu by remember { mutableStateOf(false) }
    val targets = remember(subscriptions) {
        val list = subscriptions.toMutableList()
        if (list.none { it.first == AppConfig.DEFAULT_SUBSCRIPTION_ID }) list.add(0, AppConfig.DEFAULT_SUBSCRIPTION_ID to "Default")
        list
    }
    val p = preview
    AlertDialog(
        onDismissRequest = onCancel,
        containerColor = HaminColors.SheetBackground,
        title = { Text(stringResource(R.string.hamin_import_preview_title), color = HaminColors.TextPrimary) },
        text = {
            Column {
                if (p == null) {
                    Text(stringResource(R.string.hamin_checking), color = HaminColors.TextSecondary)
                } else if (p.isEmpty) {
                    Text(stringResource(R.string.hamin_import_nothing), color = HaminColors.TextSecondary)
                } else {
                    Text(stringResource(R.string.hamin_import_valid, p.valid), color = HaminColors.Success)
                    Text(stringResource(R.string.hamin_import_duplicates, p.duplicates), color = HaminColors.Warning)
                    Text(stringResource(R.string.hamin_import_invalid, p.invalid), color = HaminColors.Danger)
                    if (p.subscriptions > 0) Text(stringResource(R.string.hamin_import_subs, p.subscriptions), color = HaminColors.Ice)
                    if (p.otherPayload) Text(stringResource(R.string.hamin_import_other), color = HaminColors.Ice)
                    if (p.valid + p.duplicates > 0 || p.otherPayload) {
                        Spacer(Modifier.height(10.dp))
                        Text(stringResource(R.string.hamin_import_target), color = HaminColors.TextSecondary, fontSize = 12.sp)
                        TextButton(onClick = { targetMenu = true }) {
                            Text(targets.firstOrNull { it.first == target }?.second ?: "Default", color = HaminColors.Teal)
                        }
                        DropdownMenu(expanded = targetMenu, onDismissRequest = { targetMenu = false }) {
                            targets.forEach { (id, name) ->
                                DropdownMenuItem(text = { Text(name.ifBlank { "—" }) }, onClick = { target = id; targetMenu = false })
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (p != null && !p.isEmpty) {
                Column {
                    if (p.duplicates > 0 && p.valid > 0) {
                        TextButton(onClick = {
                            val filtered = AngConfigManager.withoutDuplicateLinks(text, existing) ?: text
                            mainViewModel.importConfigText(filtered, target)
                            onDone()
                        }) { Text(stringResource(R.string.hamin_import_new_only, p.valid), color = HaminColors.Teal) }
                    }
                    if (p.valid + p.duplicates + p.subscriptions > 0 || p.otherPayload) {
                        TextButton(onClick = {
                            mainViewModel.importConfigText(text, target)
                            onDone()
                        }) { Text(stringResource(R.string.hamin_import_all), color = HaminColors.Teal) }
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel) { Text(stringResource(R.string.action_cancel), color = HaminColors.TextSecondary) }
        }
    )
}
