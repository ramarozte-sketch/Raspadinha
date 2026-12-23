package pt.voltflip

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Renderer 2D de alta qualidade (estilo pinball vertical).
 * Sem alocacao no desenhar: paints e paths pre-criados.
 * Qualidade adaptativa: 2=alto (glow, reflexo), 1=medio (sem glow extra).
 */
class MesaRenderer {

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pFill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val path = Path()
    private val path2 = Path()

    private var escala = 10f
    private var offX = 0f
    private var offY = 0f
    private var w = 0
    private var h = 0

    // Cores candy/neon
    private val cNeonCiano = Color.rgb(0, 229, 255)
    private val cNeonMagenta = Color.rgb(255, 41, 117)
    private val cNeonAmbar = Color.rgb(255, 176, 32)
    private val cChrome = Color.rgb(200, 205, 215)
    private val cMadeira = Color.rgb(46, 26, 18)
    private val cPlayfield = Color.rgb(18, 14, 34)

    fun preparar(w: Int, h: Int) {
        this.w = w; this.h = h
        escala = min(w / 22f, h / 44f)
        offX = (w - 20.25f * escala) / 2f
        offY = h - 43f * escala
    }

    private fun sx(x: Float) = offX + x * escala
    private fun sy(y: Float) = offY + (Mesa().altura - y) * 0f + (43f - y) * escala // y invertido

