/*
    LibrePods - AirPods liberated from Apple’s ecosystem
    Copyright (C) 2025 LibrePods contributors

    This program is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 3 of the License, or
    any later version.

    This program is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with this program.  If not, see <https://www.gnu.org/licenses/>.
*/

package me.kavishdevar.librepods.presentation.screens

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import dev.chrisbanes.haze.materials.ExperimentalHazeMaterialsApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.presentation.theme.sfProFamily
import me.kavishdevar.librepods.utils.LogCollector
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun CustomIconButton(
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    Box(Modifier.clickable(onClick = onClick).padding(8.dp), contentAlignment = Alignment.Center) { content() }
}

private enum class LogStep(val instruction: String) {
    CHECK_MODULE("First, let's ensure Xposed module is properly configured. Tap the button below to check Xposed scope settings."),
    DISCONNECT("Please put your AirPods in the case and close it, so they disconnect completely."),
    PREPARING("Preparing to collect logs... Please wait."),
    COLLECTING("Now, open the AirPods case and connect your AirPods. Logs are being collected. Connection will be detected automatically, or you can manually stop logging when you're done."),
    FINISHED("Log collection complete! You can now save or share the logs.")
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalHazeMaterialsApi::class)
@Composable
fun TroubleshootingScreen() {
    val context = LocalContext.current
    val scrollState = rememberScrollState()
    val coroutineScope = rememberCoroutineScope()

    val logCollector = remember { LogCollector(context) }
    val savedLogs = remember { mutableStateListOf<File>() }

    var isCollectingLogs by remember { mutableStateOf(false) }
    var collectionAttempt by remember { mutableIntStateOf(0) }
    var showTroubleshootingSteps by remember { mutableStateOf(false) }
    var step by remember { mutableStateOf(LogStep.CHECK_MODULE) }
    var logPreview by remember { mutableStateOf<LogPreview?>(null) }
    var selectedLogFile by remember { mutableStateOf<File?>(null) }
    var deletion by remember { mutableStateOf<LogDeletion?>(null) }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    var showBottomSheet by remember { mutableStateOf(false) }

    val isDarkTheme = isSystemInDarkTheme()
    val backgroundColor = if (isDarkTheme) Color(0xFF1C1C1E) else Color(0xFFFFFFFF)
    val textColor = if (isDarkTheme) Color.White else Color.Black
    val accentColor = if (isDarkTheme) Color(0xFF007AFF) else Color(0xFF3C6DF5)
    val buttonBgColor = if (isDarkTheme) Color(0xFF333333) else Color(0xFFDDDDDD)

    val buttonColors = ButtonDefaults.buttonColors(containerColor = buttonBgColor, contentColor = textColor)
    val card = Modifier.fillMaxWidth().background(backgroundColor, RoundedCornerShape(28.dp))
    fun toast(message: String) {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }

    LaunchedEffect(Unit) {
        val logs = withContext(Dispatchers.IO) {
            File(context.filesDir, "logs").listFiles { file -> file.name.endsWith(".txt") }
                ?.sortedByDescending(File::lastModified)
        }
        logs?.let {
            savedLogs.clear()
            savedLogs.addAll(it)
        }
    }

    val saveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val file = selectedLogFile
        coroutineScope.launch {
            val message = withContext(Dispatchers.IO) {
                try {
                    val source = file ?: throw IOException("No log file selected")
                    val output = context.contentResolver.openOutputStream(uri) ?: throw IOException("Cannot open destination")
                    output.use { target -> source.inputStream().use { it.copyTo(target) } }
                    "Log saved successfully"
                } catch (e: Exception) {
                    "Failed to save log: ${e.localizedMessage}"
                }
            }
            toast(message)
        }
    }

    fun openLogBottomSheet(file: File) {
        selectedLogFile = file
        logPreview = null
        showBottomSheet = true
    }

    fun share() { selectedLogFile?.let { shareLog(context, it) } }
    fun save() { selectedLogFile?.let { saveLauncher.launch(it.absolutePath) } }

    fun completeCollection() {
        step = LogStep.FINISHED
        isCollectingLogs = false
    }

    fun startCollection() {
        step = LogStep.PREPARING
        isCollectingLogs = true
        val attempt = ++collectionAttempt
        coroutineScope.launch {
            var connectionStopJob: Job? = null
            try {
                logCollector.clearLogs()
                logCollector.addLogMarker(LogCollector.LogMarkerType.START)
                logCollector.killBluetoothService()
                delay(500)
                if (!isCollectingLogs || collectionAttempt != attempt) return@launch
                step = LogStep.COLLECTING
                val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                val file = logCollector.startLogCollection("airpods_log_$timestamp.txt") {
                    connectionStopJob = launch {
                        delay(5000)
                        if (isCollectingLogs && collectionAttempt == attempt) {
                            logCollector.stopLogCollection()
                            completeCollection()
                        }
                    }
                }
                savedLogs.add(0, file)
                if (collectionAttempt == attempt) {
                    selectedLogFile = file
                    toast("Log saved: ${file.name}")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (collectionAttempt == attempt) {
                    toast("Error collecting logs: ${e.message}")
                    isCollectingLogs = false
                    step = LogStep.CHECK_MODULE
                }
            } finally {
                connectionStopJob?.cancel()
            }
        }
    }

    fun stopCollection() {
        val attempt = collectionAttempt
        coroutineScope.launch {
            logCollector.addLogMarker(LogCollector.LogMarkerType.CUSTOM, "Manual stop requested by user")
            delay(1000)
            if (collectionAttempt != attempt) return@launch
            logCollector.stopLogCollection()
            delay(500)
            if (collectionAttempt == attempt) {
                completeCollection()
                toast("Log collection stopped")
            }
        }
    }

    val backdrop = rememberLayerBackdrop()

    Box(
        modifier = Modifier.fillMaxSize()
    ) {
        val topPadding = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 84.dp
        val bottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 12.dp

        SettingsColumn(
            modifier = Modifier.fillMaxSize().layerBackdrop(backdrop).verticalScroll(scrollState)
                .background(MaterialTheme.colorScheme.surfaceContainer),
            topPadding = topPadding,
            bottomPadding = bottomPadding
        ) {
            LogHeading(R.string.saved_logs, textColor, FontWeight.Bold, bottom = 4.dp)
            SavedLogList(savedLogs, card, textColor, onOpen = ::openLogBottomSheet,
                onDeleteAll = { deletion = LogDeletion.ALL },
                onDelete = { file ->
                    selectedLogFile = file
                    deletion = LogDeletion.ONE
                }
            )
            Spacer(Modifier.height(16.dp))

            AnimatedVisibility(
                visible = !showTroubleshootingSteps,
                enter = fadeIn(animationSpec = tween(300)),
                exit = fadeOut(animationSpec = tween(300))
            ) {
                LogButton(stringResource(R.string.collect_logs), buttonColors, enabled = !isCollectingLogs) {
                    showTroubleshootingSteps = true
                }
            }

            AnimatedVisibility(
                visible = showTroubleshootingSteps,
                enter = fadeIn(animationSpec = tween(300)) +
                    slideInVertically(animationSpec = tween(300)) { it / 2 },
                exit = fadeOut(animationSpec = tween(300)) +
                    slideOutVertically(animationSpec = tween(300)) { it / 2 }
            ) {
                Column {
                    Spacer(modifier = Modifier.height(16.dp))

                    LogHeading(R.string.troubleshooting_steps, textColor, FontWeight.Light, bottom = 2.dp)
                    Column(card.padding(16.dp)) {
                        Text(
                            text = step.instruction,
                            fontSize = 16.sp,
                            color = textColor,
                            lineHeight = 22.sp
                        )

                        Spacer(modifier = Modifier.height(16.dp))

                        when (step) {
                            LogStep.CHECK_MODULE -> LogButton("Open Xposed Settings", buttonColors) {
                                coroutineScope.launch {
                                    logCollector.openXposedSettings(context)
                                    delay(2000)
                                    step = LogStep.DISCONNECT
                                }
                            }
                            LogStep.DISCONNECT -> LogButton("Continue", buttonColors, onClick = ::startCollection)

                            LogStep.PREPARING, LogStep.COLLECTING -> {
                                CollectionProgress(step, accentColor, textColor, buttonColors, ::stopCollection)
                            }

                            LogStep.FINISHED -> {
                                LogActions(buttonColors, ::share, ::save)
                                Spacer(Modifier.height(16.dp))
                                LogButton("Done", buttonColors) {
                                    step = LogStep.CHECK_MODULE
                                    showTroubleshootingSteps = false
                                }
                            }
                        }
                    }
                }
            }

            deletion?.let { target ->
                ConfirmLogDeletion(target, savedLogs.size, dismiss = { deletion = null }) {
                    if (target == LogDeletion.ONE) {
                        selectedLogFile?.let { file ->
                            if (file.delete()) {
                                savedLogs.remove(file)
                                toast("Log file deleted")
                            } else toast("Failed to delete log file")
                        }
                    } else {
                        coroutineScope.launch {
                            val deletedCount = withContext(Dispatchers.IO) { savedLogs.count(File::delete) }
                            if (deletedCount > 0) {
                                savedLogs.clear()
                                toast("Deleted $deletedCount log files")
                            } else toast("Failed to delete log files")
                        }
                    }
                }
            }
        }

        if (showBottomSheet) {
            ModalBottomSheet(
                onDismissRequest = { showBottomSheet = false },
                sheetState = sheetState,
                containerColor = if (isDarkTheme) Color(0xFF1C1C1E) else Color(0xFFF2F2F7),
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                tonalElevation = 8.dp
            ) {
                LaunchedEffect(selectedLogFile) {
                    if (logPreview == null) {
                        delay(300)
                        val file = selectedLogFile
                        logPreview = withContext(Dispatchers.IO) {
                            try {
                                file?.let(::readLogPreview) ?: LogPreview()
                            } catch (e: IOException) {
                                LogPreview(listOf("Error loading log content: ${e.message}"))
                            }
                        }
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .padding(bottom = 32.dp)
                ) {
                    LogFileDetails(selectedLogFile, textColor, Modifier.fillMaxWidth().padding(bottom = 12.dp), header = true)
                    LogPreviewContent(logPreview, accentColor, textColor)
                    LogActions(buttonColors, ::share, ::save, inSheet = true)
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            logCollector.stopLogCollection()
        }
    }
}

private fun shareLog(context: Context, file: File) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.provider", file)
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, "Share log file"))
}

