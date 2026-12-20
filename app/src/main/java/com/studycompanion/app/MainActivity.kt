package com.studycompanion.app

import android.content.Intent
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.studycompanion.app.core.MemoryThermalMonitor
import com.studycompanion.app.core.PromptContract
import com.studycompanion.app.engine.LlmEngineManager
import com.studycompanion.app.engine.SpeechOutputEngine
import com.studycompanion.app.ui.theme.StudyCompanionTheme

class MainActivity : ComponentActivity() {

    private val app by lazy { application as StudyCompanionApp }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            var highContrast by rememberSaveable { mutableStateOf(false) }

            StudyCompanionTheme(highContrast = highContrast) {
                EngineBenchScreen(
                    engineManager = app.llmEngineManager,
                    monitor = app.memoryThermalMonitor,
                    ttsEngine = app.speechOutputEngine,
                    highContrast = highContrast,
                    onToggleHighContrast = { highContrast = it },
                    onPersistModelUri = { uri ->
                        try {
                            contentResolver.takePersistableUriPermission(
                                uri,
                                Intent.FLAG_GRANT_READ_URI_PERMISSION
                            )
                        } catch (e: SecurityException) {
                            Log.w(TAG, "Persistable URI permission not granted: ${e.message}")
                        }
                        app.llmEngineManager.registerPickedModel(uri)
                    },
                    onOpenTtsInstall = { openTtsSettingsOrInstall() }
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        app.memoryThermalMonitor.startMonitoring()
    }

    override fun onResume() {
        super.onResume()
        app.speechOutputEngine.refreshTamilVoices()
    }

    override fun onStop() {
        super.onStop()
        app.memoryThermalMonitor.stopMonitoring()
    }

    private fun openTtsSettingsOrInstall() {
        val ttsSettings = Intent("com.android.settings.TTS_SETTINGS")
        val installIntent = Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA)
        runCatching { startActivity(ttsSettings) }
            .onFailure { runCatching { startActivity(installIntent) } }
    }

    companion object {
        private const val TAG = "MainActivity"
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun EngineBenchScreen(
    engineManager: LlmEngineManager,
    monitor: MemoryThermalMonitor,
    ttsEngine: SpeechOutputEngine,
    highContrast: Boolean,
    onToggleHighContrast: (Boolean) -> Unit,
    onPersistModelUri: (android.net.Uri) -> Unit,
    onOpenTtsInstall: () -> Unit
) {
    val engineState by engineManager.state.collectAsState()
    val health by monitor.health.collectAsState()
    val ttsState by ttsEngine.state.collectAsState()

    var showRawOutput by rememberSaveable { mutableStateOf(false) }
    var showPromptDebug by rememberSaveable { mutableStateOf(false) }

    val ggufPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onPersistModelUri(uri)
        }
    }

