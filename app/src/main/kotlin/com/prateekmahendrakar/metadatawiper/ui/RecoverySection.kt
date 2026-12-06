package com.prateekmahendrakar.metadatawiper.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.prateekmahendrakar.metadatawiper.R
import com.prateekmahendrakar.metadatawiper.storage.PendingWrite
import com.prateekmahendrakar.metadatawiper.wipe.RecoveryNotice
import com.prateekmahendrakar.metadatawiper.wipe.RecoveryNoticeKind
import com.prateekmahendrakar.metadatawiper.wipe.RecoveryProgress
import com.prateekmahendrakar.metadatawiper.wipe.RecoveryUiState

// Writes a process kill interrupted: progress while one is finished, notices, and copies waiting to be saved.
@Composable
fun RecoverySection(state: RecoveryUiState,
                    isBusy: Boolean,
                    onSaveKeptCopy: (PendingWrite, Uri) -> Unit,
                    onDiscardKeptCopy: (PendingWrite) -> Unit,
                    onDismissNotice: (RecoveryNotice) -> Unit,
                    modifier: Modifier = Modifier) {
    val progress = state.progress
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (progress != null) {
            RecoveryProgressCard(progress)
        }
        state.notices.forEach { notice -> NoticeCard(notice, onDismiss = { onDismissNotice(notice) }) }
        state.unfinishedReplacements.forEach { entry ->
            key(entry.id) {
                UnfinishedReplaceCard(entry,
                                      isBusy,
                                      onSave = { onSaveKeptCopy(entry, it) },
                                      onDiscard = { onDiscardKeptCopy(entry) })
            }
        }
    }
}

@Composable
private fun RecoveryProgressCard(progress: RecoveryProgress) {
    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text = progress.displayName,
                 style = MaterialTheme.typography.titleSmall,
                 maxLines = 1,
                 overflow = TextOverflow.Ellipsis)
            Text(text = stringResource(id = if (progress.isReplacing) R.string.recovery_replacing else R.string.recovery_saving),
                 style = MaterialTheme.typography.bodySmall,
                 color = MaterialTheme.colorScheme.onSurfaceVariant)
            val fraction = progress.fraction
            if (fraction == null) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            } else {
                LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
            }
            Text(text = stringResource(id = R.string.progress_keep_open),
                 style = MaterialTheme.typography.bodySmall,
                 color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun NoticeCard(notice: RecoveryNotice,
                       onDismiss: () -> Unit) {
    val text = when (notice.kind) {
        RecoveryNoticeKind.Finished -> R.string.recovery_finished
        RecoveryNoticeKind.Lost -> R.string.recovery_lost
        RecoveryNoticeKind.Saved -> R.string.recovery_saved
        RecoveryNoticeKind.SaveFailed -> R.string.recovery_save_failed
    }
    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.padding(start = 14.dp, top = 6.dp, end = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(text = stringResource(id = text, notice.displayName),
                 style = MaterialTheme.typography.bodyMedium,
                 modifier = Modifier.weight(1f))
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(id = R.string.recovery_dismiss))
            }
        }
    }
}

@Composable
private fun UnfinishedReplaceCard(entry: PendingWrite,
                                  isBusy: Boolean,
                                  onSave: (Uri) -> Unit,
                                  onDiscard: () -> Unit) {
    val saveLauncher = rememberLauncherForActivityResult(contract = ActivityResultContracts.CreateDocument(entry.mimeType ?: DEFAULT_MIME_TYPE),
                                                         onResult = { uri: Uri? -> uri?.let(onSave) })
    OutlinedCard(modifier = Modifier.fillMaxWidth(),
                 colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.errorContainer,
                                                          contentColor = MaterialTheme.colorScheme.onErrorContainer)) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text = stringResource(id = R.string.recovery_unfinished_title, entry.displayName), style = MaterialTheme.typography.titleSmall)
            Text(text = stringResource(id = R.string.recovery_unfinished_body), style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { saveLauncher.launch(entry.displayName) }, enabled = isBusy == false) {
                    Text(text = stringResource(id = R.string.recovery_save_copy))
                }
                OutlinedButton(onClick = onDiscard, enabled = isBusy == false) {
                    Text(text = stringResource(id = R.string.recovery_discard))
                }
            }
        }
    }
}

private const val DEFAULT_MIME_TYPE = "application/octet-stream"
