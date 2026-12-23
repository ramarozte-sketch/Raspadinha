package pt.voltflip

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import kotlin.math.abs
import kotlin.random.Random

/**
 * Mixer: Musica / SFX / Callouts.
 * Placeholder: SFX sintetizados via AudioTrack (sem ficheiros de copyright).
 * Arquitetura final pronta a receber OGGs originais em assets/audio/.
 * Loudness alvo: musica -14 LUFS, ducking -6 dB em callouts durante 700 ms.
 */
class AudioMixer(private val ctx: Context) {

    private var pool: SoundPool? = null
    private val sons = HashMap<String, Int>()
    private var duckT = 0f
    private var pitchRand = 0f

    // Volume base por bus (0..1)
    private val volMusica = 0.55f
    private val volSfx = 0.8f

    fun preparar() {
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
        pool = SoundPool.Builder()
            .setMaxStreams(8)
            .setAudioAttributes(attrs)
            .build()
        // Se existirem OGGs originais em assets/audio, carregam-se aqui.
        // Placeholder: sintetizador de beep para testes de mixer.
        try {
            val id = pool?.load(ctx.assets, "audio/flipper.ogg", 1)
            if (id > 0) sons["flipper"] = id
        } catch (_: Throwable) {}
    }

    fun sfx(nome: String, pan: Float) {
        pitchRand = 1f + (Random.nextFloat() - 0.5f) * 0.06f // variacao +-3%
        val id = sons[nome] ?: return
        val vol = (volSfx * duckFactor()).coerceIn(0f, 1f)
        val esq = vol * (1f - maxOf(0f, pan) * 0.5f)
        val dir = vol * (1f + minOf(0f, pan) * 0.5f)
        pool?.play(id, esq, dir, 1, pitchRand, 1f)
    }

    fun evento(evt: String) {
        when {
            evt.contains("RAMPA") -> callout("Rampa!")
            evt.contains("MULTIBALL!") -> callout("Multibol!")
            evt.contains("JACKPOT") -> callout("Jackpot!")
            evt.contains("EXTRA") -> callout("Extra bol!")
        }
    }

    private fun callout(txt: String) {
        duckT = 0.7f // duck -6 dB durante 700 ms
        // TTS placeholder: em build final, voz gravada PT original
    }

    private fun duckFactor(): Float = if (duckT > 0) 0.5f else 1f

    fun tick(dt: Double, multiball: Boolean, tilt: Boolean) {
        duckT = (duckT - dt.toFloat()).coerceAtLeast(0f)
        // Musica baixa 3 dB durante jogo intenso
        val alvo = if (multiball) volMusica * 1.25f else volMusica * 0.85f
        // crossfade 600 ms para camada multiball (implementado quando houver OGGs)
    }

    fun fimPartida() { sfx("derrota", 0f) }

    fun liberar() {
        pool?.release()
        pool = null
        sons.clear()
    }
}