    fun desenhar(
        c: Canvas, mesa: Mesa, regras: RuleEngine, cam: CameraFollow,
        parts: ParticlePool, dmd: Dmd, input: InputState, alpha: Float,
        qualidade: Int, tempo: Double
    ) {
        val esc = escala
        fun X(x: Float) = offX + x * esc
        fun Y(y: Float) = offY + (43f - y) * esc

        // Fundo do cabinet
        p.shader = LinearGradient(0f, 0f, 0f, h.toFloat(),
            intArrayOf(Color.rgb(10, 6, 20), Color.rgb(24, 12, 40), Color.rgb(8, 4, 16)),
            null, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        p.shader = null

        // Playfield
        path.reset()
        path.addRoundRect(X(0.4f), Y(42.5f), X(19.85f), Y(0.5f), esc, esc, Path.Direction.CW)
        p.shader = RadialGradient(X(10.1f), Y(24f), 18f * esc,
            intArrayOf(Color.rgb(30, 22, 58), cPlayfield, Color.rgb(10, 8, 22)), null, Shader.TileMode.CLAMP)
        c.drawPath(path, p)
        p.shader = null

        // Paredes metal
        pStroke.strokeWidth = esc * 0.25f
        pStroke.color = cChrome
        for (s in mesaSegsVisiveis(mesa)) {
            c.drawLine(X(s[0]), Y(s[1]), X(s[2]), Y(s[3]), pStroke)
        }

        // Orbita glow (neon ciano)
        if (qualidade >= 2) {
            pStroke.color = cNeonCiano
            pStroke.strokeWidth = esc * 0.5f
            p.alpha = 60
            c.drawPath(pathOrbita(mesa, X, Y), p)
            p.alpha = 255
        }

        // Slings
        for (s in mesa.slings) {
            path2.reset()
            path2.moveTo(X(s.x1), Y(s.y1))
            path2.lineTo(X(s.x2), Y(s.y2))
            path2.lineTo(X((s.x1 + s.x2) / 2 + (if (s.x1 < 10) 1.2f else -1.2f)), Y((s.y1 + s.y2) / 2 - 1.6f))
            path2.close()
            pFill.color = if (s.flash > 0) Color.WHITE else cNeonMagenta
            c.drawPath(path2, pFill)
        }

        // Bumpers
        for (b in mesa.bumpers) {
            val r = b.r * esc
            val flash = b.flash.coerceAtLeast(0f)
            pFill.color = Color.argb(255,
                (120 + 135 * flash).toInt().coerceAtMost(255),
                (20 + 60 * flash).toInt().coerceAtMost(255),
                (90 + 100 * flash).toInt().coerceAtMost(255))
            c.drawCircle(X(b.x), Y(b.y), r, pFill)
            pStroke.color = cNeonAmbar
            pStroke.strokeWidth = esc * 0.18f
            c.drawCircle(X(b.x), Y(b.y), r * 0.72f, pStroke)
            if (qualidade >= 2 && flash > 0) {
                pFill.color = Color.argb((120 * flash).toInt(), 255, 200, 80)
                c.drawCircle(X(b.x), Y(b.y), r * 1.5f, pFill)
            }
        }

        // Drops bateria
        for (d in mesa.drops) {
            val cor = if (d.abaixo) Color.rgb(40, 60, 40) else cNeonAmbar
            pFill.color = cor
            c.drawRoundRect(X(d.x - 0.55f), Y(d.y + 0.5f) + d.t * esc, X(d.x + 0.55f), Y(d.y - 0.5f), 4f, 4f, pFill)
        }

        // Saucer
        pStroke.color = cNeonCiano
        pStroke.strokeWidth = esc * 0.15f
        c.drawCircle(X(mesa.saucerX), Y(mesa.saucerY), esc * 0.9f, pStroke)

        // Spinners
        for (sp in mesa.spinners) {
            pStroke.color = cChrome
            pStroke.strokeWidth = esc * 0.12f
            val l = 0.8f * esc
            val a = sp.ang
            c.drawLine(X(sp.x) - cos(a) * l, Y(sp.y) - sin(a) * l, X(sp.x) + cos(a) * l, Y(sp.y) + sin(a) * l, pStroke)
        }

        // Posts
        for (post in mesaPostsVisiveis(mesa)) {
            pFill.color = Color.rgb(60, 60, 66)
            c.drawCircle(X(post[0]), Y(post[1]), post[2] * esc, pFill)
        }

        // Flippers (chrome)
        desenharFlipper(c, mesa.flipEsq, X, Y, esc)
        desenharFlipper(c, mesa.flipDir, X, Y, esc)
        desenharFlipper(c, mesa.flipUpper, X, Y, esc)

        // Plunger
        pFill.color = cNeonMagenta
        val plY = Y(mesa.plungerY - input.plungerCarga * 1.2f)
        c.drawRect(X(mesa.plungerX - 0.3f), plY, X(mesa.plungerX + 0.3f), plY + esc * 1.6f, pFill)

        // Bolas (com interpolacao)
        for (i in 0 until mesa.bolasVivas) {
            val b = mesa.bolas[i]
            if (!b.activa) continue
            val bx = b.px + (b.x - b.px) * alpha
            val by = b.py + (b.y - b.py) * alpha
            val r = mesa.raioBola * esc
            // sombra blob
            pFill.color = Color.argb(90, 0, 0, 0)
            c.drawCircle(X(bx) + r * 0.3f, Y(by) + r * 0.4f, r, pFill)
            // chrome com gradiente
            p.shader = RadialGradient(X(bx) - r * 0.35f, Y(by) - r * 0.35f, r * 1.4f,
                intArrayOf(Color.WHITE, cChrome, Color.rgb(70, 74, 84)), null, Shader.TileMode.CLAMP)
            c.drawCircle(X(bx), Y(by), r, p)
            p.shader = null
        }

        // Particulas
        for (pt in parts.lista()) {
            if (!pt.activa) continue
            val a = 1f - pt.vida / pt.vidaMax
            pFill.color = if (pt.tipo == 0) Color.argb((255 * a).toInt(), 255, 220, 120)
                          else Color.argb((255 * a).toInt(), 120, 255, 200)
            c.drawCircle(X(pt.x), Y(pt.y), esc * 0.12f, pFill)
        }

        // DMD (backglass)
        desenharDmd(c, dmd, regras)

        // HUD minimo
        desenharHud(c, regras)
    }

    private fun desenharFlipper(c: Canvas, f: Mesa.Flipper, X: (Float) -> Float, Y: (Float) -> Float, esc: Float) {
        val dirX = if (f.dir < 0) 1f else -1f
        val ex = f.x + cos(f.ang) * f.comp * dirX
        val ey = f.y + sin(f.ang) * f.comp
        pStroke.color = cChrome
        pStroke.strokeWidth = esc * 0.62f
        pStroke.strokeCap = Paint.Cap.ROUND
        c.drawLine(X(f.x), Y(f.y), X(ex), Y(ey), pStroke)
        pFill.color = cNeonMagenta
        c.drawCircle(X(f.x), Y(f.y), esc * 0.34f, pFill)
    }

    private fun desenharDmd(c: Canvas, dmd: Dmd, regras: RuleEngine) {
        val dmdH = h * 0.13f
        val top = h * 0.02f
        pFill.color = Color.rgb(8, 8, 12)
        c.drawRoundRect(w * 0.06f, top, w * 0.94f, top + dmdH, 12f, 12f, pFill)
        p.color = cNeonAmbar
        p.textSize = dmdH * 0.42f
        p.textAlign = Paint.Align.CENTER
        p.isFakeBoldText = true
        val txt = dmd.texto(regras)
        c.drawText(txt, w / 2f, top + dmdH * 0.62f, p)
    }

    private fun desenharHud(c: Canvas, regras: RuleEngine) {
        p.color = Color.argb(180, 255, 255, 255)
        p.textSize = w * 0.032f
        p.textAlign = Paint.Align.LEFT
        c.drawText("BOLA ${regras.bolaActual}/3   x${regras.multiplicador}", w * 0.04f, h * 0.985f, p)
        p.textAlign = Paint.Align.RIGHT
        c.drawText(fmt(regras.pontos), w * 0.96f, h * 0.985f, p)
    }

    private fun fmt(v: Long): String {
        val s = v.toString()
        val sb = StringBuilder()
        var n = 0
        for (i in s.length - 1 downTo 0) {
            sb.insert(0, s[i])
            n++
            if (n % 3 == 0 && i > 0) sb.insert(0, '.')
        }
        return sb.toString()
    }

    private fun pathOrbita(mesa: Mesa, X: (Float) -> Float, Y: (Float) -> Float): Path {
        path.reset()
        val cx = 10.1f; val cy = 34f; val r = 8.6f
        val a0 = Math.PI * 0.15
        val a1 = Math.PI * 0.85
        val steps = 16
        for (i in 0..steps) {
            val a = a0 + (a1 - a0) * i / steps
            val px = X(cx + cos(a).toFloat() * r)
            val py = Y(cy + sin(a).toFloat() * r)
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        return path
    }

    // Segmentos visiveis principais (paredes) - lista pre-definida para evitar alocacao
    private val segsCache = ArrayList<FloatArray>()
    private val postsCache = ArrayList<FloatArray>()
    private var cacheMesa: Mesa? = null

    private fun mesaSegsVisiveis(mesa: Mesa): List<FloatArray> {
        if (cacheMesa === mesa && segsCache.isNotEmpty()) return segsCache
        cacheMesa = mesa
        segsCache.clear(); postsCache.clear()
        // paredes exteriores e guias (aproximacao visual)
        segsCache.add(floatArrayOf(1.0f, 0f, 1.0f, 40f))
        segsCache.add(floatArrayOf(19.25f, 0f, 19.25f, 40f))
        segsCache.add(floatArrayOf(1.0f, 40f, 19.25f, 40f))
        segsCache.add(floatArrayOf(17.9f, 0f, 17.9f, 12f))
        segsCache.add(floatArrayOf(1.0f, 13.5f, 4.6f, 14.5f))
        segsCache.add(floatArrayOf(19.25f, 13.5f, 15.65f, 14.5f))
        segsCache.add(floatArrayOf(4.6f, 14.5f, 4.6f, 10.5f))
        segsCache.add(floatArrayOf(15.65f, 14.5f, 15.65f, 10.5f))
        segsCache.add(floatArrayOf(7.4f, 12.2f, 7.4f, 10.2f))
        segsCache.add(floatArrayOf(12.85f, 12.2f, 12.85f, 10.2f))
        return segsCache
    }

    private fun mesaPostsVisiveis(mesa: Mesa): List<FloatArray> {
        if (cacheMesa === mesa && postsCache.isNotEmpty()) return postsCache
        cacheMesa = mesa
        mesaSegsVisiveis(mesa)
        postsCache.add(floatArrayOf(3.0f, 16.5f, 0.35f))
        postsCache.add(floatArrayOf(17.25f, 16.5f, 0.35f))
        postsCache.add(floatArrayOf(6.8f, 20.5f, 0.3f))
        postsCache.add(floatArrayOf(13.45f, 20.5f, 0.3f))
        postsCache.add(floatArrayOf(10.1f, 18.5f, 0.35f))
        return postsCache
    }
}