package pt.voltflip

/** Pool fixo de particulas - zero Instantiate/Destroy durante o jogo. */
class ParticlePool(cap: Int) {
    class P {
        var x = 0f; var y = 0f
        var vx = 0f; var vy = 0f
        var vida = 0f
        var vidaMax = 1f
        var activa = false
        var tipo = 0 // 0=faisca, 1=confetti
    }

    private val pool = Array(cap) { P() }
    private var proximo = 0

    fun faisca(x: Float, y: Float) {
        for (i in 0 until 6) {
            val p = pool[proximo]
            proximo = (proximo + 1) % pool.size
            val ang = (x * 53f + y * 97f + i * 1.7) % 6.28318f
            p.x = x; p.y = y
            p.vx = kotlin.math.cos(ang) * (8f + (i % 3) * 4f)
            p.vy = kotlin.math.sin(ang) * (8f + (i % 3) * 4f) + 6f
            p.vida = 0f; p.vidaMax = 0.35f
            p.activa = true; p.tipo = 0
        }
    }

    fun confetti(x: Float, y: Float) {
        for (i in 0 until 16) {
            val p = pool[proximo]
            proximo = (proximo + 1) % pool.size
            val ang = (i / 16f) * 6.28318f
            p.x = x; p.y = y
            p.vx = kotlin.math.cos(ang) * 14f
            p.vy = kotlin.math.sin(ang) * 14f + 10f
            p.vida = 0f; p.vidaMax = 0.8f
            p.activa = true; p.tipo = 1
        }
    }

    fun atualizar(dt: Double) {
        val h = dt.toFloat()
        for (p in pool) {
            if (!p.activa) continue
            p.vida += h
            if (p.vida >= p.vidaMax) { p.activa = false; continue }
            p.x += p.vx * h
            p.y += p.vy * h
            p.vy -= 30f * h
        }
    }

    fun vivas(): Int { var n = 0; for (p in pool) if (p.activa) n++; return n }
    fun lista() = pool
}