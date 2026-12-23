package pt.voltflip

/**
 * Regras deterministas, sem dependencia do Unity/view.
 * A vista so reage aos eventos via onChange.
 */
enum class Estado { ATTRACT, LANCAMENTO, JOGO, GAMEOVER }

class RuleEngine {

    var onChange: ((String) -> Unit)? = null

    var estado = Estado.ATTRACT
        private set
    var pontos = 0L
        private set
    var bolaActual = 1
        private set
    val bolasMax = 3
    var multiball = false
        private set
    var extraBallUsada = false
        private set

    // Multiplicador de playfield com decay
    var multiplicador = 1
        private set
    private var tempoMult = 0f
    private val duracaoMult = 12f

    // Modos
    enum class Modo { NENHUM, PITLANE, BATERIA, GRANDPRIX }
    var modo = Modo.NENHUM
        private set
    private var tempoModo = 0f
    private val duracaoModo = 55f
    private var progressoModo = 0
    private var modosCompletos = 0
    private var wizard = false

    // Skill shot
    private var skillShotPendente = false

    // Setas do modo Pit Lane
    var setaActual = 0

    // High scores locais
    private val prefs = android.preference.PreferenceManager.getDefaultSharedPreferences(null)

    fun tocarAttract() {
        if (estado == Estado.ATTRACT || estado == Estado.GAMEOVER) {
            estado = Estado.LANCAMENTO
            pontos = 0
            bolaActual = 1
            multiplicador = 1
            modo = Modo.NENHUM
            modosCompletos = 0
            wizard = false
            multiball = false
            extraBallUsada = false
            emit("NOVA PARTIDA")
        }
    }

    fun lancar() {
        estado = Estado.JOGO
        skillShotPendente = true
    }

    fun skillShot() {
        if (skillShotPendente) {
            skillShotPendente = false
            adicionar(50000)
            emit("SKILL SHOT!")
        }
    }

    fun contacto(c: Contacto) {
        if (estado != Estado.JOGO) return
        when (c.tipo) {
            TipoContacto.BUMPER -> adicionar(2500 * multiplicador)
            TipoContacto.SLING -> adicionar(750 * multiplicador)
            TipoContacto.DROP -> {}
            else -> {}
        }
    }

    fun rampa(lado: Int) {
        if (estado != Estado.JOGO) return
        if (multiball) {
            adicionar(25000 * multiplicador)
            emit("JACKPOT!")
            return
        }
        adicionar(10000 * multiplicador)
        if (lado == 0) progressoCentral()
        emit("RAMPA!")
    }

    private fun progressoCentral() {
        if (modo == Modo.GRANDPRIX) progressoModo++
    }

    fun drop() {
        if (estado != Estado.JOGO) return
        adicionar(5000 * multiplicador)
        if (modo == Modo.BATERIA) {
            progressoModo++
            if (progressoModo >= 3) completarModo()
        }
    }

    fun saucer() {
        if (estado != Estado.JOGO) return
        adicionar(15000 * multiplicador)
        if (!multiball && !wizard && modosCompletos == 0) {
            iniciarMultiball()
        } else if (wizard) {
            adicionar(100000)
            emit("WIZARD!")
            wizard = false
        }
    }

    fun orbita() {
        if (estado != Estado.JOGO) return
        adicionar(7500 * multiplicador)
        if (modo == Modo.GRANDPRIX) progressoModo++
    }

    private fun adicionar(v: Long) {
        pontos += v
    }

    private fun bumpMult() {
        multiplicador = min(6, multiplicador + 1)
        tempoMult = duracaoMult
    }

    fun bolaPerdida(): Boolean {
        if (multiball) {
            multiball = false
            emit("MULTIBALL FIM")
            return false
        }
        if (!extraBallUsada && pontos > 5_000_000) {
            extraBallUsada = true
            emit("EXTRA BALL!")
            bolaActual--
            return false
        }
        bolaActual++
        if (bolaActual > bolasMax) {
            estado = Estado.GAMEOVER
            gravarHighScore(pontos)
            emit("GAME OVER")
            return true
        }
        emit("BOLA $bolaActual/3")
        return false
    }

    fun tilt() {
        multiplicador = 1
        emit("TILT!")
    }

    fun iniciarModo(m: Modo) {
        if (modo != Modo.NENHUM || estado != Estado.JOGO) return
        modo = m
        progressoModo = 0
        tempoModo = duracaoModo
        setaActual = 0
        emit(m.nome())
    }

    private fun completarModo() {
        modosCompletos++
        modo = Modo.NENHUM
        bumpMult()
        adicionar(50000)
        if (modosCompletos >= 3) {
            iniciarMultiball()
            modosCompletos = 0
            wizard = true
            emit("WIZARD MODE!")
        }
    }

    private fun iniciarMultiball() {
        multiball = true
        emit("MULTIBALL!")
    }

    fun tick(dt: Double) {
        if (estado != Estado.JOGO) return
        if (tempoMult > 0) {
            tempoMult -= dt.toFloat()
            if (tempoMult <= 0 && multiplicador > 1) {
                multiplicador--
                tempoMult = duracaoMult
            }
        }
        if (modo != Modo.NENHUM) {
            tempoModo -= dt.toFloat()
            if (tempoModo <= 0) modo = Modo.NENHUM
        }
    }

    private fun Modo.nome() = when (this) {
        Modo.NENHUM -> ""
        Modo.PITLANE -> "PIT LANE"
        Modo.BATERIA -> "BATTERY CHARGE"
        Modo.GRANDPRIX -> "TOY GRAND PRIX"
    }

    private fun gravarHighScore(p: Long) {
        try {
            val ctx = android.app.Activity::class.java.classLoader
            // prefs gravadas pelo HighScores
            HighScores.registar(p)
        } catch (_: Throwable) {}
    }
}