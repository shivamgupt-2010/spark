package ai.antigem.ui.jarvis

import ai.antigem.data.jarvis.JarvisPreferences as P
import ai.antigem.i18n.L
import ai.antigem.ui.settings.SettingsSection
import ai.antigem.ui.settings.components.*
import ai.antigem.ui.settings.search.SearchableSetting
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ai.antigem.ui.settings.home.DirectoryLinks
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import ai.antigem.ui.settings.search.searchDependency
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.ui.Alignment
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
internal fun PausePreview() {
    val auto by P.autoSend.state.collectAsState()
    val silence by P.silenceMs.state.collectAsState()
    val mode by P.sendMode.state.collectAsState()
    SettingsPreview {
        Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.secondaryContainer) {
            Text(L.settings.assistants.speech, Modifier.padding(12.dp))
        }
        if (auto) {
            val duration = L.queue.seconds("%.1f".format(silence / 1000f))
            Text(if (mode == "pause") L.settings.assistants.fixedExample(duration) else L.settings.assistants.smartExample(duration))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LinearProgressIndicator(progress = { silence.coerceIn(600, 4000) / 4000f }, modifier = Modifier.weight(1f))
                Icon(Icons.AutoMirrored.Outlined.Send, null)
            }
        } else Text(L.jarvis.settings.manualSend)
    }
}

@Composable
internal fun WhenToSend() {
    PausePreview()
    val auto by P.autoSend.state.collectAsState()
    searchDependency(!auto, "jarvis.settings.sendAutomaticallyWhenIPause", L.jarvis.settings.sendAutomaticallyWhenIPause) {
        it == "settings.assistants.pauseType"
    }
    SettingsCardRow {
        SearchableSetting(SettingsSection.JARVIS_SEND, L.jarvis.settings.sendAutomaticallyWhenIPause, hint = L.jarvis.settings.offNothingIsSentWhileYou, keywords = "auto send silence", jarvis = "jarvis_auto_send") {
            SettingsSwitch(L.jarvis.settings.sendAutomaticallyWhenIPause, P.autoSend.state.collectAsState().value, P.autoSend::set, hint = L.jarvis.settings.offNothingIsSentWhileYou)
        }
        if (auto) {
            SettingsRule()
            SearchableSetting(SettingsSection.JARVIS_SEND, L.settings.assistants.pauseType, jarvis = "jarvis_auto_send_style") {
                SettingsChoice(L.settings.assistants.pauseType, if (P.sendMode.state.collectAsState().value == "pause") "pause" else "smart",
                    listOf("smart" to L.jarvis.settings.smartPause, "pause" to L.jarvis.settings.fixedPause), P.sendMode::set)
            }
            JarvisHint(if (P.sendMode.state.collectAsState().value == "pause") L.jarvis.settings.sentAfterAFixedPauseA else L.jarvis.settings.jarvisWaitsLongerWhenYouSound)
        }
        SettingsRule()
        SearchableSetting(SettingsSection.JARVIS_SEND, L.jarvis.settings.pauseBeforeSending, keywords = "silence delay seconds", jarvis = "jarvis_pause_seconds") {
            JarvisInset {
                SettingsSlider(L.jarvis.settings.pauseBeforeSending, P.silenceMs.state.collectAsState().value.toFloat(), 600f..4000f, 0,
                    format = { L.queue.seconds("%.1f".format(it / 1000f)) }, adjustment = 100f, onChange = { P.silenceMs.set(it.roundToInt()) })
            }
        }
        SettingsRule()
        SearchableSetting(SettingsSection.JARVIS_SEND, L.jarvis.settings.answersToJarvisQuestions, keywords = "reply send pause", jarvis = "jarvis_answer_send") {
            SettingsChoice(L.jarvis.settings.answersToJarvisQuestions, P.answerSend.state.collectAsState().value,
                listOf("same" to L.jarvis.settings.likeEverythingElse, "auto" to L.jarvis.settings.sendOnPause), P.answerSend::set)
        }
        JarvisHint(if (P.answerSend.state.collectAsState().value == "auto") L.jarvis.settings.whenJarvisJustAskedYouSomething else L.jarvis.settings.answersAreSentExactlyLikeEverything)
    }
    SendPhrases()
}

