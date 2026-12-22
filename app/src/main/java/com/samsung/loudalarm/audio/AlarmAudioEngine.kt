package com.samsung.loudalarm.audio

import android.content.Context
import android.database.ContentObserver
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaPlayer
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.LoudnessEnhancer
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import com.samsung.loudalarm.model.AlarmItem
import com.samsung.loudalarm.model.BoostLevel
import com.samsung.loudalarm.model.SirenType

class AlarmAudioEngine(private val context: Context) {

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private var audioTrack: AudioTrack? = null
    private var streamThread: Thread? = null
    private var mediaPlayer: MediaPlayer? = null
    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var dynamicsProcessing: DynamicsProcessing? = null
    private var focusRequest: AudioFocusRequest? = null
    private var volumeObserver: ContentObserver? = null

    private var savedAlarmVolume: Int? = null
    private var lockedMaxVolume: Int = 0
    private var isVolumeLocked: Boolean = false
    private var isActive: Boolean = false

    private val volumeGuardRunnable = object : Runnable {
        override fun run() {
            if (!isActive || !isVolumeLocked) return
            enforceMaxAlarmVolume()
            mainHandler.postDelayed(this, 250L)
        }
    }

    private var previewStopRunnable: Runnable? = null

    fun startAlarm(alarm: AlarmItem) {
        stop()
        isActive = true
        requestAlarmAudioFocus()

        if (alarm.forceMaxVolume) {
            savedAlarmVolume = runCatching {
                audioManager.getStreamVolume(AudioManager.STREAM_ALARM)
            }.getOrNull()
            lockedMaxVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_ALARM)
            isVolumeLocked = true
            enforceMaxAlarmVolume()
            startVolumeWatchers()
        } else {
            isVolumeLocked = false
        }

        val customUri = alarm.customAudioUri
        if (!customUri.isNullOrBlank()) {
            val startedCustom = tryStartCustomAudio(
                uriString = customUri,
                boost = alarm.boostLevel,
                forceSpeaker = alarm.forceSpeaker,
                fallbackSiren = alarm.sirenType
            )
            if (startedCustom) return
        }

