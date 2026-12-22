package com.rush.desktop

import java.io.BufferedInputStream
import javax.sound.sampled.AudioSystem

/**
 * Plays RUSH's timer expiration pop chime via Java Sound API on Windows/macOS/Linux.
 */
object DesktopSoundPlayer {
    fun playTimerPop() {
        runCatching {
            val stream = DesktopSoundPlayer::class.java.getResourceAsStream("/timer_expire_pop.wav") ?: return
            AudioSystem.getAudioInputStream(BufferedInputStream(stream)).use { audio ->
                val clip = AudioSystem.getClip()
                clip.open(audio)
                clip.start()
            }
        }
    }
}