@Composable
internal fun FollowUp() {
    val listenAfter by P.listenAfter.state.collectAsState()
    searchDependency(listenAfter == "never", "jarvis.settings.afterJarvisSpeaksListenForYour",
        L.jarvis.settings.afterJarvisSpeaksListenForYour) { it == "jarvis.settings.waitForAReply" }
    SettingsCardRow {
        SearchableSetting(SettingsSection.JARVIS_FOLLOW_UP, L.jarvis.settings.afterJarvisSpeaksListenForYour, keywords = "follow up microphone reply", jarvis = "jarvis_listen_after") {
            SettingsChoice(L.jarvis.settings.afterJarvisSpeaksListenForYour, P.listenAfter.state.collectAsState().value,
                listOf("auto" to L.jarvis.settings.whenItExpectsAnAnswer, "always" to L.common.always, "never" to L.common.never), P.listenAfter::set)
        }
        JarvisHint(when (listenAfter) {
            "always" -> L.jarvis.settings.theMicrophoneOpensAfterEveryAnswer
            "never" -> L.jarvis.settings.theMicrophoneOnlyOpensWhenYou
            else -> L.jarvis.settings.jarvisDecidesAfterDoneWantMe
        })
        if (listenAfter != "never") {
            SettingsRule()
            SearchableSetting(SettingsSection.JARVIS_FOLLOW_UP, L.jarvis.settings.waitForAReply, hint = L.jarvis.settings.ifYouSayNothingAtAll, keywords = "follow up seconds timeout", jarvis = "jarvis_follow_up_seconds") {
                JarvisInset {
                    SettingsSlider(L.jarvis.settings.waitForAReply, P.followUpSeconds.state.collectAsState().value.toFloat(), 2f..30f, 0,
                        format = { L.queue.seconds(it.roundToInt()) }, adjustment = 1f, onChange = { P.followUpSeconds.set(it.roundToInt()) })
                }
            }
        }
        SettingsRule()
        SearchableSetting(SettingsSection.JARVIS_FOLLOW_UP, L.jarvis.settings.longestSingleMessage, keywords = "max capture length seconds", jarvis = "jarvis_max_listen_seconds") {
            JarvisInset {
                SettingsSlider(L.jarvis.settings.longestSingleMessage, P.maxListenSeconds.state.collectAsState().value.toFloat(), 15f..300f, 0,
                    format = { L.queue.seconds(it.roundToInt()) }, adjustment = 1f, onChange = { P.maxListenSeconds.set(it.roundToInt()) })
            }
        }
    }
    SettingsCardRow {
        SearchableSetting(SettingsSection.JARVIS_FOLLOW_UP, L.jarvis.settings.talkingToOtherPeopleNearby, keywords = "side talk ignore conversation", jarvis = "jarvis_side_talk") {
            SettingsChoice(L.jarvis.settings.talkingToOtherPeopleNearby, P.sideTalk.state.collectAsState().value,
                listOf("off" to L.common.off, "smart" to L.jarvis.settings.smart, "strict" to L.jarvis.settings.strict), P.sideTalk::set)
        }
        JarvisHint(when (P.sideTalk.state.collectAsState().value) {
            "off" -> L.jarvis.settings.everythingHeardIsForJarvis
            "strict" -> L.jarvis.settings.duringFollowUpListeningJarvisOnly
            else -> L.jarvis.settings.duringFollowUpListeningJarvisIgnores
        })
    }
}

@Composable
internal fun Interruptions(open: (SettingsSection) -> Unit) {
    SettingsCardRow {
        SearchableSetting(SettingsSection.JARVIS_INTERRUPTIONS, L.jarvis.settings.speakingWhileJarvisIsStillWorking, keywords = "interrupt queue busy", jarvis = "jarvis_busy_behavior") {
            SettingsChoice(L.jarvis.settings.speakingWhileJarvisIsStillWorking, P.busyBehavior.state.collectAsState().value,
                listOf("queue" to L.jarvis.settings.waitForIt, "interrupt" to L.jarvis.settings.alwaysInterrupt, "smart" to L.jarvis.settings.myInterruptPhrases), P.busyBehavior::set)
        }
        if (P.busyBehavior.state.collectAsState().value == "smart") JarvisHint(L.jarvis.settings.onlyAMessageThatStartsWith)
    }
    DirectoryLinks(SettingsSection.JARVIS_SHORTCUTS to Icons.Outlined.KeyboardVoice, open = open)
}

