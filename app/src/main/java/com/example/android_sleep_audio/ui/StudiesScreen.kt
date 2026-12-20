package com.example.android_sleep_audio.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.android_sleep_audio.R
import com.example.android_sleep_audio.research.Evidence
import com.example.android_sleep_audio.research.Studies
import com.example.android_sleep_audio.research.Study

@Composable
fun StudiesScreen(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.studies_summary_title), style = MaterialTheme.typography.titleMedium)
                Text(Studies.SUMMARY, style = MaterialTheme.typography.bodyMedium)
                Text(
                    stringResource(R.string.studies_loudness_title),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(top = 8.dp),
                )
                Text(Studies.LOUDNESS_GUIDE, style = MaterialTheme.typography.bodyMedium)
            }
        }
        Studies.ALL.forEach { StudyCard(it) }
        Text(
            stringResource(R.string.studies_disclaimer),
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun StudyCard(study: Study) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            AssistChip(
                onClick = {},
                label = { Text(study.evidence.label) },
                colors = AssistChipDefaults.assistChipColors(labelColor = evidenceColor(study.evidence)),
            )
            Text(study.title, style = MaterialTheme.typography.titleMedium)
            Text(study.finding, style = MaterialTheme.typography.bodyMedium)
            Text(
                stringResource(R.string.studies_limitation, study.limitation),
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                stringResource(R.string.studies_in_app, study.inThisApp),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun evidenceColor(evidence: Evidence): Color = when (evidence) {
    Evidence.PROMISING -> MaterialTheme.colorScheme.primary
    Evidence.MIXED -> MaterialTheme.colorScheme.secondary
}