    val isBusy = engineState.status == LlmEngineManager.ModelStatus.LOADING ||
        engineState.status == LlmEngineManager.ModelStatus.GENERATING

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "Study Companion",
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Milestone 1 • Offline Edge-AI Engine Bench",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(end = 12.dp)
                    ) {
                        Text(
                            text = "AAA",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Switch(
                            checked = highContrast,
                            onCheckedChange = onToggleHighContrast
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1. Live System & Engine Diagnostics Strip
            DiagnosticsCard(
                engineState = engineState,
                health = health
            )

            // 1B. Offline Tamil TTS Voice Lab (Compare Blending Modes + Pitch + Voices)
            TamilTtsVoiceLabCard(
                ttsState = ttsState,
                onSpeak = { text, lang -> ttsEngine.speak(text, lang) },
                onStop = { ttsEngine.stop() },
                onSelectRate = { ttsEngine.setSpeechRate(it) },
                onSelectPitch = { ttsEngine.setSpeechPitch(it) },
                onSelectBlendMode = { ttsEngine.setBlendMode(it) },
                onSelectVoice = { ttsEngine.selectTamilVoice(it) },
                onOpenTtsSettings = onOpenTtsInstall
            )

            // 2. SAF .gguf Model Selector & Lifecycle Controls
            ModelLoaderCard(
                engineState = engineState,
                isBusy = isBusy,
                onPickModel = { ggufPickerLauncher.launch(arrayOf("*/*")) },
                onLoadModel = { engineManager.loadSavedModel() },
                onUnloadModel = {
                    ttsEngine.stop()
                    engineManager.unloadModel()
                }
            )

            // 3. 1-Tap Benchmark Test Actions (Exact EduVoice ChatML Contract)
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface
                ),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "1-Tap Contract Benchmarks (Qwen3 Non-Thinking)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = {
                                ttsEngine.stop()
                                engineManager.runBenchCase(PromptContract.BenchPresets.enInGeography)
                            },
                            enabled = !isBusy && engineState.savedModelUri != null,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 56.dp)
                        ) {
                            Text(
                                text = "Test EN_IN\n(Geography)",
                                lineHeight = 17.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        Button(
                            onClick = {
                                ttsEngine.stop()
                                engineManager.runBenchCase(PromptContract.BenchPresets.taEnPhotosynthesis)
                            },
                            enabled = !isBusy && engineState.savedModelUri != null,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 56.dp)
                        ) {
                            Text(
                                text = "Test TA_EN\n(Tamil Photosynthesis)",
                                lineHeight = 17.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    if (engineState.status == LlmEngineManager.ModelStatus.GENERATING) {
                        Button(
                            onClick = { engineManager.stopGeneration() },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                        ) {
                            Text("Stop Generation", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            // 4. Live Red Visual Pointer Triggered Banner
            AnimatedVisibility(visible = engineState.latestFigureId != null) {
                VisualPointerBanner(
                    latestFigureId = engineState.latestFigureId.orEmpty(),
                    allFigures = engineState.triggeredFigures
                )
            }

            // 5. Error Banner (if any)
            AnimatedVisibility(visible = !engineState.errorMessage.isNullOrBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Error: ${engineState.errorMessage}",
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            // 6. Live Streamed Output + Offline TTS Controls
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface
                ),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (engineState.activeTestLabel.isNotBlank()) {
                                    engineState.activeTestLabel
                                } else {
                                    "Streamed Output"
                                },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = engineState.statusMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = { showRawOutput = !showRawOutput },
                            modifier = Modifier.heightIn(min = 36.dp)
                        ) {
                            Text(
                                text = if (showRawOutput) "View: Raw (+Tags)" else "View: Clean Spoken",
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                        if (engineState.lastPrompt.isNotBlank()) {
                            OutlinedButton(
                                onClick = { showPromptDebug = !showPromptDebug },
                                modifier = Modifier.heightIn(min = 36.dp)
                            ) {
                                Text(
                                    text = if (showPromptDebug) "Hide Prompt" else "Inspect ChatML",
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                        }
                    }

                    if (showPromptDebug && engineState.lastPrompt.isNotBlank()) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            SelectionContainer {
                                Text(
                                    text = engineState.lastPrompt,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    lineHeight = 15.sp,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }
                    }

                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 140.dp)
                    ) {
                        val displayedText = if (showRawOutput) {
                            engineState.rawOutput
                        } else {
                            engineState.spokenOutput
                        }
                        SelectionContainer {
                            Text(
                                text = displayedText.ifBlank {
                                    "Streamed tokens will appear here in real time.\n" +
                                        "Tip: Turn on Airplane Mode to verify 100% offline inference and TTS."
                                },
                                style = MaterialTheme.typography.bodyLarge,
                                lineHeight = 24.sp,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }

                    HorizontalDivider()

                    // TTS Controls (Pointer tags always stripped inside SpeechOutputEngine)
                    Text(
                        text = "Offline TTS (${ttsState.statusNote})",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        FilledTonalButton(
                            onClick = {
                                ttsEngine.speak(
                                    engineState.rawOutput,
                                    PromptContract.StudyLanguage.EN_IN
                                )
                            },
                            enabled = engineState.rawOutput.isNotBlank() && ttsState.isInitialized,
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("Speak Aloud (en-IN)")
                        }

                        FilledTonalButton(
                            onClick = {
                                ttsEngine.speak(
                                    engineState.rawOutput,
                                    PromptContract.StudyLanguage.TA_EN
                                )
                            },
                            enabled = engineState.rawOutput.isNotBlank() && ttsState.isInitialized,
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("Speak Aloud (ta-IN)")
                        }

                        OutlinedButton(
                            onClick = { ttsEngine.stop() },
                            enabled = ttsState.isSpeaking,
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("Stop TTS")
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DiagnosticsCard(
    engineState: LlmEngineManager.EngineState,
    health: MemoryThermalMonitor.SystemHealthSnapshot
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Live Telemetry & Guardrails",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                StatusPill(
                    text = if (health.isAirplaneModeOn) "AIRPLANE MODE ON" else "ONLINE RADIO",
                    containerColor = if (health.isAirplaneModeOn) {
                        Color(0xFF1B5E20)
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                    contentColor = if (health.isAirplaneModeOn) {
                        Color.White
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val modelBg = when (engineState.status) {
                    LlmEngineManager.ModelStatus.READY -> Color(0xFF1B5E20)
                    LlmEngineManager.ModelStatus.GENERATING -> Color(0xFF0D47A1)
                    LlmEngineManager.ModelStatus.LOADING -> Color(0xFFE65100)
                    LlmEngineManager.ModelStatus.ERROR -> Color(0xFFB71C1C)
                    LlmEngineManager.ModelStatus.UNLOADED -> MaterialTheme.colorScheme.surfaceVariant
                }
                val modelFg = if (engineState.status == LlmEngineManager.ModelStatus.UNLOADED) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    Color.White
                }

                StatusPill("MODEL: ${engineState.status.name}", modelBg, modelFg)
                StatusPill(
                    text = "FREE RAM: ${health.freeRamMb}/${health.totalRamMb} MB",
                    containerColor = if (health.isLowMemory) Color(0xFFB71C1C) else MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = if (health.isLowMemory) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                )
                StatusPill(
                    text = "APP HEAP: ${health.appJavaHeapMb}M + ${health.appNativeHeapMb}M nat",
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                )
                StatusPill(
                    text = "THERMAL: ${health.thermalStatusLabel} (${health.recommendedThreads}T)",
                    containerColor = if (health.isThermallyThrottled) Color(0xFFE65100) else MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = if (health.isThermallyThrottled) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                )
                StatusPill(
                    text = "SPEED: %.1f tok/s".format(engineState.tokensPerSecond),
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                )
                StatusPill(
                    text = "PREFILL: ${engineState.prefillMs} ms",
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                )
                StatusPill(
                    text = "TOKENS: ${engineState.tokenCount}",
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun ModelLoaderCard(
    engineState: LlmEngineManager.EngineState,
    isBusy: Boolean,
    onPickModel: () -> Unit,
    onLoadModel: () -> Unit,
    onUnloadModel: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "GGUF Model (Direct SAF File Descriptor — Zero Copy)",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )

            Text(
                text = if (engineState.savedModelName != null) {
                    "${engineState.savedModelName} (${engineState.savedModelSizeMb ?: "?"} MB)"
                } else {
                    "No .gguf file selected. Pick eduslm_qwen3_1.7b_v2_q4_k_m.gguf from Downloads."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onPickModel,
                    enabled = !isBusy,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                ) {
                    Text("Pick .gguf")
                }

                if (engineState.status == LlmEngineManager.ModelStatus.READY) {
                    OutlinedButton(
                        onClick = onUnloadModel,
                        enabled = !isBusy,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                    ) {
                        Text("Unload Model")
                    }
                } else {
                    FilledTonalButton(
                        onClick = onLoadModel,
                        enabled = !isBusy && engineState.savedModelUri != null,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                    ) {
                        Text(
                            if (engineState.status == LlmEngineManager.ModelStatus.LOADING) {
                                "Loading..."
                            } else {
                                "Load Model"
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VisualPointerBanner(
    latestFigureId: String,
    allFigures: List<String>
) {
    Surface(
        color = Color(0xFFD32F2F),
        contentColor = Color.White,
        shape = RoundedCornerShape(12.dp),
        shadowElevation = 4.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = "Visual Pointer Triggered -> $latestFigureId",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.ExtraBold,
                color = Color.White
            )
            if (allFigures.size > 1) {
                Text(
                    text = "All figures referenced: ${allFigures.joinToString(", ")}",
                    style = MaterialTheme.typography.labelMedium,
                    color = Color(0xFFFFEBEE)
                )
            }
        }
    }
}

@Composable
private fun StatusPill(
    text: String,
    containerColor: Color,
    contentColor: Color
) {
    Box(
        modifier = Modifier
            .background(color = containerColor, shape = RoundedCornerShape(8.dp))
            .padding(horizontal = 9.dp, vertical = 5.dp)
    ) {
        Text(
            text = text,
            color = contentColor,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold
        )
    }
}

private data class TamilTtsSample(
    val shortTitle: String,
    val subtitle: String,
    val text: String
)

private val TAMIL_TTS_SAMPLES = listOf(
    TamilTtsSample(
        shortTitle = "1. Style A (Photosynthesis)",
        subtitle = "Clean spoken Tamil + English science terms (no hyphen collisions)",
        text = "ரொம்ப சுலபமா சொல்றேன் பாருங்க. Photosynthesis அப்படிங்கிறது செடிகள் சூரிய ஒளி, தண்ணி, காத்துல இருக்கிற carbon dioxide மூணையும் வச்சு தனக்கு தேவையான உணவை தானே தயாரிச்சுக்கிற முறை. " +
            "இது இலையில இருக்கிற chloroplast உள்ளே நடக்கும். " +
            "கடைசியா நமக்கு சுவாசிக்க oxygen வெளிய வரும். இப்போ புரிஞ்சுதா?"
    ),
    TamilTtsSample(
        shortTitle = "2. Style A (Oersted + Pointer)",
        subtitle = "Spoken Tamil + English physics terms + <<POINT>> stripped",
        text = "நல்ல கேள்வி! Electric current போற கம்பியை சுத்தி ஒரு magnetic field உருவாகுது. " +
            "அதனாலதான் பக்கத்துல இருக்கிற compass needle திசை மாறுது. <<POINT: FIG_P159_1>> " +
            "இந்த Oersted experiment படத்தை பாருங்க, current இல்லன்னா எந்த deflection இருக்காது. " +
            "Current போன உடனே needle நகரும்."
    ),
    TamilTtsSample(
        shortTitle = "3. Style A (Ohm's Law)",
        subtitle = "Spoken Tamil + clean English electrical terms",
        text = "இதை ஒரு தண்ணி குழாய் உதாரணம் வச்சு ஈஸியா ஞாபகம் வச்சுக்கலாம். " +
            "குழாயில தண்ணி எவ்வளவு வேகமா போகுதோ அதுதான் current. " +
            "தண்ணியை பின்னாடி இருந்து தள்ளுற அழுத்தம்தான் voltage. " +
            "குழாய் உள்ளே இருக்கிற அடைப்புதான் resistance. " +
            "வெப்பநிலை மாறாம இருக்கும்போது, voltage அதிகமானா current அதிகமாகும். இதுதான் Ohm's law."
    ),
    TamilTtsSample(
        shortTitle = "4. Style A (Chemical Bonds)",
        subtitle = "Spoken Tamil + clean English chemistry terms",
        text = "இங்க பாருங்க, மூன்று முக்கியமான chemical bonds இருக்கு. " +
            "Ionic bond அப்படிங்கிறது ஒரு atom தன்னோட electron முழுசா இன்னொரு atom கிட்ட கொடுத்துடுறது. " +
            "Covalent bond அப்படிங்கிறது ரெண்டு atoms சேர்ந்து electrons பகிர்ந்துக்கிறது. " +
            "Coordinate bond அப்படிங்கிறது ஒரு atom மட்டுமே ரெண்டு electrons கொடுக்குறது."
    ),
    TamilTtsSample(
        shortTitle = "5. Old 27B Tamilized (Compare)",
        subtitle = "Old Tamilized English spelling for A/B comparison",
        text = "ஓ, நல்ல கேள்விப்பா! கரண்ட் போற கம்பியை சுத்தி ஒரு மேக்னடிக் ஃபீல்டு உருவாகுது. " +
            "அதனாலதான் காம்பஸ் நீடில் அதுல அலைன் ஆக ட்ரை பண்ணுது."
    )
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TamilTtsVoiceLabCard(
    ttsState: SpeechOutputEngine.TtsState,
    onSpeak: (String, PromptContract.StudyLanguage) -> Unit,
    onStop: () -> Unit,
    onSelectRate: (Float) -> Unit,
    onSelectPitch: (Float) -> Unit,
    onSelectBlendMode: (SpeechOutputEngine.BilingualBlendMode) -> Unit,
    onSelectVoice: (String) -> Unit,
    onOpenTtsSettings: () -> Unit
) {
    var activeSampleIndex by rememberSaveable { mutableStateOf(0) }
    var customText by rememberSaveable { mutableStateOf(TAMIL_TTS_SAMPLES.first().text) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Tamil-English TTS Voice Lab (Offline)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = ttsState.statusNote,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                OutlinedButton(
                    onClick = onOpenTtsSettings,
                    modifier = Modifier.heightIn(min = 38.dp)
                ) {
                    Text(
                        text = if (ttsState.tamilOfflineReady) "TTS Settings" else "Install ta-IN",
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }

            // 1. Bilingual Blending Mode Toggle (A/B test how Tamil <-> English transitions sound!)
            Text(
                text = "Tamil ↔ English Blending Mode:",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SpeechOutputEngine.BilingualBlendMode.entries.forEach { mode ->
                    val selected = ttsState.blendMode == mode
                    if (selected) {
                        Button(
                            onClick = { onSelectBlendMode(mode) },
                            modifier = Modifier.heightIn(min = 36.dp)
                        ) {
                            Text(mode.label, style = MaterialTheme.typography.labelSmall)
                        }
                    } else {
                        OutlinedButton(
                            onClick = { onSelectBlendMode(mode) },
                            modifier = Modifier.heightIn(min = 36.dp)
                        ) {
                            Text(mode.label, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }

            // 2. Speed, Pitch & Offline Tamil Voice Selector
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(0.92f to "0.92x", 1.0f to "1.0x", 1.08f to "1.08x").forEach { (rate, label) ->
                    val selected = kotlin.math.abs(ttsState.speechRate - rate) < 0.02f
                    if (selected) {
                        Button(
                            onClick = { onSelectRate(rate) },
                            modifier = Modifier.heightIn(min = 34.dp)
                        ) {
                            Text(label, style = MaterialTheme.typography.labelSmall)
                        }
                    } else {
                        OutlinedButton(
                            onClick = { onSelectRate(rate) },
                            modifier = Modifier.heightIn(min = 34.dp)
                        ) {
                            Text(label, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }

                listOf(0.90f to "P 0.90", 0.96f to "P 0.96", 1.04f to "P 1.04").forEach { (pitch, label) ->
                    val selected = kotlin.math.abs(ttsState.speechPitch - pitch) < 0.02f
                    if (selected) {
                        Button(
                            onClick = { onSelectPitch(pitch) },
                            modifier = Modifier.heightIn(min = 34.dp)
                        ) {
                            Text(label, style = MaterialTheme.typography.labelSmall)
                        }
                    } else {
                        OutlinedButton(
                            onClick = { onSelectPitch(pitch) },
                            modifier = Modifier.heightIn(min = 34.dp)
                        ) {
                            Text(label, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }

                ttsState.tamilVoiceNames.take(4).forEachIndexed { idx, voiceName ->
                    val selected = ttsState.selectedTamilVoice == voiceName
                    val label = "V${idx + 1} (${SpeechOutputEngine.shortVoiceLabel(voiceName)})"
                    if (selected) {
                        FilledTonalButton(
                            onClick = { onSelectVoice(voiceName) },
                            modifier = Modifier.heightIn(min = 34.dp)
                        ) {
                            Text(label, style = MaterialTheme.typography.labelSmall)
                        }
                    } else {
                        OutlinedButton(
                            onClick = { onSelectVoice(voiceName) },
                            modifier = Modifier.heightIn(min = 34.dp)
                        ) {
                            Text(label, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }

            // 6 1-Tap Comparison Buttons (tap plays immediately in ta-IN!)
            Text(
                text = "Tap any sample to play immediately in ta-IN:",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                TAMIL_TTS_SAMPLES.forEachIndexed { idx, sample ->
                    val isSelected = idx == activeSampleIndex
                    if (isSelected) {
                        Button(
                            onClick = {
                                activeSampleIndex = idx
                                customText = sample.text
                                onSpeak(sample.text, PromptContract.StudyLanguage.TA_EN)
                            },
                            enabled = ttsState.isInitialized,
                            modifier = Modifier.heightIn(min = 44.dp)
                        ) {
                            Text(sample.shortTitle, style = MaterialTheme.typography.labelMedium)
                        }
                    } else {
                        FilledTonalButton(
                            onClick = {
                                activeSampleIndex = idx
                                customText = sample.text
                                onSpeak(sample.text, PromptContract.StudyLanguage.TA_EN)
                            },
                            enabled = ttsState.isInitialized,
                            modifier = Modifier.heightIn(min = 44.dp)
                        ) {
                            Text(sample.shortTitle, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }

            Text(
                text = TAMIL_TTS_SAMPLES.getOrNull(activeSampleIndex)?.subtitle.orEmpty(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )

            OutlinedTextField(
                value = customText,
                onValueChange = { customText = it },
                label = { Text("Editable Tamil / Tanglish TTS Text") },
                minLines = 3,
                maxLines = 6,
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = { onSpeak(customText, PromptContract.StudyLanguage.TA_EN) },
                    enabled = ttsState.isInitialized && customText.isNotBlank(),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                ) {
                    Text("Speak ta-IN")
                }

                FilledTonalButton(
                    onClick = { onSpeak(customText, PromptContract.StudyLanguage.EN_IN) },
                    enabled = ttsState.isInitialized && customText.isNotBlank(),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                ) {
                    Text("Speak en-IN")
                }

                OutlinedButton(
                    onClick = onStop,
                    enabled = ttsState.isSpeaking,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Stop")
                }
            }
        }
    }
}