@Composable
private fun SavedLogList(
    files: List<File>, card: Modifier, textColor: Color,
    onOpen: (File) -> Unit, onDeleteAll: () -> Unit, onDelete: (File) -> Unit
) {
    if (files.isEmpty()) {
        Column(card.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(stringResource(R.string.no_logs_found), fontSize = 16.sp, color = textColor)
        }
        return
    }

    val row = Modifier.fillMaxWidth().padding(vertical = 8.dp)
    val errorColor = MaterialTheme.colorScheme.error
    Column(card.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(row, horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Total Logs: ${files.size}", fontSize = 16.sp, fontWeight = FontWeight.Medium, color = textColor)
            if (files.size > 1) {
                TextButton(onDeleteAll, colors = ButtonDefaults.textButtonColors(contentColor = errorColor)) {
                    Text("Delete All")
                }
            }
        }
        files.forEach { file ->
            Row(row.clickable { onOpen(file) }, verticalAlignment = Alignment.CenterVertically) {
                LogFileDetails(file, textColor, Modifier.weight(1f))
                CustomIconButton(onClick = { onDelete(file) }) {
                    Icon(Icons.Default.Delete, contentDescription = "Delete", tint = errorColor)
                }
            }
        }
    }
}

@Composable
private fun LogFileDetails(file: File?, textColor: Color, modifier: Modifier, header: Boolean = false) {
    Column(modifier) {
        if (header) {
            Text(
                file?.name ?: "Log Content", color = textColor,
                style = TextStyle(fontWeight = FontWeight.Bold, fontSize = 20.sp, fontFamily = sfProFamily)
            )
        } else {
            Text(file?.name.orEmpty(), fontSize = 16.sp, color = textColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(
            formatLogDate(file?.lastModified() ?: 0), fontSize = 14.sp,
            color = textColor.copy(alpha = if (header) 0.7f else 0.6f),
            fontFamily = if (header) sfProFamily else null
        )
    }
}

@Composable
private fun CollectionProgress(
    step: LogStep, accent: Color, text: Color, buttons: ButtonColors, stop: () -> Unit
) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        CircularProgressIndicator(color = accent)
        Spacer(Modifier.height(8.dp))
        Text(if (step == LogStep.PREPARING) "Preparing..." else "Collecting logs...", fontSize = 14.sp, color = text)
        if (step == LogStep.COLLECTING) {
            Spacer(Modifier.height(16.dp))
            LogButton("Stop Collection", buttons, onClick = stop)
        }
    }
}

