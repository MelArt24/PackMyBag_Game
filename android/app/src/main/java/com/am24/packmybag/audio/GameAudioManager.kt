package com.am24.packmybag.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.Handler
import android.os.Looper
import androidx.annotation.MainThread
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.am24.packmybag.R

@MainThread
internal class GameAudioManager(context: Context) : DefaultLifecycleObserver {
    private val appContext = context.applicationContext
    private val preferences = appContext.getSharedPreferences("game_settings", Context.MODE_PRIVATE)
    private val settings = SoundEffectsSettings(
        savedValue = preferences.getBoolean(SOUND_EFFECTS, true),
        save = { preferences.edit().putBoolean(SOUND_EFFECTS, it).apply() },
    )
    val enabled = settings.enabled

    private val handler = Handler(Looper.getMainLooper())
    private val samples = mutableMapOf<GameSound, Int>()
    private val loaded = mutableSetOf<Int>()
    private var pool: SoundPool? = null
    private var resumed = false
    private var streamId = 0

    override fun onStart(owner: LifecycleOwner) {
        val soundPool = SoundPool.Builder()
            .setMaxStreams(1)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .build()
        pool = soundPool
        soundPool.setOnLoadCompleteListener { source, sample, status ->
            if (source === pool && status == 0) loaded.add(sample)
        }
        samples[GameSound.Transaction] = soundPool.load(appContext, R.raw.sfx_transaction, 1)
        samples[GameSound.Positive] = soundPool.load(appContext, R.raw.sfx_positive, 1)
        samples[GameSound.Negative] = soundPool.load(appContext, R.raw.sfx_negative, 1)
        samples[GameSound.Achievement] = soundPool.load(appContext, R.raw.sfx_achievement, 1)
    }

    override fun onResume(owner: LifecycleOwner) {
        resumed = true
    }

    override fun onPause(owner: LifecycleOwner) {
        resumed = false
        stopPlayback()
    }

    override fun onStop(owner: LifecycleOwner) {
        pool?.setOnLoadCompleteListener(null)
        pool?.release()
        pool = null
        loaded.clear()
        samples.clear()
    }

    fun setEnabled(enabled: Boolean) {
        settings.setEnabled(enabled)
        if (!enabled) stopPlayback()
    }

    fun play(sounds: List<GameSound>) {
        if (!resumed || !enabled.value) return
        sounds.forEachIndexed { index, sound ->
            if (index == 0) playLoaded(sound)
            // Give the 160 ms transaction cue room before its achievement cue.
            else handler.postDelayed({ playLoaded(sound) }, index * 180L)
        }
    }

    private fun playLoaded(sound: GameSound) {
        val activePool = pool ?: return
        val sample = samples[sound] ?: return
        if (!resumed || !enabled.value || sample !in loaded) return
        val started = activePool.play(sample, 1f, 1f, 1, 0, 1f)
        if (started != 0) streamId = started
    }

    private fun stopPlayback() {
        handler.removeCallbacksAndMessages(null)
        if (streamId != 0) pool?.stop(streamId)
        streamId = 0
    }

    private companion object {
        const val SOUND_EFFECTS = "sound_effects"
    }
}
