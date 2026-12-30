package com.v2ray.ang.ui.mobile

import android.content.Intent
import android.os.Bundle
import androidx.activity.viewModels
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.v2ray.ang.AppConfig
import com.v2ray.ang.BuildConfig
import com.v2ray.ang.R
import com.v2ray.ang.dto.entities.WebDavConfig
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.ui.mobile.base.HelperBaseComponentActivity
import com.v2ray.ang.ui.mobile.compose.AppTopBar
import com.v2ray.ang.ui.mobile.compose.ConfirmDialog
import com.v2ray.ang.ui.mobile.compose.DeleteConfirmDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import com.v2ray.ang.ui.mobile.compose.InputDialog
import com.v2ray.ang.ui.mobile.compose.InputField
import com.v2ray.ang.ui.mobile.compose.NavigationBarsSpacer
import com.v2ray.ang.ui.mobile.compose.SelectListDialog
import com.v2ray.ang.ui.mobile.compose.SettingsMenuItem
import com.v2ray.ang.vm.BackupViewModel
import com.v2ray.ang.hamin.v3.backup.PasswordStrength
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.foundation.layout.fillMaxWidth
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.File

enum class BackupLocation(@StringRes val labelRes: Int) {
    Local(R.string.backup_location_local),
    WebDav(R.string.backup_location_webdav)
}

/** HAMIN: where a backup that is waiting for the password choice goes. */
enum class BackupTarget { Local, WebDav, Share }

class BackupActivity : HelperBaseComponentActivity() {

    private val viewModel: BackupViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        observeViewModel()
        viewModel.refreshSafetyBackupState()
    }

    private fun observeViewModel() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.viewModelEvent.collect { event ->
                    when (event) {
                        is BackupViewModel.BackupViewModelEvent.ShareFile -> {
                            handleShareFile(event.filePath)
                        }

                        is BackupViewModel.BackupViewModelEvent.RestoreSuccess -> {
                            SettingsManager.initApp(this@BackupActivity)
                        }

                        else -> {}
                    }
                }
            }
        }
    }

    @Composable
    override fun ScreenContent() {
        BackupScreen(
            isLoadingState = viewModel.isLoading,
            webDavConfigState = viewModel.webDavConfig,
            onBackup = { target, password ->
                // [password] is a fresh array owned from here on; the view model wipes it when done.
                when (target) {
                    BackupTarget.Local -> backupViaLocal(password)
                    BackupTarget.WebDav -> viewModel.backupViaWebDav(cacheDir, getString(R.string.app_name), password)
                    BackupTarget.Share -> viewModel.shareBackup(cacheDir, getString(R.string.app_name), password)
                }
            },
            encryptedRestoreState = viewModel.encryptedRestore,
            onUnlockRestore = { password -> viewModel.unlockEncryptedRestore(cacheDir, password) },
            onCancelUnlock = { viewModel.cancelEncryptedRestore() },
            onRestoreOptionSelected = { location ->
                when (location) {
                    BackupLocation.Local -> restoreViaLocal()
                    BackupLocation.WebDav -> viewModel.previewRestoreViaWebDav(cacheDir)
                }
            },
            restorePreviewState = viewModel.restorePreview,
            hasSafetyBackupState = viewModel.hasSafetyBackup,
            onConfirmRestore = { viewModel.confirmRestore(cacheDir) },
            onCancelRestore = { viewModel.cancelRestore() },
            onUndoRestore = { viewModel.restoreSafetyBackup(cacheDir) },
            onCleanupProfiles = viewModel::cleanupProfileStorage,
            onWebDavSave = { config -> viewModel.saveWebDavConfig(config) },
            onBackClick = { finish() }
        )
    }

    private fun handleShareFile(filePath: String) {
        startActivity(
            Intent.createChooser(
                Intent(Intent.ACTION_SEND).setType(if (filePath.endsWith(BackupViewModel.ENCRYPTED_EXTENSION)) "application/octet-stream" else "application/zip")
                    .setFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    .putExtra(
                        Intent.EXTRA_STREAM,
                        FileProvider.getUriForFile(
                            this,
                            BuildConfig.APPLICATION_ID + ".cache",
                            File(filePath)
                        )
                    ),
                getString(R.string.title_configuration_share)
            )
        )
    }

    private fun backupViaLocal(password: CharArray?) {
        val appName = getString(R.string.app_name)
        val defaultFileName = viewModel.generateBackupFileName(appName, encrypted = password != null)

        launchCreateDocument(defaultFileName) { uri ->
            if (uri != null) {
                viewModel.exportBackupToUri(cacheDir, appName, uri, password)
            } else {
                password?.fill('\u0000')
            }
        }
    }

    private fun restoreViaLocal() {
        launchFileChooser { uri ->
            if (uri != null) {
                viewModel.previewRestoreFromUri(cacheDir, uri)
            }
        }
    }
}

