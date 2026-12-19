package de.mineking.hexo.web.audio

import com.varabyte.kobweb.navigation.BasePath
import de.mineking.hexo.web.settings.SettingsController
import de.mineking.hexo.web.settings.SettingsKey
import kotlinx.coroutines.flow.StateFlow
import org.w3c.dom.HTMLAudioElement
import kotlin.reflect.KProperty
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

interface PlayableSoundEffect {
    fun play(context: AudioContext, volume: Float)
}

sealed interface SoundEffectSource {
    fun load(): PlayableSoundEffect

    class AssetSoundEffectSource(val path: String) : SoundEffectSource {
        override fun load(): PlayableSoundEffect = AssetSoundEffect(path)

        private class AssetSoundEffect(path: String) : PlayableSoundEffect {
            val template = createAudio(BasePath.prependTo("/sounds/$path"))

            private fun createAudio(@Suppress("UNUSED") sourceUrl: String): HTMLAudioElement {
                val audio = js("new Audio(sourceUrl)") as HTMLAudioElement
                audio.preload = "auto"
                return audio
            }

            override fun play(context: AudioContext, volume: Float) {
                val audio = template.cloneNode(deep = true) as HTMLAudioElement
                audio.currentTime = 0.0
                audio.volume = volume.toDouble()
                audio.play()
            }
        }
    }

    class SynthesizerSoundEffectSource(
        val frequency: Float,
        val duration: Duration,
        val gain: Float,
        val type: OscillatorType,
    ) : SoundEffectSource {
        override fun load(): PlayableSoundEffect = SynthesizerSoundEffect(frequency, duration, gain, type)

        private class SynthesizerSoundEffect(
            val frequency: Float,
            val duration: Duration,
            val gain: Float,
            val type: OscillatorType,
        ) : PlayableSoundEffect {
            override fun play(context: AudioContext, volume: Float) {
                val oscillator = context.createOscillator()
                val gainNode = context.createGain()
                val toneStartTime = context.currentTime + 0.01
                val toneEndTime = toneStartTime + duration.inWholeMilliseconds / 1000.0

                oscillator.type = type.type
                oscillator.frequency.setValueAtTime(frequency, toneStartTime)

                gainNode.gain.setValueAtTime(0.0001f, toneStartTime)
                gainNode.gain.exponentialRampToValueAtTime(gain * volume, toneStartTime + 0.01)
                gainNode.gain.exponentialRampToValueAtTime(0.0001f, toneEndTime)

                oscillator.connect(gainNode)
                gainNode.connect(context.destination)

                oscillator.start(toneStartTime)
                oscillator.stop(toneEndTime + 0.02)
            }
        }
    }
}

enum class OscillatorType(val type: String) {
    SawTooth("sawtooth"),
    Sine("sine"),
    Square("square"),
    Triangle("triangle"),
}

enum class SoundEffect(val source: SoundEffectSource) {
    GameStart(SoundEffectSource.AssetSoundEffectSource("game-start.aac")),
    GameWin(SoundEffectSource.AssetSoundEffectSource("game-win.aac")),
    GameLoss(SoundEffectSource.AssetSoundEffectSource("game-loss.aac")),
    GameDraw(SoundEffectSource.AssetSoundEffectSource("game-draw.aac")),
    ChatMessage(SoundEffectSource.AssetSoundEffectSource("chat-message.aac")),
    TilePlaced(SoundEffectSource.SynthesizerSoundEffectSource(
        frequency = 659.25f,
        duration = 70.milliseconds,
        gain = 0.25f,
        type = OscillatorType.Triangle,
    )),
    CountdownWarning(SoundEffectSource.SynthesizerSoundEffectSource(
        frequency = 880f,
        duration = 85.milliseconds,
        gain = 0.25f,
        type = OscillatorType.Square,
    )),
}

class SoundPlayer(settingsController: SettingsController) {
    private var audioContext: AudioContext? = null
    private val sounds = SoundEffect.entries.associateWith { it.source.load() }
    private val volume by settingsController[SettingsKey.Volume]

    fun play(sound: SoundEffect) {
        val volume = volume.coerceIn(0f, 1f)
        if (volume == 0f) return

        val context = audioContext ?: return
        if (context.state != "running") return

        sounds[sound]?.play(context, volume)
    }

    fun unlock() {
        val context = audioContext ?: AudioContext().also { audioContext = it }
        val _ = context.resume()
    }

    // We define this locally here instead of in Utils because using this e.g. in composable functions would break state management
    private operator fun <T> StateFlow<T>.getValue(thisRef: SoundPlayer, property: KProperty<*>) = value
}
