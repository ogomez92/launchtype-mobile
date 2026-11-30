package com.oriolgomez.launchtype.services

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.SoundPool
import java.io.File

/**
 * The desktop app's sound cues, played from `Documents/sounds` (so the user
 * can swap them through a backup) with nothing but silence as the fallback
 * for a missing file, like the desktop. The short cues go through a
 * [SoundPool] so a keystroke's click is instant and overlapping; the long
 * ones (the logo, the alarm) through [MediaPlayer], which handles any
 * length and any format the device decodes.
 *
 * The audio is flagged as UI sonification: it never takes audio focus, so
 * TalkBack speech is neither ducked nor interrupted by a cue.
 */
class AndroidSoundPlayer(
    context: Context,
    private val soundsDirectory: File,
    override var enabled: Boolean,
) : SoundPlayer {
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    private val pool = SoundPool.Builder()
        .setMaxStreams(4)
        .setAudioAttributes(attributes)
        .build()

    /** File path to pool sample id. */
    private val samples = HashMap<String, Int>()
    private val loaded = HashSet<Int>()
    /** Samples asked for before their load finished; they play on arrival. */
    private val pendingPlay = HashSet<Int>()
    private val players = HashMap<String, MediaPlayer>()
    private val appContext = context.applicationContext

    init {
        pool.setOnLoadCompleteListener { _, sampleId, status ->
            if (status == 0) {
                loaded.add(sampleId)
                if (pendingPlay.remove(sampleId)) {
                    pool.play(sampleId, 1f, 1f, 1, 0, 1f)
                }
            } else {
                pendingPlay.remove(sampleId)
            }
        }
        // Warm the short cues so the first keystroke clicks on time.
        for (cue in Cue.entries) {
            resolve(cue.fileName)?.takeIf { usesPool(it) }?.let { sample(it) }
        }
    }

    override fun play(cue: Cue) {
        playFile(cue.fileName)
    }

    override fun playAlert(name: String?, fallback: Cue) {
        // A sound named but missing (not brought along by the backup, say)
        // still rings: silence is the one thing an alert must not be.
        if (!name.isNullOrEmpty() && resolve(name) != null) {
            playFile(name)
        } else {
            play(fallback)
        }
    }

    private fun playFile(name: String) {
        if (!enabled) {
            return
        }
        val file = resolve(name) ?: return
        if (usesPool(file)) {
            val id = sample(file)
            if (id in loaded) {
                pool.play(id, 1f, 1f, 1, 0, 1f)
            } else {
                pendingPlay.add(id)
            }
        } else {
            playLong(file)
        }
    }

    private fun sample(file: File): Int =
        samples.getOrPut(file.path) { pool.load(file.path, 1) }

    private fun playLong(file: File) {
        try {
            val player = players.getOrPut(file.path) {
                MediaPlayer().apply {
                    setAudioAttributes(attributes)
                    setDataSource(appContext, android.net.Uri.fromFile(file))
                    prepare()
                }
            }
            if (player.isPlaying) {
                player.seekTo(0)
            } else {
                player.seekTo(0)
                player.start()
            }
        } catch (error: Exception) {
            players.remove(file.path)?.release()
        }
    }

    /** Short wav cues suit the pool; anything long or compressed is left to
     * the media player, which streams rather than decoding whole. */
    private fun usesPool(file: File): Boolean =
        file.name.lowercase().endsWith(".wav") && file.length() <= POOL_LIMIT_BYTES

    /** A missing file is a silent no-op, like the desktop app. Stored values
     * may be folder-relative ("alarms/dawn.wav"); only the file name counts. */
    private fun resolve(name: String): File? = SoundFiles.resolve(soundsDirectory, name)

    private companion object {
        const val POOL_LIMIT_BYTES = 400_000L
    }
}
