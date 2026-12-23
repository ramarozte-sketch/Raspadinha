package pt.voltflip

/** DMD estilizado 128x32 (render nítido em alta res) com score, bola, mult e callouts. */
class Dmd {
    private var callout = ""
    private var calloutT = 0f
    private var blink = 0f

    fun atualizar(dt: Double, regras: RuleEngine) {
        calloutT = (calloutT - dt.toFloat()).coerceAtLeast(0f)
        blink += dt.toFloat()
    }

    fun callout(evt: String) {
        callout = when {
            evt.contains("RAMPA") -> "RAMPA!"
            evt.contains("MULTIBALL!") -> "MULTIBALL!"
            evt.contains("JACKPOT") -> "JACKPOT!"
            evt.contains("EXTRA") -> "EXTRA BALL!"
            evt.contains("TILT") -> "TILT!"
            evt.contains("SKILL") -> "SKILL SHOT!"
            evt.contains("WIZARD") -> "WIZARD!"
            evt.contains("GAME OVER") -> "GAME OVER"
            else -> evt
        }
        calloutT = 1.6f
    }

    fun texto(regras: RuleEngine): String {
        if (calloutT > 0) return callout
        val m = regras.multiplicador
        return "${regras.pontos}  x$m  B${regras.bolaActual}/3"
    }

    fun calloutActivo() = calloutT > 0
}