@Composable
fun BackupScreen(
    isLoadingState: StateFlow<Boolean>,
    webDavConfigState: StateFlow<WebDavConfig?>,
    onBackup: (BackupTarget, CharArray?) -> Unit,
    encryptedRestoreState: StateFlow<BackupViewModel.EncryptedRestore?>,
    onUnlockRestore: (CharArray) -> Unit,
    onCancelUnlock: () -> Unit,
    onRestoreOptionSelected: (BackupLocation) -> Unit,
    restorePreviewState: StateFlow<BackupViewModel.RestorePreview?>,
    hasSafetyBackupState: StateFlow<Boolean>,
    onConfirmRestore: () -> Unit,
    onCancelRestore: () -> Unit,
    onUndoRestore: () -> Unit,
    onCleanupProfiles: () -> Unit,
    onWebDavSave: (WebDavConfig) -> Unit,
    onBackClick: () -> Unit
) {
    val isLoading by isLoadingState.collectAsState()
    val currentWebDavConfig by webDavConfigState.collectAsState()
    val restorePreview by restorePreviewState.collectAsState()
    val hasSafetyBackup by hasSafetyBackupState.collectAsState()
    var showUndoDialog by remember { mutableStateOf(false) }
    var showBackupDialog by remember { mutableStateOf(false) }
    var showRestoreDialog by remember { mutableStateOf(false) }
    var showCleanupDialog by remember { mutableStateOf(false) }
    var showWebDavDialog by remember { mutableStateOf(false) }
    var protectTarget by remember { mutableStateOf<BackupTarget?>(null) }
    val encryptedRestore by encryptedRestoreState.collectAsState()

    val webDavSummary = currentWebDavConfig?.baseUrl

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            AppTopBar(
                title = stringResource(R.string.title_configuration_backup_restore),
                onBackClick = onBackClick,
                isLoading = isLoading
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
        ) {
            SettingsMenuItem(
                icon = painterResource(R.drawable.ic_backup_24dp),
                title = stringResource(R.string.title_configuration_backup),
                onClick = { showBackupDialog = true }
            )
            SettingsMenuItem(
                icon = painterResource(R.drawable.ic_share_24dp),
                title = stringResource(R.string.title_configuration_share),
                onClick = { protectTarget = BackupTarget.Share }
            )
            SettingsMenuItem(
                icon = painterResource(R.drawable.ic_restore_24dp),
                title = stringResource(R.string.title_configuration_restore),
                onClick = { showRestoreDialog = true }
            )
            if (hasSafetyBackup) {
                SettingsMenuItem(
                    icon = painterResource(R.drawable.ic_restore_24dp),
                    title = stringResource(R.string.hamin_backup_undo_title),
                    subtitle = stringResource(R.string.hamin_backup_undo_desc),
                    onClick = { showUndoDialog = true }
                )
            }
            Text(
                text = stringResource(R.string.hamin_backup_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
            SettingsMenuItem(
                icon = painterResource(R.drawable.ic_delete_24dp),
                title = stringResource(R.string.title_profile_storage_cleanup),
                subtitle = stringResource(R.string.summary_profile_storage_cleanup),
                onClick = { showCleanupDialog = true }
            )
            Spacer(modifier = Modifier.height(16.dp))
            SettingsMenuItem(
                icon = painterResource(R.drawable.ic_settings_24dp),
                title = stringResource(R.string.title_webdav_config_setting),
                subtitle = webDavSummary,
                onClick = { showWebDavDialog = true }
            )
            NavigationBarsSpacer()
        }
    }

    if (showBackupDialog) {
        SelectListDialog(
            title = stringResource(R.string.title_configuration_backup),
            options = BackupLocation.entries,
            optionText = { stringResource(it.labelRes) },
            onSelected = { location ->
                showBackupDialog = false
                protectTarget = if (location == BackupLocation.Local) BackupTarget.Local else BackupTarget.WebDav
            },
            onDismiss = { showBackupDialog = false }
        )
    }
    if (showRestoreDialog) {
        SelectListDialog(
            title = stringResource(R.string.title_configuration_restore),
            options = BackupLocation.entries,
            optionText = { stringResource(it.labelRes) },
            onSelected = { location ->
                showRestoreDialog = false
                onRestoreOptionSelected(location)
            },
            onDismiss = { showRestoreDialog = false }
        )
    }
    protectTarget?.let { target ->
        BackupPasswordDialog(
            onEncrypt = { password ->
                protectTarget = null
                onBackup(target, password)
            },
            onPlain = {
                protectTarget = null
                onBackup(target, null)
            },
            onDismiss = { protectTarget = null },
        )
    }
    encryptedRestore?.let { pending ->
        UnlockBackupDialog(
            wrongPassword = pending.wrongPassword,
            onUnlock = onUnlockRestore,
            onDismiss = onCancelUnlock,
        )
    }
    restorePreview?.let { preview ->
        ConfirmDialog(
            title = stringResource(R.string.hamin_backup_preview_title),
            message = stringResource(
                R.string.hamin_backup_preview_message,
                preview.profiles,
                preview.subscriptions,
                if (preview.hasSettings) stringResource(R.string.hamin_yes) else stringResource(R.string.hamin_no),
                preview.files.joinToString(", ")
            ),
            confirmText = stringResource(R.string.title_configuration_restore),
            onConfirm = onConfirmRestore,
            onDismiss = onCancelRestore
        )
    }
    if (showUndoDialog) {
        ConfirmDialog(
            title = stringResource(R.string.hamin_backup_undo_title),
            message = stringResource(R.string.hamin_backup_undo_confirm),
            onConfirm = onUndoRestore,
            onDismiss = { showUndoDialog = false }
        )
    }
    if (showCleanupDialog) {
        DeleteConfirmDialog(
            message = stringResource(R.string.message_profile_storage_cleanup),
            onConfirm = onCleanupProfiles,
            onDismiss = { showCleanupDialog = false }
        )
    }
    if (showWebDavDialog) {
        WebDavInputDialog(
            initialConfig = currentWebDavConfig,
            onSave = {
                showWebDavDialog = false
                onWebDavSave(it)
            },
            onDismiss = { showWebDavDialog = false }
        )
    }
}

@Composable
private fun WebDavInputDialog(
    initialConfig: WebDavConfig?,
    onSave: (WebDavConfig) -> Unit,
    onDismiss: () -> Unit
) {
    var url by remember { mutableStateOf(initialConfig?.baseUrl ?: "") }
    var username by remember { mutableStateOf(initialConfig?.username ?: "") }
    var password by remember { mutableStateOf(initialConfig?.password ?: "") }
    var remotePath by remember { mutableStateOf(initialConfig?.remoteBasePath ?: "/") }

    val fields = listOf(
        InputField(
            label = stringResource(R.string.title_webdav_url),
            value = url
        ),
        InputField(
            label = stringResource(R.string.title_webdav_user),
            value = username
        ),
        InputField(
            label = stringResource(R.string.title_webdav_pass),
            value = password,
            visualTransformation = VisualTransformation.None
        ),
        InputField(
            label = stringResource(R.string.title_webdav_remote_path),
            value = remotePath
        )
    )

    InputDialog(
        title = stringResource(R.string.title_webdav_config_setting),
        fields = fields,
        onFieldChange = { index, value ->
            when (index) {
                0 -> url = value
                1 -> username = value
                2 -> password = value
                3 -> remotePath = value
            }
        },
        confirmText = stringResource(R.string.menu_item_save_config),
        dismissText = stringResource(R.string.action_cancel),
        onConfirm = {
            onSave(
                WebDavConfig(
                    baseUrl = url.trim(),
                    username = username.trim().ifEmpty { null },
                    password = password,
                    remoteBasePath = remotePath.trim().ifEmpty { AppConfig.WEBDAV_BACKUP_DIR }
                )
            )
        },
        onDismiss = onDismiss
    )
}

/**
 * HAMIN: password and confirmation for an encrypted backup, with a local strength hint and the "cannot be recovered"
 * note. The text fields hold Strings (Compose state); the array handed out is a fresh copy the receiver wipes.
 */
@Composable
private fun BackupPasswordDialog(
    onEncrypt: (CharArray) -> Unit,
    onPlain: () -> Unit,
    onDismiss: () -> Unit,
) {
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    val chars = password.toCharArray()
    val strength = PasswordStrength.estimate(chars)
    chars.fill('\u0000')
    val matches = password == confirm
    val canEncrypt = strength != PasswordStrength.Level.TooShort && matches
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.hamin_backup_protect_title)) },
        text = {
            Column {
                Text(stringResource(R.string.hamin_backup_protect_message), style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text(stringResource(R.string.hamin_backup_password)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = when (strength) {
                        PasswordStrength.Level.TooShort -> stringResource(R.string.hamin_backup_strength_too_short, PasswordStrength.MIN_LENGTH)
                        PasswordStrength.Level.Weak -> stringResource(R.string.hamin_backup_strength_weak)
                        PasswordStrength.Level.Fair -> stringResource(R.string.hamin_backup_strength_fair)
                        PasswordStrength.Level.Strong -> stringResource(R.string.hamin_backup_strength_strong)
                    },
                    color = when (strength) {
                        PasswordStrength.Level.TooShort, PasswordStrength.Level.Weak -> MaterialTheme.colorScheme.error
                        PasswordStrength.Level.Fair -> MaterialTheme.colorScheme.onSurfaceVariant
                        PasswordStrength.Level.Strong -> MaterialTheme.colorScheme.primary
                    },
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 4.dp),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = confirm,
                    onValueChange = { confirm = it },
                    label = { Text(stringResource(R.string.hamin_backup_password_confirm)) },
                    singleLine = true,
                    isError = confirm.isNotEmpty() && !matches,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (confirm.isNotEmpty() && !matches) {
                    Text(
                        stringResource(R.string.hamin_backup_password_mismatch),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(enabled = canEncrypt, onClick = {
                val out = password.toCharArray()
                password = ""
                confirm = ""
                onEncrypt(out)
            }) { Text(stringResource(R.string.hamin_backup_encrypt)) }
        },
        dismissButton = {
            Row {
                TextButton(onClick = {
                    password = ""
                    confirm = ""
                    onPlain()
                }) { Text(stringResource(R.string.hamin_backup_no_password)) }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
            }
        },
    )
}

/** HAMIN: asks for the password of an encrypted backup; a wrong one shows a clear error and restores nothing. */
@Composable
private fun UnlockBackupDialog(
    wrongPassword: Boolean,
    onUnlock: (CharArray) -> Unit,
    onDismiss: () -> Unit,
) {
    var password by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.hamin_backup_unlock_title)) },
        text = {
            Column {
                Text(stringResource(R.string.hamin_backup_unlock_message), style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text(stringResource(R.string.hamin_backup_password)) },
                    singleLine = true,
                    isError = wrongPassword,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (wrongPassword) {
                    Text(
                        stringResource(R.string.hamin_backup_wrong_password),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(enabled = password.isNotEmpty(), onClick = {
                val out = password.toCharArray()
                password = ""
                onUnlock(out)
            }) { Text(stringResource(R.string.hamin_backup_unlock)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}
