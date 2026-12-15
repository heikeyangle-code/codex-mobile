package app.codex.ui.chat

import android.Manifest
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.util.Base64
import androidx.core.content.ContextCompat
import androidx.compose.runtime.DisposableEffect
import app.codex.protocol.ThreadRealtimeAudioChunk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive as coroutineIsActive
import kotlinx.coroutines.withContext
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.codex.core.i18n.tr
import app.codex.protocol.AccountVoiceOption
import app.codex.protocol.CodexSessionState
import app.codex.runtime.CodexAppServerHost
import app.codex.ui.effects.codexSquircle
import app.codex.ui.models.CodexChip
import app.codex.ui.models.CodexInsetField
import app.codex.ui.models.DestructiveAction
import app.codex.ui.models.PrimaryAction
import app.codex.ui.theme.CodexRadii
import app.codex.ui.theme.CodexTabularMonoStyle
import app.codex.ui.theme.LocalCodexPalette
import com.composables.icons.lucide.ArrowUp
import com.composables.icons.lucide.AudioLines
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Mic
import com.composables.icons.lucide.MicOff
import com.composables.icons.lucide.X
import kotlinx.coroutines.launch

/**
 * GPT-Live Realtime Voice Session modal sheet wired directly to upstream `thread/realtime/...`
 * RPCs (`start`, `stop`, `appendText`, `appendSpeech`, `listVoices`) and `account/voiceSettings/read|write`.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun CodexRealtimeVoiceSheet(
    session: CodexSessionState,
    onDismiss: () -> Unit,
) {
    val p = LocalCodexPalette.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    val rt = session.realtimeSession
    val isActive = rt?.active == true
    val tid = session.activeThreadId

    var voices by remember { mutableStateOf<List<AccountVoiceOption>>(emptyList()) }
    var selectedVoice by remember { mutableStateOf("") }
    var inputDraft by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var dictating by remember { mutableStateOf(false) }
    var streamingMic by remember { mutableStateOf(false) }
    var audioCaptureJob by remember { mutableStateOf<Job?>(null) }

    // Live PCM16 AudioTrack playback for server `thread/realtime/outputAudio/delta`
    val audioTrack = remember {
        runCatching {
            val minBuf = AudioTrack.getMinBufferSize(
                24000,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            ).coerceAtLeast(4800)
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(24000)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build(),
                )
                .setBufferSizeInBytes(minBuf * 2)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
                .apply { play() }
        }.getOrNull()
    }
    DisposableEffect(Unit) {
        onDispose {
            audioCaptureJob?.cancel()
            runCatching { audioTrack?.stop() }
            runCatching { audioTrack?.release() }
        }
    }
    LaunchedEffect(rt?.audioChunkSeq) {
        val chunk = rt?.lastAudioChunk ?: return@LaunchedEffect
        val track = audioTrack ?: return@LaunchedEffect
        withContext(Dispatchers.IO) {
            runCatching {
                val pcm = Base64.decode(chunk.data, Base64.DEFAULT)
                if (pcm.isNotEmpty()) {
                    track.write(pcm, 0, pcm.size)
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        val client = CodexAppServerHost.shared.client ?: return@LaunchedEffect
        runCatching { client.remote.readVoiceSettings() }.onSuccess { vs ->
            selectedVoice = vs.selected
            voices = vs.voices
        }
        if (voices.isEmpty()) {
            val raw = runCatching { client.realtime.listVoices() }.getOrDefault(emptyList())
            if (raw.isNotEmpty()) {
                voices = raw.map { AccountVoiceOption(voice = it, name = it) }
                if (selectedVoice.isBlank()) selectedVoice = raw.first()
            }
        }
    }

    val lines = rt?.lines.orEmpty()
    LaunchedEffect(lines.size, lines.lastOrNull()?.text?.length) {
        if (lines.isNotEmpty()) listState.scrollToItem(lines.lastIndex)
    }

    CodexDesktopSheet(
        onDismiss = onDismiss,
        maxHeightFraction = 0.88f,
        showHeader = false,
        contentPaddingHorizontal = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.78f),
        ) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(if (isActive) p.successSoft else p.accentSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Lucide.AudioLines,
                        contentDescription = null,
                        tint = if (isActive) p.success else p.accent,
                        modifier = Modifier.size(17.dp),
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        text = tr("实时语音会话", "Realtime Voice Session"),
                        style = MaterialTheme.typography.titleMedium,
                        color = p.ink,
                    )
                    Text(
                        text = when {
                            isActive -> tr("已连接 · 实时双向转录与语音回复", "Connected · Live bidirectional transcript")
                            tid == null -> tr("请先发送一条消息以创建线程", "Start or open a thread first")
                            else -> tr("通过 Codex App Server 建立低延迟实时会话", "Low-latency realtime session via Codex App Server")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isActive) p.success else p.inkMuted,
                    )
                }
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(p.surfaceWell)
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Lucide.X, tr("关闭", "Close"), tint = p.inkSecondary, modifier = Modifier.size(15.dp))
                }
            }

            // Voice selector chips
            if (voices.isNotEmpty()) {
                FlowRow(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    voices.take(8).forEach { opt ->
                        CodexChip(
                            text = opt.displayName,
                            selected = selectedVoice == opt.voice,
                            onClick = {
                                selectedVoice = opt.voice
                                val client = CodexAppServerHost.shared.client ?: return@CodexChip
                                scope.launch {
                                    runCatching { client.remote.writeVoiceSettings(opt.voice) }
                                }
                            },
                        )
                    }
                }
            }

            // Output modality toggle (Audio vs Text) + Start / Stop session bar
            var outputModality by remember { mutableStateOf("audio") }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CodexChip(
                    text = tr("语音+字幕", "Audio + Text"),
                    selected = outputModality == "audio",
                    onClick = { if (!isActive) outputModality = "audio" },
                )
                CodexChip(
                    text = tr("纯字幕", "Text Only"),
                    selected = outputModality == "text",
                    onClick = { if (!isActive) outputModality = "text" },
                )
                Spacer(Modifier.weight(1f))
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!isActive) {
                    PrimaryAction(
                        text = if (busy) tr("正在连接…", "Connecting…") else tr("启动实时会话", "Start Realtime Session"),
                        enabled = !busy,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            busy = true
                            errorMsg = null
                            scope.launch {
                                runCatching {
                                    val client = CodexAppServerHost.shared.ensureConnected(context = ctx).getOrThrow()
                                    val targetTid = session.activeThreadId ?: run {
                                        val started = client.threads.start(
                                            app.codex.protocol.ThreadStartParams(
                                                model = session.activeModel,
                                                modelProvider = session.activeModelProvider,
                                                cwd = CodexChatController.shared.defaultGuestWorkspace(ctx),
                                            ),
                                        )
                                        CodexAppServerHost.shared.updateSession { s ->
                                            app.codex.protocol.CodexStateReducer.onThreadHydrated(
                                                state = s,
                                                thread = started.thread,
                                                model = started.model,
                                                modelProvider = started.modelProvider,
                                                cwd = started.cwd,
                                            )
                                        }
                                        started.thread.id
                                    }
                                    client.realtime.start(threadId = targetTid, outputModality = outputModality)
                                }.onFailure { err ->
                                    errorMsg = err.message
                                }
                                busy = false
                            }
                        },
                    )
                } else {
                    DestructiveAction(
                        text = tr("结束实时会话", "Stop Session"),
                        modifier = Modifier.weight(1f),
                        onClick = {
                            val targetTid = tid ?: return@DestructiveAction
                            val client = CodexAppServerHost.shared.client ?: return@DestructiveAction
                            scope.launch {
                                runCatching { client.realtime.stop(targetTid) }
                                    .onFailure { errorMsg = it.message }
                            }
                        },
                    )
                }
            }

            val errToShow = errorMsg ?: rt?.lastError
            if (!errToShow.isNullOrBlank()) {
                Text(
                    text = errToShow,
                    style = MaterialTheme.typography.bodySmall,
                    color = p.danger,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }

            // Live scrolling realtime transcript
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (lines.isEmpty()) {
                    item(key = "rt_empty") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 28.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = tr(
                                    "启动后可通过语音听写或文字向实时会话发话，转录内容会实时流式显示。",
                                    "Start the session and speak or type to stream live responses from Codex.",
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = p.inkMuted,
                            )
                        }
                    }
                } else {
                    items(lines, key = { it.id }) { line ->
                        val isUser = line.role == "user"
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
                        ) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (isUser) p.surfaceRaised else p.surface,
                                border = BorderStroke(0.5.dp, p.border),
                            ) {
                                Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                                    Text(
                                        text = if (isUser) tr("你", "You") else "Codex",
                                        style = CodexTabularMonoStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                                        color = if (isUser) p.accent else p.inkMuted,
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = line.text,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = p.ink,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Bottom speech / text turn bar
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = p.surface,
                border = BorderStroke(0.5.dp, p.border),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(if (dictating || streamingMic) p.danger else p.surfaceWell)
                            .border(0.5.dp, p.border, CircleShape)
                            .clickable(enabled = isActive && tid != null) {
                                val targetTid = tid ?: return@clickable
                                val client = CodexAppServerHost.shared.client ?: return@clickable
                                val hasMicPerm = ContextCompat.checkSelfPermission(
                                    ctx,
                                    Manifest.permission.RECORD_AUDIO,
                                ) == PackageManager.PERMISSION_GRANTED
                                if (streamingMic) {
                                    audioCaptureJob?.cancel()
                                    audioCaptureJob = null
                                    streamingMic = false
                                } else if (dictating) {
                                    CodexVoiceHelper.shared.stopDictation()
                                    dictating = false
                                } else if (hasMicPerm) {
                                    streamingMic = true
                                    audioCaptureJob = scope.launch(Dispatchers.IO) {
                                        val sampleRate = 24000
                                        val minBuf = AudioRecord.getMinBufferSize(
                                            sampleRate,
                                            AudioFormat.CHANNEL_IN_MONO,
                                            AudioFormat.ENCODING_PCM_16BIT,
                                        ).coerceAtLeast(4800)
                                        val recorder = runCatching {
                                            AudioRecord(
                                                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                                                sampleRate,
                                                AudioFormat.CHANNEL_IN_MONO,
                                                AudioFormat.ENCODING_PCM_16BIT,
                                                minBuf * 2,
                                            )
                                        }.getOrNull()
                                        if (recorder == null || recorder.state != AudioRecord.STATE_INITIALIZED) {
                                            withContext(Dispatchers.Main) {
                                                streamingMic = false
                                                errorMsg = tr("无法初始化麦克风录音", "Could not initialize microphone")
                                            }
                                            runCatching { recorder?.release() }
                                            return@launch
                                        }
                                        val buf = ByteArray(4800) // ~100ms PCM16 @ 24kHz
                                        try {
                                            recorder.startRecording()
                                            while (coroutineIsActive) {
                                                val read = recorder.read(buf, 0, buf.size)
                                                if (read > 0) {
                                                    val b64 = Base64.encodeToString(buf, 0, read, Base64.NO_WRAP)
                                                    runCatching {
                                                        client.realtime.appendAudio(
                                                            threadId = targetTid,
                                                            audio = ThreadRealtimeAudioChunk(
                                                                data = b64,
                                                                sampleRate = sampleRate,
                                                                numChannels = 1,
                                                                samplesPerChannel = read / 2,
                                                            ),
                                                        )
                                                    }
                                                }
                                            }
                                        } finally {
                                            runCatching { recorder.stop() }
                                            runCatching { recorder.release() }
                                            withContext(Dispatchers.Main) { streamingMic = false }
                                        }
                                    }
                                } else {
                                    dictating = true
                                    CodexVoiceHelper.shared.startDictation(ctx) { spoken ->
                                        dictating = false
                                        scope.launch {
                                            runCatching { client.realtime.appendSpeech(targetTid, spoken) }
                                                .onFailure { errorMsg = it.message }
                                        }
                                    }
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (dictating || streamingMic) Lucide.MicOff else Lucide.Mic,
                            contentDescription = null,
                            tint = if (dictating || streamingMic) Color.White else p.inkSecondary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    CodexInsetField(
                        value = inputDraft,
                        onValueChange = { inputDraft = it },
                        placeholder = tr("输入实时会话消息…", "Send message to live session…"),
                        monospace = false,
                        modifier = Modifier.weight(1f),
                    )
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(if (isActive && inputDraft.isNotBlank()) p.ctaBg else p.surfaceWell)
                            .clickable(enabled = isActive && inputDraft.isNotBlank() && tid != null) {
                                val text = inputDraft.trim()
                                inputDraft = ""
                                val targetTid = tid ?: return@clickable
                                val client = CodexAppServerHost.shared.client ?: return@clickable
                                scope.launch {
                                    runCatching { client.realtime.appendText(targetTid, text) }
                                        .onFailure { errorMsg = it.message }
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Lucide.ArrowUp,
                            contentDescription = null,
                            tint = if (isActive && inputDraft.isNotBlank()) p.ctaInk else p.inkMuted,
                            modifier = Modifier.size(17.dp),
                        )
                    }
                }
            }
        }
    }
}
