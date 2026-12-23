package pt.voltflip

import kotlin.math.abs
import kotlin.math.min

/** Camara 3/4 com seguimento amortecido criticamente e look-ahead na velocidade da bola. */
class CameraFollow {
    var x = 10.1f
    var y = 21f
    private var vx = 0f
    private var vy = 0f

    fun seguir(bx: Float, by: Float, bvx: Float, bvy: Float, dt: Double) {
        val h = dt.toFloat()
        // alvo com look-ahead limitado
        val laX = bx + (bvx * 0.12f).coerceIn(-3f, 3f)
        val laY = by + (bvy * 0.12f).coerceIn(-3f, 3f)
        val alvoX = (10.1f * 0.55f + laX * 0.45f)
        val alvoY = (20f * 0.55f + laY * 0.45f)

        // amortecimento critico (sem bounce)
        val freq = 4.5f
        val ax = (alvoX - x) * freq * freq - 2f * freq * vx
        val ay = (alvoY - y) * freq * freq - 2f * freq * vy
        vx += ax * h
        vy += ay * h
        x += vx * h
        y += vy * h

        // limites da mesa
        x = x.coerceIn(7f, 13f)
        y = y.coerceIn(14f, 28f)
    }
}