@Composable
private fun LogPreviewContent(preview: LogPreview?, accent: Color, textColor: Color) {
    val area = Modifier.fillMaxWidth().height(300.dp)
    if (preview == null) {
        Box(area, contentAlignment = Alignment.Center) { CircularProgressIndicator(color = accent) }
        return
    }
    if (preview.isTruncated) {
        Text(
            "Showing a shortened preview of recent log entries. Save or share for the complete log.",
            color = textColor.copy(alpha = 0.7f), fontSize = 12.sp, modifier = Modifier.padding(bottom = 8.dp)
        )
    }
    Box(area.background(Color.Black, RoundedCornerShape(8.dp))) {
        LazyColumn(Modifier.fillMaxSize().padding(8.dp).horizontalScroll(rememberScrollState())) {
            items(preview.lines) { line ->
                Text(
                    line, fontSize = 14.sp, color = Color.LightGray, lineHeight = 20.sp,
                    fontFamily = FontFamily.Monospace, softWrap = false
                )
            }
        }
    }
}

@Composable
private fun LogActions(colors: ButtonColors, share: () -> Unit, save: () -> Unit, inSheet: Boolean = false) {
    val row = Modifier.fillMaxWidth()
    Row(
        if (inSheet) row.padding(top = 16.dp) else row,
        horizontalArrangement = if (inSheet) Arrangement.spacedBy(12.dp) else Arrangement.Center
    ) {
        val button = if (inSheet) Modifier.weight(1f) else Modifier.width(150.dp)
        LogExportButton(share, colors, button, sharing = true)
        if (!inSheet) Spacer(Modifier.width(16.dp))
        LogExportButton(save, colors, button, sharing = false)
    }
}