@Composable
internal fun Recognition() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val engine by P.sttEngine.state.collectAsState()
    val selectedWhisper by P.sttWhisperModel.state.collectAsState()
    val allowFallback by P.allowDeviceSttFallback.state.collectAsState()
    val apiUrl by P.sttApiUrl.state.collectAsState()
    val apiModel by P.sttApiModel.state.collectAsState()
    val states by ai.antigem.data.jarvis.voice.JarvisVoiceModels.states.collectAsState()
    LaunchedEffect(Unit) { ai.antigem.data.jarvis.voice.JarvisVoiceModels.refreshStates(context) }

    SettingsCardRow {
        SearchableSetting(SettingsSection.JARVIS_RECOGNITION, L.jarvis.settings.speechRecognition, hint = "Jarvis uses its own beep-free AudioRecord engine instead of mobile SpeechRecognizer.", keywords = "stt transcription dictation whisper offline beep") {
            SettingsChoice(
                L.jarvis.settings.speechRecognition,
                engine,
                listOf(
                    "spark_local" to "Jarvis Offline (Whisper EN+HI)",
                    "spark_api" to "Jarvis Cloud / Custom API",
                    "auto" to L.jarvis.settings.sameAsAgent,
                    "claude" to L.common.claude,
                    "agy" to L.common.antigravity,
                    "android" to "Mobile SpeechRecognizer (beeps)"
                ),
                P.sttEngine::set
            )
        }
        JarvisHint(when (engine) {
            "spark_local" -> "100% offline on-device Whisper on raw 16 kHz AudioRecord. Zero Google/OEM beeps."
            "spark_api" -> "Uses raw 16 kHz AudioRecord + your Groq / OpenAI / self-hosted Whisper URL. Zero OS beeps."
            "android" -> "Uses the phone's built-in SpeechRecognizer (may play system start/stop beeps)."
            else -> "Uses the selected agent's voice stream when available; ShivAI uses Jarvis' own beep-free STT."
        })
        SettingsRule()
        SearchableSetting(SettingsSection.JARVIS_RECOGNITION, L.jarvis.settings.languageEGEnHiEs, keywords = "speech recognition locale hindi hinglish auto") {
            JarvisInset {
                SettingsField(
                    "Language (auto, en, hi, es...)",
                    P.sttLanguage.state.collectAsState().value,
                    Modifier.fillMaxWidth(),
                    secret = false,
                    example = "auto (English + Hindi / Hinglish)",
                    changed = P.sttLanguage::set
                )
            }
        }
        SettingsRule()
        SearchableSetting(
            SettingsSection.JARVIS_RECOGNITION,
            "Allow mobile SpeechRecognizer fallback",
            hint = "Off by default. Turn on only if you want Jarvis to fall back to the phone's recognizer (may beep).",
            keywords = "fallback mobile android beep"
        ) {
            SettingsSwitch(
                "Allow mobile SpeechRecognizer fallback",
                allowFallback,
                P.allowDeviceSttFallback::set,
                hint = "Off by default to stay beep-free and independent of mobile STT."
            )
        }
    }

    if (engine == "spark_local" || engine == "auto") {
        SettingsCardRow {
            JarvisInset {
                Text("Offline Whisper Models (EN + HI + Hinglish)", style = MaterialTheme.typography.titleSmall)
                JarvisHint("Downloaded once into private app storage. Used for both hands-free wake phrase and commands with zero beeps.")
            }
            ai.antigem.data.jarvis.voice.JarvisVoiceModels.STT_MODELS.forEachIndexed { idx, spec ->
                if (idx > 0) SettingsRule()
                val st = states[spec.id] ?: ai.antigem.data.jarvis.voice.JarvisVoiceModels.DownloadState.Idle
                val installed = st is ai.antigem.data.jarvis.voice.JarvisVoiceModels.DownloadState.Installed
                val active = selectedWhisper == spec.id
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(spec.title, style = MaterialTheme.typography.bodyLarge)
                            Text("${spec.sizeMb} MB · ${spec.subtitle}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        when (st) {
                            is ai.antigem.data.jarvis.voice.JarvisVoiceModels.DownloadState.Installed -> {
                                if (!active) TextButton(onClick = { P.sttWhisperModel.set(spec.id) }) { Text("Use") }
                                else Text("Active", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                IconButton(onClick = { ai.antigem.data.jarvis.voice.JarvisVoiceModels.delete(context, spec.id) }) {
                                    Icon(Icons.Outlined.Delete, contentDescription = "Delete model")
                                }
                            }
                            is ai.antigem.data.jarvis.voice.JarvisVoiceModels.DownloadState.Downloading -> {
                                Text("${(st.progress * 100).roundToInt()}%", style = MaterialTheme.typography.labelMedium)
                            }
                            is ai.antigem.data.jarvis.voice.JarvisVoiceModels.DownloadState.Extracting -> {
                                Text("Unpacking…", style = MaterialTheme.typography.labelMedium)
                            }
                            else -> {
                                FilledTonalButton(onClick = {
                                    scope.launch {
                                        val r = ai.antigem.data.jarvis.voice.JarvisVoiceModels.download(context, spec.id)
                                        if (r.isSuccess && (selectedWhisper.isBlank() || !ai.antigem.data.jarvis.voice.JarvisVoiceModels.isInstalled(context, selectedWhisper))) {
                                            P.sttWhisperModel.set(spec.id)
                                        }
                                    }
                                }) { Text(if (st is ai.antigem.data.jarvis.voice.JarvisVoiceModels.DownloadState.Error) "Retry" else "Download") }
                            }
                        }
                    }
                    when (st) {
                        is ai.antigem.data.jarvis.voice.JarvisVoiceModels.DownloadState.Downloading ->
                            LinearProgressIndicator(progress = { st.progress }, modifier = Modifier.fillMaxWidth())
                        is ai.antigem.data.jarvis.voice.JarvisVoiceModels.DownloadState.Extracting ->
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        is ai.antigem.data.jarvis.voice.JarvisVoiceModels.DownloadState.Error ->
                            Text(st.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        else -> Unit
                    }
                    if (installed && active) {
                        Text("Ready for beep-free offline speech & wake phrase.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }

    if (engine == "spark_api") {
        var editingKey by remember { mutableStateOf(false) }
        var keySaved by remember { mutableStateOf(false) }
        val validOrigin = remember(apiUrl) { ai.antigem.data.jarvis.voice.JarvisCustomSttApi.normalizedOrigin(apiUrl) }
        LaunchedEffect(apiUrl, editingKey) {
            keySaved = ai.antigem.data.jarvis.voice.JarvisCustomSttApi.hasValidKey(apiUrl)
        }
        SettingsCardRow {
            JarvisInset {
                Text("Cloud / Self-Hosted Whisper API", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        P.sttApiUrl.set(ai.antigem.data.jarvis.voice.JarvisCustomSttApi.PRESET_GROQ_URL)
                        P.sttApiModel.set(ai.antigem.data.jarvis.voice.JarvisCustomSttApi.PRESET_GROQ_MODEL)
                    }) { Text("Groq") }
                    OutlinedButton(onClick = {
                        P.sttApiUrl.set(ai.antigem.data.jarvis.voice.JarvisCustomSttApi.PRESET_OPENAI_URL)
                        P.sttApiModel.set(ai.antigem.data.jarvis.voice.JarvisCustomSttApi.PRESET_OPENAI_MODEL)
                    }) { Text("OpenAI") }
                    OutlinedButton(onClick = {
                        P.sttApiUrl.set(ai.antigem.data.jarvis.voice.JarvisCustomSttApi.PRESET_LOCAL_URL)
                        P.sttApiModel.set(ai.antigem.data.jarvis.voice.JarvisCustomSttApi.PRESET_LOCAL_MODEL)
                    }) { Text("Local") }
                }
                SettingsField(
                    "STT Base URL (HTTPS or localhost)",
                    apiUrl,
                    Modifier.fillMaxWidth(),
                    secret = false,
                    error = if (apiUrl.isNotBlank() && validOrigin == null) "Use https:// or http://127.0.0.1" else null,
                    example = ai.antigem.data.jarvis.voice.JarvisCustomSttApi.PRESET_GROQ_URL,
                    changed = P.sttApiUrl::set
                )
                SettingsField(
                    "STT Model",
                    apiModel,
                    Modifier.fillMaxWidth(),
                    secret = false,
                    example = ai.antigem.data.jarvis.voice.JarvisCustomSttApi.PRESET_GROQ_MODEL,
                    changed = P.sttApiModel::set
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f)) {
                        Text("API Key (Keystore encrypted)", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            if (keySaved) "Saved for ${validOrigin.orEmpty()}"
                            else if (ai.antigem.data.jarvis.voice.JarvisCustomSttApi.isLoopbackUrl(apiUrl)) "Optional for local servers"
                            else "Not set",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    TextButton(enabled = validOrigin != null, onClick = { editingKey = true }) {
                        Text(if (keySaved) "Change" else "Set key")
                    }
                }
            }
        }
        if (editingKey) {
            var draft by remember { mutableStateOf("") }
            var err by remember { mutableStateOf<String?>(null) }
            AlertDialog(
                onDismissRequest = { editingKey = false },
                title = { Text("STT API Key") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Stored encrypted with Android Keystore AES-256-GCM bound to ${validOrigin.orEmpty()}.", style = MaterialTheme.typography.bodySmall)
                        SettingsField("API Key", draft, Modifier.fillMaxWidth(), secret = true, changed = { draft = it })
                        err?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        scope.launch {
                            val r = ai.antigem.data.jarvis.voice.JarvisCustomSttApi.saveKey(apiUrl, draft)
                            if (r.isSuccess) editingKey = false
                            else err = r.exceptionOrNull()?.message ?: "Failed to save key"
                        }
                    }) { Text(L.common.save) }
                },
                dismissButton = {
                    TextButton(onClick = { editingKey = false }) { Text(L.common.cancel) }
                }
            )
        }
    }
}