        startBuiltInSiren(
            sirenType = alarm.sirenType,
            boost = alarm.boostLevel,
            forceSpeaker = alarm.forceSpeaker
        )
    }

    fun startPreview(
        sirenType: SirenType,
        customAudioUri: String?,
        boostLevel: BoostLevel,
        forceSpeaker: Boolean,
        durationMs: Long = 3_000L,
        onComplete: () -> Unit
    ) {
        stop()
        isActive = true
        isVolumeLocked = false
        requestAlarmAudioFocus()

        savedAlarmVolume = runCatching {
            audioManager.getStreamVolume(AudioManager.STREAM_ALARM)
        }.getOrNull()
        runCatching {
            val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_ALARM)
            audioManager.setStreamVolume(AudioManager.STREAM_ALARM, maxVol, 0)
        }

        val startedCustom = if (!customAudioUri.isNullOrBlank()) {
            tryStartCustomAudio(customAudioUri, boostLevel, forceSpeaker, sirenType)
        } else {
            false
        }
        if (!startedCustom) {
            startBuiltInSiren(sirenType, boostLevel, forceSpeaker)
        }

        val stopTask = Runnable {
            stop()
            onComplete()
        }
        previewStopRunnable = stopTask
        mainHandler.postDelayed(stopTask, durationMs)
    }

    fun stop() {
        isActive = false
        isVolumeLocked = false

        previewStopRunnable?.let { mainHandler.removeCallbacks(it) }
        previewStopRunnable = null
        mainHandler.removeCallbacks(volumeGuardRunnable)

        volumeObserver?.let {
            runCatching { context.contentResolver.unregisterContentObserver(it) }
        }
        volumeObserver = null

        runCatching { loudnessEnhancer?.release() }
        loudnessEnhancer = null

        runCatching { dynamicsProcessing?.release() }
        dynamicsProcessing = null

        val thread = streamThread
        streamThread = null
        runCatching {
            audioTrack?.let { track ->
                runCatching { track.pause() }
                runCatching { track.flush() }
                if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                    runCatching { track.stop() }
                }
                track.release()
            }
        }
        audioTrack = null
        thread?.interrupt()
        runCatching { thread?.join(150L) }

        runCatching {
            mediaPlayer?.let { player ->
                if (player.isPlaying) {
                    player.stop()
                }
                player.release()
            }
        }
        mediaPlayer = null

        focusRequest?.let {
            runCatching { audioManager.abandonAudioFocusRequest(it) }
        }
        focusRequest = null

        savedAlarmVolume?.let { prev ->
            runCatching {
                audioManager.setStreamVolume(AudioManager.STREAM_ALARM, prev, 0)
            }
        }
        savedAlarmVolume = null
    }

    private fun alarmAudioAttributes(): AudioAttributes {
        return AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
    }

    private fun requestAlarmAudioFocus() {
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
            .setAudioAttributes(alarmAudioAttributes())
            .setAcceptsDelayedFocusGain(false)
            .setWillPauseWhenDucked(false)
            .build()
        focusRequest = req
        runCatching { audioManager.requestAudioFocus(req) }
    }

    private fun findBuiltInSpeaker(): AudioDeviceInfo? {
        val devices = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        return devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
    }

    private fun startBuiltInSiren(
        sirenType: SirenType,
        boost: BoostLevel,
        forceSpeaker: Boolean
    ) {
        val samples = SirenSynthesizer.generateLoopPcm16(sirenType)
        val pcmBytes = SirenSynthesizer.monoToStereoByteArray(samples)

        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(SirenSynthesizer.SAMPLE_RATE)
            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
            .build()

        val minBuf = AudioTrack.getMinBufferSize(
            SirenSynthesizer.SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_STEREO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(16_384)
        val bufferSize = maxOf(minBuf * 2, 32_768)

        val track = AudioTrack.Builder()
            .setAudioAttributes(alarmAudioAttributes())
            .setAudioFormat(format)
            .setBufferSizeInBytes(bufferSize)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        track.setVolume(1.0f)

        if (forceSpeaker) {
            findBuiltInSpeaker()?.let { speaker ->
                runCatching { track.preferredDevice = speaker }
            }
        }

        attachLoudnessBoost(track.audioSessionId, boost)
        track.play()
        audioTrack = track

        val loopThread = Thread({
            val chunkBytes = 16_384
            var offset = 0
            while (isActive && !Thread.currentThread().isInterrupted) {
                val len = minOf(chunkBytes, pcmBytes.size - offset)
                val written = runCatching {
                    track.write(pcmBytes, offset, len)
                }.getOrDefault(-1)
                if (written <= 0) break
                offset += written
                if (offset >= pcmBytes.size) {
                    offset = 0
                }
            }
        }, "SirenAudioLoop").apply {
            isDaemon = true
            priority = Thread.MAX_PRIORITY
        }
        streamThread = loopThread
        loopThread.start()
    }

    private fun tryStartCustomAudio(
        uriString: String,
        boost: BoostLevel,
        forceSpeaker: Boolean,
        fallbackSiren: SirenType
    ): Boolean {
        return try {
            val uri = Uri.parse(uriString)
            val player = MediaPlayer().apply {
                setAudioAttributes(alarmAudioAttributes())
                isLooping = true
                setDataSource(context, uri)
                setOnErrorListener { mp, _, _ ->
                    runCatching { mp.release() }
                    mediaPlayer = null
                    if (isActive) {
                        startBuiltInSiren(fallbackSiren, boost, forceSpeaker)
                    }
                    true
                }
                prepare()
                setVolume(1.0f, 1.0f)
                if (forceSpeaker && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    findBuiltInSpeaker()?.let { speaker ->
                        runCatching { preferredDevice = speaker }
                    }
                }
            }
            attachLoudnessBoost(player.audioSessionId, boost)
            player.start()
            mediaPlayer = player
            true
        } catch (_: Exception) {
            runCatching { mediaPlayer?.release() }
            mediaPlayer = null
            false
        }
    }

    private fun attachLoudnessBoost(audioSessionId: Int, boost: BoostLevel) {
        if (boost.gainMillibels > 0) {
            runCatching {
                loudnessEnhancer?.release()
                loudnessEnhancer = LoudnessEnhancer(audioSessionId).apply {
                    setTargetGain(boost.gainMillibels)
                    enabled = true
                }
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && boost.preGainDb > 0f) {
            runCatching {
                dynamicsProcessing?.release()
                val postEq = DynamicsProcessing.Eq(true, true, 3).apply {
                    // Boost Samsung speaker resonance band (800 Hz - 3.8 kHz)
                    setBand(0, DynamicsProcessing.EqBand(true, 800f, 2f))
                    setBand(1, DynamicsProcessing.EqBand(true, 3_800f, boost.presenceEqDb))
                    setBand(2, DynamicsProcessing.EqBand(true, 20_000f, 4f))
                }
                val limiter = DynamicsProcessing.Limiter(
                    true,
                    true,
                    0,
                    1.0f,
                    40.0f,
                    10.0f,
                    -0.5f,
                    8.0f
                )
                val config = DynamicsProcessing.Config.Builder(
                    DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                    2,
                    false,
                    0,
                    false,
                    0,
                    true,
                    3,
                    true
                )
                    .setInputGainAllChannelsTo(boost.preGainDb)
                    .setPostEqAllChannelsTo(postEq)
                    .setLimiterAllChannelsTo(limiter)
                    .build()

                dynamicsProcessing = DynamicsProcessing(0, audioSessionId, config).apply {
                    enabled = true
                }
            }
        }
    }

    private fun startVolumeWatchers() {
        val observer = object : ContentObserver(mainHandler) {
            override fun onChange(selfChange: Boolean) {
                if (isActive && isVolumeLocked) {
                    enforceMaxAlarmVolume()
                }
            }
        }
        volumeObserver = observer
        runCatching {
            context.contentResolver.registerContentObserver(
                Settings.System.CONTENT_URI,
                true,
                observer
            )
        }
        mainHandler.postDelayed(volumeGuardRunnable, 250L)
    }

    private fun enforceMaxAlarmVolume() {
        runCatching {
            val current = audioManager.getStreamVolume(AudioManager.STREAM_ALARM)
            if (current < lockedMaxVolume) {
                audioManager.setStreamVolume(AudioManager.STREAM_ALARM, lockedMaxVolume, 0)
            }
        }
    }
}