@Composable
private fun LogExportButton(onClick: () -> Unit, colors: ButtonColors, modifier: Modifier, sharing: Boolean) {
    val label = if (sharing) "Share" else "Save"
    Button(onClick = onClick, modifier = modifier, shape = RoundedCornerShape(10.dp), colors = colors) {
        if (sharing) Icon(Icons.Default.Share, contentDescription = label)
        else Icon(painterResource(R.drawable.ic_save), contentDescription = label)
        Spacer(modifier = Modifier.width(8.dp))
        Text(label)
    }
}

private enum class LogDeletion(val title: String, val action: String) {
    ONE("Delete Log File", "Delete"),
    ALL("Delete All Logs", "Delete All")
}

@Composable
private fun ConfirmLogDeletion(target: LogDeletion, count: Int, dismiss: () -> Unit, delete: () -> Unit) {
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(target.title) },
        text = {
            Text(if (target == LogDeletion.ONE) "Are you sure you want to delete this log file? This action cannot be undone."
                else "Are you sure you want to delete all log files? This action cannot be undone and will remove $count log files.")
        },
        confirmButton = {
            TextButton(onClick = {
                delete()
                dismiss()
            }) { Text(target.action, color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text("Cancel") } }
    )
}

private fun formatLogDate(timestamp: Long): String = SimpleDateFormat("MMM dd, yyyy HH:mm", Locale.US).format(Date(timestamp))

@Composable
private fun LogButton(label: String, colors: ButtonColors, enabled: Boolean = true, onClick: () -> Unit) {
    Button(onClick, Modifier.fillMaxWidth(), enabled = enabled, shape = RoundedCornerShape(10.dp), colors = colors) {
        Text(label)
    }
}


@Composable
private fun LogHeading(title: Int, color: Color, weight: FontWeight, bottom: Dp) {
    Text(
        stringResource(title),
        style = TextStyle(fontSize = 14.sp, color = color.copy(alpha = 0.6f), fontFamily = sfProFamily, fontWeight = weight),
        modifier = Modifier.padding(16.dp, bottom = bottom, top = 8.dp)
    )
    Spacer(Modifier.height(2.dp))
}
