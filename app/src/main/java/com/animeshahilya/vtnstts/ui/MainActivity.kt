package com.animeshahilya.vtnstts.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.CollectionInfo
import androidx.compose.ui.semantics.CollectionItemInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.collectionInfo
import androidx.compose.ui.semantics.collectionItemInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.animeshahilya.vtnstts.BuildConfig
import com.animeshahilya.vtnstts.data.VtnsPreferences
import com.animeshahilya.vtnstts.data.VtnsSettings
import com.animeshahilya.vtnstts.voices.ImportProgress
import com.animeshahilya.vtnstts.voices.ImportedVoice
import com.animeshahilya.vtnstts.voices.VoiceRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {

    private var tts: TextToSpeech? = null
    private var ttsReady by mutableStateOf(false)
    private var engineIsDefault by mutableStateOf<Boolean?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        initTts()

        setContent {
            val dark = isSystemInDarkTheme()
            val colorScheme = when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && dark -> dynamicDarkColorScheme(this)
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> dynamicLightColorScheme(this)
                dark -> darkColorScheme()
                else -> lightColorScheme()
            }
            MaterialTheme(colorScheme = colorScheme) {
                VtnsHomeScreen(
                    ttsReady = ttsReady,
                    engineIsDefault = engineIsDefault,
                    onSpeakText = { voice, text -> speakViaSystemTts(voice, text) },
                    onStopSpeech = { tts?.stop() },
                    onOpenSystemTts = { openSystemTtsSettings() },
                    onVoicesMutated = {
                        tts?.stop()
                        tts?.shutdown()
                        initTts()
                    },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshEngineStatus()
    }

    override fun onDestroy() {
        tts?.stop()
        tts?.shutdown()
        tts = null
        super.onDestroy()
    }

    private fun initTts() {
        tts = TextToSpeech(this, { status ->
            ttsReady = (status == TextToSpeech.SUCCESS)
            refreshEngineStatus()
        }, packageName)
    }

    private fun refreshEngineStatus() {
        engineIsDefault = tts?.defaultEngine?.let { it == packageName }
    }

    private fun speakViaSystemTts(voice: ImportedVoice?, text: String) {
        val engine = tts ?: return
        val content = text.ifBlank { "This is a sample from VoiceText." }
        if (voice != null) {
            val params = Bundle().apply {
                putString("voiceName", voice.id)
            }
            engine.language = voice.locale
            engine.voices?.firstOrNull { it.name == voice.id }?.let { engine.voice = it }
            engine.speak(content, TextToSpeech.QUEUE_FLUSH, params, "vtns-preview")
        } else {
            engine.speak(content, TextToSpeech.QUEUE_FLUSH, null, "vtns-preview")
        }
    }

    private fun openSystemTtsSettings() {
        runCatching {
            startActivity(Intent("com.android.settings.TTS_SETTINGS"))
        }.onFailure {
            startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun VtnsHomeScreen(
    ttsReady: Boolean,
    engineIsDefault: Boolean?,
    onSpeakText: (ImportedVoice?, String) -> Unit,
    onStopSpeech: () -> Unit,
    onOpenSystemTts: () -> Unit,
    onVoicesMutated: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var voices by remember { mutableStateOf(VoiceRepository.listVoices(context)) }
    var settings by remember {
        val loaded = VtnsPreferences.load(context)
        val firstId = loaded.selectedVoiceId.takeIf { id -> voices.any { it.id == id } }
            ?: voices.firstOrNull()?.id.orEmpty()
        mutableStateOf(
            if (firstId != loaded.selectedVoiceId) {
                loaded.copy(selectedVoiceId = firstId).also { VtnsPreferences.save(context, it) }
            } else {
                loaded
            }
        )
    }
    var sampleText by remember {
        mutableStateOf("Hello! Welcome to VoiceText on Android.")
    }
    var importProgress by remember { mutableStateOf<ImportProgress?>(null) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var isErrorStatus by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<ImportedVoice?>(null) }
    var showChangelog by remember { mutableStateOf(false) }

    fun updateSettings(newSettings: VtnsSettings) {
        settings = newSettings
        VtnsPreferences.save(context, newSettings)
    }

    fun reloadVoices(preferredId: String? = null) {
        val updated = VoiceRepository.listVoices(context)
        voices = updated
        val targetId = when {
            preferredId != null && updated.any { it.id == preferredId } -> preferredId
            updated.any { it.id == settings.selectedVoiceId } -> settings.selectedVoiceId
            else -> updated.firstOrNull()?.id.orEmpty()
        }
        if (targetId != settings.selectedVoiceId) {
            updateSettings(settings.copy(selectedVoiceId = targetId))
        }
    }

    fun runImport(action: suspend () -> com.animeshahilya.vtnstts.voices.ImportResult) {
        scope.launch {
            isErrorStatus = false
            statusMessage = null
            try {
                val res = withContext(Dispatchers.IO) { action() }
                val names = res.importedVoices.joinToString(", ") { it.label }
                val preferred = res.importedVoices.firstOrNull()?.id
                reloadVoices(preferred)
                onVoicesMutated()
                statusMessage = "Imported: $names"
                isErrorStatus = false
            } catch (t: Throwable) {
                statusMessage = t.message ?: "Import failed."
                isErrorStatus = true
            } finally {
                importProgress = null
            }
        }
    }

    val zipPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            runImport {
                VoiceRepository.importFromZip(context, uri) { prog ->
                    importProgress = prog
                }
            }
        }
    }

    val folderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) {
            runImport {
                VoiceRepository.importFromFolder(context, uri) { prog ->
                    importProgress = prog
                }
            }
        }
    }

    val activeVoice = voices.firstOrNull { it.id == settings.selectedVoiceId } ?: voices.firstOrNull()
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = { Text("VTNS TTS") },
                scrollBehavior = scrollBehavior,
                actions = {
                    TextButton(onClick = { showChangelog = true }) {
                        Text("What's new")
                    }
                },
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Status card
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                ),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val statusHeadline = when {
                        voices.isEmpty() -> "No voice installed"
                        engineIsDefault == true -> "Active Android TTS engine"
                        else -> "Voices ready (${voices.size})"
                    }
                    val statusDetail = when {
                        voices.isEmpty() -> "Import a VoiceText voice folder or ZIP archive before selecting VTNS TTS in system settings."
                        engineIsDefault == true -> "Selected as your default Text-to-speech engine (${activeVoice?.label.orEmpty()})."
                        else -> "Open Android Text-to-speech settings and choose VTNS TTS as your preferred engine."
                    }
                    Column(
                        modifier = Modifier.semantics(mergeDescendants = true) {},
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = statusHeadline,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = statusDetail,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Button(
                        onClick = onOpenSystemTts,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Open Android TTS settings")
                    }
                }
            }

            // Import & voice library section
            SectionHeading("Voices")

            Column(
                modifier = Modifier.semantics(mergeDescendants = true) {},
            ) {
                Text(
                    text = "Import any VoiceText folder or ZIP containing data-common and data-<voice> (Paul, Kate, Julie, James, or Violeta).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = { zipPicker.launch(arrayOf("application/zip", "application/x-zip-compressed", "*/*")) },
                    enabled = importProgress == null,
                ) {
                    Text("Import ZIP")
                }
                OutlinedButton(
                    onClick = { folderPicker.launch(null) },
                    enabled = importProgress == null,
                ) {
                    Text("Import folder")
                }
            }

            importProgress?.let { prog ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "${prog.stage} (${prog.filesCopied} files)",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
            }

            statusMessage?.let { msg ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = if (isErrorStatus) {
                            MaterialTheme.colorScheme.errorContainer
                        } else {
                            MaterialTheme.colorScheme.secondaryContainer
                        },
                    ),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = msg,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (isErrorStatus) {
                                MaterialTheme.colorScheme.onErrorContainer
                            } else {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            },
                        )
                        TextButton(onClick = { statusMessage = null }) {
                            Text("Dismiss")
                        }
                    }
                }
            }

            if (voices.isEmpty()) {
                Text(
                    text = "No voices imported yet.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectableGroup()
                        .semantics {
                            collectionInfo = CollectionInfo(rowCount = voices.size, columnCount = 1)
                        },
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    voices.forEachIndexed { index, voice ->
                        val selected = activeVoice?.id == voice.id
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(
                                containerColor = if (selected) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerLow
                                },
                            ),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .selectable(
                                            selected = selected,
                                            role = Role.RadioButton,
                                            onClick = {
                                                updateSettings(settings.copy(selectedVoiceId = voice.id))
                                            },
                                        )
                                        .semantics {
                                            collectionItemInfo = CollectionItemInfo(
                                                rowIndex = index,
                                                rowSpan = 1,
                                                columnIndex = 0,
                                                columnSpan = 1,
                                            )
                                        }
                                        .padding(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    RadioButton(
                                        selected = selected,
                                        onClick = null,
                                    )
                                    Column {
                                        Text(
                                            text = voice.label,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Medium,
                                        )
                                        Text(
                                            text = "${voice.languageDisplay} • Engine ${voice.era} • ${voice.installFolderName}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = {
                                        val sample = if (voice.isSpa) {
                                            "Hola, esta es una prueba de ${voice.name}."
                                        } else {
                                            "Hello, this is ${voice.label} on Android."
                                        }
                                        onSpeakText(voice, sample)
                                    },
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.PlayArrow,
                                        contentDescription = "Preview ${voice.label}",
                                    )
                                }
                                IconButton(
                                    onClick = { pendingDelete = voice },
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Delete,
                                        contentDescription = "Remove ${voice.label}",
                                    )
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider()

            // Test speech section
            SectionHeading("Test speech")

            OutlinedTextField(
                value = sampleText,
                onValueChange = { sampleText = it },
                label = { Text("Sample text") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 2,
                maxLines = 4,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = { onSpeakText(activeVoice, sampleText) },
                    enabled = ttsReady && voices.isNotEmpty(),
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Speak")
                }
                OutlinedButton(
                    onClick = onStopSpeech,
                    enabled = ttsReady,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Stop")
                }
            }

            HorizontalDivider()

            // Speech settings section
            SectionHeading("Speech settings")

            SettingSwitchRow(
                title = "Follow system rate and pitch",
                caption = "Combines TalkBack and app speed/pitch with the sliders below",
                checked = settings.useSystemRatePitch,
                onCheckedChange = { updateSettings(settings.copy(useSystemRatePitch = it)) },
            )

            SettingSwitchRow(
                title = "64-bit voice DLL behavior",
                caption = "Matches Windows 64-bit voice DLLs when using 2014 voices",
                checked = settings.x64Mode,
                onCheckedChange = { updateSettings(settings.copy(x64Mode = it)) },
            )

            SettingSlider(
                title = "Speech rate",
                valueText = "${settings.rate}%",
                spokenState = "${settings.rate} percent",
                value = settings.rate,
                min = 50,
                max = 400,
                step = 5,
                onValueChange = { updateSettings(settings.copy(rate = it)) },
            )

            SettingSlider(
                title = "Pitch",
                valueText = "${settings.pitch}%",
                spokenState = "${settings.pitch} percent",
                value = settings.pitch,
                min = 50,
                max = 200,
                step = 5,
                onValueChange = { updateSettings(settings.copy(pitch = it)) },
            )

            SettingSlider(
                title = "Volume",
                valueText = "${settings.volume}%",
                spokenState = "${settings.volume} percent",
                value = settings.volume,
                min = 0,
                max = 500,
                step = 10,
                onValueChange = { updateSettings(settings.copy(volume = it)) },
            )

            SettingSlider(
                title = "Sentence pause",
                valueText = "${settings.sentencePauseMs} ms",
                spokenState = "${settings.sentencePauseMs} milliseconds",
                value = settings.sentencePauseMs,
                min = 0,
                max = 2000,
                step = 25,
                onValueChange = { updateSettings(settings.copy(sentencePauseMs = it)) },
            )

            SettingSlider(
                title = "Comma pause",
                valueText = "${settings.commaPauseMs} ms",
                spokenState = "${settings.commaPauseMs} milliseconds",
                value = settings.commaPauseMs,
                min = 0,
                max = 2000,
                step = 25,
                onValueChange = { updateSettings(settings.copy(commaPauseMs = it)) },
            )

            SettingSlider(
                title = "Emphasis",
                valueText = "${settings.emphasis}",
                spokenState = "${settings.emphasis}",
                value = settings.emphasis,
                min = -95,
                max = 95,
                step = 5,
                onValueChange = { updateSettings(settings.copy(emphasis = it)) },
            )

            OutlinedButton(
                onClick = {
                    updateSettings(VtnsSettings(selectedVoiceId = settings.selectedVoiceId))
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Reset speech settings")
            }

            HorizontalDivider()

            Text(
                text = "VTNS TTS ${BuildConfig.VERSION_NAME}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(16.dp))
        }
    }

    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Remove ${target.label}?") },
            text = {
                Text("Deletes this imported voice copy (${target.installFolderName}) from app storage.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingDelete = null
                        onStopSpeech()
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                VoiceRepository.removeVoice(context, target)
                            }
                            reloadVoices()
                            onVoicesMutated()
                            statusMessage = "Removed ${target.label}."
                            isErrorStatus = false
                        }
                    },
                ) {
                    Text("Remove")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text("Cancel")
                }
            },
        )
    }

    if (showChangelog) {
        val changelogText = remember {
            runCatching {
                context.assets.open("changelog.md").bufferedReader().use { it.readText() }
            }.getOrElse { "No release notes found." }
        }
        AlertDialog(
            onDismissRequest = { showChangelog = false },
            title = { Text("What's new") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        text = changelogText,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showChangelog = false }) {
                    Text("Close")
                }
            },
        )
    }
}

@Composable
private fun SectionHeading(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.semantics { heading() },
    )
}

@Composable
private fun SettingSwitchRow(
    title: String,
    caption: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(
                value = checked,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            )
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                text = caption,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = null,
        )
    }
}

@Composable
private fun SettingSlider(
    title: String,
    valueText: String,
    spokenState: String,
    value: Int,
    min: Int,
    max: Int,
    step: Int,
    onValueChange: (Int) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clearAndSetSemantics {},
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = valueText,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Slider(
            value = value.toFloat(),
            onValueChange = { raw ->
                val snapped = (((raw - min) / step).roundToInt() * step + min).coerceIn(min, max)
                onValueChange(snapped)
            },
            valueRange = min.toFloat()..max.toFloat(),
            modifier = Modifier
                .fillMaxWidth()
                .semantics {
                    contentDescription = title
                    stateDescription = spokenState
                },
        )
    }
}
