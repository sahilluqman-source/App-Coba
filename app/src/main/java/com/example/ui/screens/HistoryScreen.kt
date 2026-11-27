package com.example.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.AttendanceRecord
import com.example.data.model.AttendanceStatus
import com.example.data.model.UiState
import com.example.data.model.WorkMode
import com.example.ui.components.AttendanceRecordCard
import com.example.ui.components.EmptyIllustrationsState
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.util.DateTimeUtils

private enum class HistoryFilter(val label: String) {
    ALL("Semua"),
    ON_TIME("Tepat Waktu"),
    LATE("Terlambat"),
    WFO("WFO"),
    WFH("WFH"),
    DINAS("Dinas")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    attendancesState: UiState<List<AttendanceRecord>>,
    isMutating: Boolean,
    onUpdateNote: (String, String) -> Unit,
    onDeleteRecord: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var activeFilter by rememberSaveable { mutableStateOf(HistoryFilter.ALL) }
    var selectedRecord by remember { mutableStateOf<AttendanceRecord?>(null) }
    var recordToDelete by remember { mutableStateOf<AttendanceRecord?>(null) }

    val allRecords = (attendancesState as? UiState.Success)?.data.orEmpty()
    val filteredRecords = remember(allRecords, activeFilter) {
        when (activeFilter) {
            HistoryFilter.ALL -> allRecords
            HistoryFilter.ON_TIME -> allRecords.filter { it.parsedStatus == AttendanceStatus.ON_TIME }
            HistoryFilter.LATE -> allRecords.filter { it.parsedStatus == AttendanceStatus.LATE }
            HistoryFilter.WFO -> allRecords.filter { it.parsedWorkMode == WorkMode.WFO }
            HistoryFilter.WFH -> allRecords.filter { it.parsedWorkMode == WorkMode.WFH }
            HistoryFilter.DINAS -> allRecords.filter { it.parsedWorkMode == WorkMode.DINAS }
        }
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                Text(
                    text = stringResource(R.string.history_title),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    HistoryFilter.entries.forEach { filter ->
                        FilterChip(
                            selected = filter == activeFilter,
                            onClick = { activeFilter = filter },
                            label = { Text(filter.label) },
                            modifier = Modifier.testTag("history_filter_${filter.name.lowercase()}")
                        )
                    }
                }
            }

            when (attendancesState) {
                is UiState.Loading -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator()
                    }
                }

                is UiState.Error -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = attendancesState.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }

                is UiState.Success -> {
                    if (filteredRecords.isEmpty()) {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            EmptyIllustrationsState(
                                title = if (activeFilter == HistoryFilter.ALL) {
                                    stringResource(R.string.history_empty_title)
                                } else {
                                    "Tidak ada data untuk filter ${activeFilter.label}"
                                },
                                subtitle = stringResource(R.string.history_empty_subtitle)
                            )
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(
                                items = filteredRecords,
                                key = { it.dateKey }
                            ) { record ->
                                AttendanceRecordCard(
                                    record = record,
                                    onClick = { selectedRecord = record }
                                )
                            }
                            item { Spacer(modifier = Modifier.height(16.dp)) }
                        }
                    }
                }
            }
        }
    }

    selectedRecord?.let { record ->
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        var editedNote by remember(record.dateKey) { mutableStateOf(record.note.orEmpty()) }

        ModalBottomSheet(
            onDismissRequest = { selectedRecord = null },
            sheetState = sheetState
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = DateTimeUtils.formatDateKeyIndonesian(record.dateKey),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text("Jam Masuk", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            text = DateTimeUtils.formatTimeShort(record.checkInTimeMs),
                            style = MaterialTheme.typography.titleMedium.copy(fontFamily = JetBrainsMonoFontFamily)
                        )
                    }
                    Column {
                        Text("Jam Pulang", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            text = record.checkOutTimeMs?.let { DateTimeUtils.formatTimeShort(it) } ?: "--:--",
                            style = MaterialTheme.typography.titleMedium.copy(fontFamily = JetBrainsMonoFontFamily)
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text("Mode", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            text = record.parsedWorkMode.fullLabel,
                            style = MaterialTheme.typography.titleSmall
                        )
                    }
                }

                HorizontalDivider()

                OutlinedTextField(
                    value = editedNote,
                    onValueChange = { if (it.length <= 300) editedNote = it },
                    label = { Text("Catatan Masuk") },
                    supportingText = { Text("${editedNote.length}/300") },
                    maxLines = 3,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("edit_attendance_note_input")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            recordToDelete = record
                            selectedRecord = null
                        },
                        enabled = !isMutating,
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("delete_attendance_button")
                    ) {
                        Icon(Icons.Filled.DeleteOutline, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.action_delete))
                    }

                    Button(
                        onClick = {
                            onUpdateNote(record.dateKey, editedNote)
                            selectedRecord = null
                        },
                        enabled = !isMutating,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("save_attendance_note_button")
                    ) {
                        Icon(Icons.Filled.EditNote, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.action_save))
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    recordToDelete?.let { record ->
        AlertDialog(
            onDismissRequest = { recordToDelete = null },
            title = { Text("Hapus Riwayat Absensi?") },
            text = {
                Text("Catatan absensi tanggal ${DateTimeUtils.formatDateKeyIndonesian(record.dateKey)} akan dihapus permanen.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteRecord(record.dateKey)
                        recordToDelete = null
                    }
                ) {
                    Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { recordToDelete = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}
