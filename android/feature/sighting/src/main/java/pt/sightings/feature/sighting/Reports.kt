package pt.sightings.feature.sighting

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import pt.sightings.core.data.model.ReportReason

/** A warning shows once this many people gave the same reason, so one person alone can't brand a post. */
internal const val REPORT_WARNING_AT = 2

/** The reasons enough people agree on, in a fixed order, with how many gave each. */
internal fun reportWarnings(counts: Map<ReportReason, Int>): List<Pair<ReportReason, Int>> =
    ReportReason.entries.mapNotNull { reason ->
        counts[reason]?.takeIf { it >= REPORT_WARNING_AT }?.let { count -> reason to count }
    }

@StringRes
private fun ReportReason.labelRes(): Int = when (this) {
    ReportReason.INAPPROPRIATE -> R.string.report_reason_inappropriate
    ReportReason.WRONG_LOCATION -> R.string.report_reason_wrong_location
    ReportReason.WRONG_CATEGORY -> R.string.report_reason_wrong_category
    ReportReason.SPAM -> R.string.report_reason_spam
}

@StringRes
private fun ReportReason.warningRes(): Int = when (this) {
    ReportReason.INAPPROPRIATE -> R.string.report_warning_inappropriate
    ReportReason.WRONG_LOCATION -> R.string.report_warning_location
    ReportReason.WRONG_CATEGORY -> R.string.report_warning_category
    ReportReason.SPAM -> R.string.report_warning_spam
}

/** Tells readers what several people flagged, e.g. "2 people say the location is wrong". */
@Composable
internal fun ReportWarnings(warnings: List<Pair<ReportReason, Int>>) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Default.Warning, contentDescription = null)
            Column {
                warnings.forEach { (reason, count) ->
                    Text(stringResource(reason.warningRes(), count), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

/** "Report", or "Reported" once you did (tap again to change the reason or withdraw it). */
@Composable
internal fun ReportButtonRow(myReport: ReportReason?, enabled: Boolean, onClick: () -> Unit) {
    Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp), contentAlignment = Alignment.CenterEnd) {
        TextButton(
            onClick = onClick,
            enabled = enabled,
            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
        ) {
            Icon(Icons.Outlined.Warning, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(
                stringResource(if (myReport == null) R.string.action_report else R.string.action_reported),
                modifier = Modifier.padding(start = 6.dp),
            )
        }
    }
}

/** The report possibilities. With a report already sent, it can change the reason or withdraw. */
@Composable
internal fun ReportDialog(
    current: ReportReason?,
    onSend: (ReportReason) -> Unit,
    onWithdraw: () -> Unit,
    onDismiss: () -> Unit,
) {
    var choice by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.report_title)) },
        text = {
            Column(modifier = Modifier.selectableGroup()) {
                ReportReason.entries.forEach { reason ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(selected = choice == reason, onClick = { choice = reason }, role = Role.RadioButton)
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = choice == reason, onClick = null)
                        Text(stringResource(reason.labelRes()), modifier = Modifier.padding(start = 12.dp))
                    }
                }
                Text(
                    stringResource(R.string.report_anonymous),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        },
        confirmButton = {
            val picked = choice
            TextButton(onClick = { if (picked != null) onSend(picked) }, enabled = picked != null && picked != current) {
                Text(stringResource(if (current == null) R.string.report_send else R.string.report_update))
            }
        },
        dismissButton = {
            Row {
                if (current != null) {
                    TextButton(onClick = onWithdraw) { Text(stringResource(R.string.report_withdraw)) }
                }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
            }
        },
    )
}
