package pt.voltflip

import kotlin.math.*

/**
 * Mesa RC Night Grand Prix. Escala: polegadas do playfield real (20.25 x 42).
 * Fisica: integracao semi-implicita a 240 Hz com substeps de 1/960 s para CCD efetivo.
 * A bola nunca atravessa: cada segmento tem teste de varrimento (swept circle vs capsule).
 */
class Mesa {

    // --- Geometria (unidades: polegadas, eixo Y para cima, origem canto inferior esquerdo) ---
    val largura = 20.25f
    val altura = 42f
    val raioBola = 0.675f // ~13.5 mm reais

    // Bola (multiplas para multiball, pool fixo)
    class Bola {
        var x = 0f; var y = 0f
        var px = 0f; var py = 0f // posicao anterior para interpolacao
        var vx = 0f; var vy = 0f
        var activa = false
        var emRampa = false
        var rampaT = 0f
    }
    val bolas = Array(3) { Bola() }
    var bolasVivas = 1

    val bolaX get() = bolas[0].x
    val bolaY get() = bolas[0].y
    val bolaVx get() = bolas[0].vx
    val bolaVy get() = bolas[0].vy

    fun bolaVelocidade(): Float {
        var vmax = 0f
        for (i in 0 until bolasVivas) {
            val b = bolas[i]
            if (!b.activa) continue
            val v = sqrt(b.vx * b.vx + b.vy * b.vy)
            if (v > vmax) vmax = v
        }
        return vmax
    }

    // Segmentos estaticos: x1,y1,x2,y2, material, tipo
    class Seg(
        var x1: Float, var y1: Float, var x2: Float, var y2: Float,
        val mat: Material, val tipo: TipoContacto = TipoContacto.PAREDE,
        val lado: Int = 0
    )
    enum class Material { MADEIRA, METAL, BORRACHA, PLASTICO }

    private val segs = ArrayList<Seg>()
    private val nSegs = ArrayList<Seg>() // para deteccao de contactos
    private val contactos = Array(16) { Contacto() }
    private var nContactos = 0

    class Contacto {
        var tipo = TipoContacto.PAREDE
        var x = 0f; var y = 0f; var lado = 0
    }

    // Posts circulares (borracha/metal)
    class Post(var x: Float, var y: Float, val r: Float, val mat: Material, val tipo: TipoContacto = TipoContacto.POST)

    private val posts = ArrayList<Post>()

    // Bumpers pop
    class Bumper(var x: Float, var y: Float, val r: Float) { var flash = 0f }
    val bumpers = arrayOf(
        Bumper(6.2f, 30.5f, 1.35f), Bumper(10.1f, 32.4f, 1.35f),
        Bumper(14.0f, 30.5f, 1.35f), Bumper(10.1f, 28.6f, 1.35f)
    )

    // Slingshots (triangulos)
    class Sling(var x1: Float, var y1: Float, var x2: Float, var y2: Float) { var flash = 0f }
    val slings = arrayOf(
        Sling(4.6f, 14.5f, 7.4f, 12.2f),
        Sling(15.65f, 14.5f, 12.85f, 12.2f)
    )

    // Spinners
    class Spinner(var x: Float, var y: Float) { var ang = 0f; var vel = 0f }
    val spinners = arrayOf(Spinner(3.2f, 24f), Spinner(17.05f, 24f))

    // Drops "bateria"
    class Drop(var x: Float, var y: Float) { var abaixo = false; var t = 0f }
    val drops = Array(3) { Drop(8.4f + it * 1.7f, 24.8f) }

    // Saucer "podio"
    val saucerX = 10.1f; val saucerY = 36.8f

    // Flippers
    class Flipper(var x: Float, var y: Float, val dir: Int) { // dir -1 esq, +1 dir
        var ang = 0f          // angulo actual
        val angBase: Float
        val angTopo: Float
        var t = 0f            // progresso 0..1
        init {
            if (dir < 0) { angBase = -30f * DEG; angTopo = 38f * DEG }
            else { angBase = 210f * DEG; angTopo = 142f * DEG }
            ang = angBase
        }
        val comp = 4.0f
        fun pontaX() = x + cos(ang) * comp * (if (dir < 0) 1f else -1f) * 1f
        fun pontaY() = y + sin(ang) * comp
    }
    val flipEsq = Flipper(6.1f, 8.6f, -1)
    val flipDir = Flipper(14.15f, 8.6f, 1)
    val flipUpper = Flipper(4.4f, 19.5f, -1) // upper flipper esquerdo
    private val tempoFlipper = 0.032 // 32 ms

    // Plunger lane
    val plungerX = 18.9f
    var plungerForca = 0f
    var plungerY = 2.2f

    // Drenagem
    val linhaDrenagem = 3.2f

    // Fisica
    private val gravidade = -38f // polegadas/s^2 (mesa inclinada ~6.5 graus, escala arcade)
    private val substeps = 4     // 240/4 = 960 Hz efetivo
    private val amortecimento = 0.9995f

    fun definirEcrã(w: Int, h: Int) { /* escala feita no renderer */ }

    init {
        construirMesa()
    }

    private fun construirMesa() {
        val M = Material.MADEIRA; val P = Material.PLASTICO; val B = Material.BORRACHA; val Mt = Material.METAL

        // Paredes exteriores
        segs.add(Seg(1.0f, 0f, 1.0f, 40f, Mt))                       // parede esq
        segs.add(Seg(19.25f, 0f, 19.25f, 40f, Mt))                   // parede dir (plunger lane dentro)
        segs.add(Seg(1.0f, 40f, 19.25f, 40f, Mt))                    // topo
        segs.add(Seg(17.9f, 0f, 17.9f, 12f, Mt))                     // divisoria plunger lane
        segs.add(Seg(17.9f, 12f, 18.6f, 13.4f, Mt))                  // curva topo lane

        // Curva superior (orbita exterior) - arco de guias
        for (i in 0 until 10) {
            val a0 = PI * (0.15f + 0.7f * i / 10)
            val a1 = PI * (0.15f + 0.7f * (i + 1) / 10)
            val cx = 10.1f; val cy = 34f; val r = 8.6f
            segs.add(Seg(cx + cos(a0) * r, cy + sin(a0) * r, cx + cos(a1) * r, cy + sin(a1) * r, Mt, TipoContacto.ORBITA))
        }

        // Guias de entrada da orbita (esq)
        segs.add(Seg(1.5f, 33f, 3.2f, 36.5f, Mt, TipoContacto.ORBITA))

        // Inlane/oulane guides
        segs.add(Seg(1.0f, 13.5f, 4.6f, 14.5f, P, TipoContacto.PAREDE))
        segs.add(Seg(19.25f, 13.5f, 15.65f, 14.5f, P, TipoContacto.PAREDE))
        segs.add(Seg(4.6f, 14.5f, 4.6f, 10.5f, P))
        segs.add(Seg(15.65f, 14.5f, 15.65f, 10.5f, P))

        // Slingshot bodies (paredes dos triangulos)
        segs.add(Seg(4.6f, 14.5f, 7.4f, 12.2f, B, TipoContacto.SLING, -1))
        segs.add(Seg(7.4f, 12.2f, 7.4f, 10.2f, P))
        segs.add(Seg(15.65f, 14.5f, 12.85f, 12.2f, B, TipoContacto.SLING, 1))
        segs.add(Seg(12.85f, 12.2f, 12.85f, 10.2f, P))

        // Rampas: volumes de guia (paredes laterais baixas)
        // Rampa esquerda
        segs.add(Seg(2.2f, 17f, 2.2f, 27f, P, TipoContacto.RAMPA, -1))
        segs.add(Seg(4.4f, 18f, 4.4f, 26.5f, P, TipoContacto.RAMPA, -1))
        // Rampa direita
        segs.add(Seg(18.05f, 17f, 18.05f, 27f, P, TipoContacto.RAMPA, 1))
        segs.add(Seg(15.85f, 18f, 15.85f, 26.5f, P, TipoContacto.RAMPA, 1))
        // Rampa central (loop de brinquedo) - guia em U
        segs.add(Seg(8.6f, 26f, 8.6f, 27.5f, P, TipoContacto.RAMPA, 0))
        segs.add(Seg(11.6f, 26f, 11.6f, 27.5f, P, TipoContacto.RAMPA, 0))

        // Postes de borracha
        posts.add(Post(3.0f, 16.5f, 0.35f, B))
        posts.add(Post(17.25f, 16.5f, 0.35f, B))
        posts.add(Post(6.8f, 20.5f, 0.3f, B))
        posts.add(Post(13.45f, 20.5f, 0.3f, B))
        posts.add(Post(10.1f, 18.5f, 0.35f, B))

        // Saucer: anel de guia
        for (i in 0 until 8) {
            val a0 = 2f * PI * i / 8; val a1 = 2f * PI * (i + 1) / 8
            val r = 0.9f
            posts.add(Post(saucerX + cos(a0) * 1.4f, saucerY + sin(a0) * 1.4f, 0.15f, Mt))
        }
    }

    fun drenarContactos(): List<Contacto> {
        val r = contactos.toList(nContactos)
        nContactos = 0
        return r
    }

    private fun registo(tipo: TipoContacto, x: Float, y: Float, lado: Int) {
        if (nContactos < contactos.size) {
            val c = contactos[nContactos]
            c.tipo = tipo; c.x = x; c.y = y; c.lado = lado
            nContactos++
        }
    }

    // ---------------- FISICA ----------------

    fun passoFisica(dt: Double, input: InputState, regras: RuleEngine) {
        val h = dt / substeps
        for (s in 0 until substeps.toInt()) {
            for (i in 0 until bolasVivas) {
                val b = bolas[i]
                if (!b.activa) continue
                if (b.emRampa) { passoRampa(b, h); continue }
                passoBola(b, h, regras)
            }
        }
        // spinners decaem
        for (sp in spinners) {
            sp.ang += sp.vel * dt
            sp.vel *= 0.985
        }
        for (d in drops) if (d.abaixo && d.t < 1f) d.t += dt * 4
        for (bu in bumpers) if (bu.flash > 0) bu.flash -= dt * 6
        for (s in slings) if (s.flash > 0) s.flash -= dt * 6
    }

    private fun passoBola(b: Bola, h: Double, regras: RuleEngine) {
        b.px = b.x; b.py = b.y
        // gravidade ao longo do plano da mesa
        b.vy += gravidade * h
        b.vx *= amortecimento
        b.vy *= amortecimento

        // limite de velocidade (estabilidade)
        val v2 = b.vx * b.vx + b.vy * b.vy
        val vMax = 140f
        if (v2 > vMax * vMax) {
            val s = vMax / sqrt(v2)
            b.vx *= s; b.vy *= s
        }

        // varrimento: movemos em sub-passos de distancia <= raio
        var restante = h
        var iter = 0
        while (restante > 1e-7 && iter < 8) {
            iter++
            val dx = b.vx * restante.toFloat()
            val dy = b.vy * restante.toFloat()
            val dist = sqrt(dx * dx + dy * dy)
            if (dist < raioBola * 0.5f) {
                b.x += dx; b.y += dy; break
            }
            val passos = min(4, ceil(dist / (raioBola * 0.5f)).toInt())
            var consumido = 0f
            var parou = false
            for (p in 0 until passos) {
                val frac = restante / passos
                val ndx = b.vx * frac.toFloat()
                val ndy = b.vy * frac.toFloat()
                val nx = b.x + ndx; val ny = b.y + ndy
                if (resolverMovimento(b, b.x, b.y, nx, ny, regras)) {
                    consumido += frac.toFloat()
                    parou = true
                    break
                } else {
                    b.x = nx; b.y = ny
                    consumido += frac.toFloat()
                }
            }
            restante -= consumido
            if (parou) break
        }

        // saucer: captura
        val dsx = b.x - saucerX; val dsy = b.y - saucerY
        if (dsx * dsx + dsy * dsy < 0.55f && sqrt(v2) < 60f) {
            regras.saucer()
            audioSaucer()
            reposicionarLancador(b)
        }

        // drops
        for (d in drops) {
            if (!d.abaixo) {
                val ddx = b.x - d.x; val ddy = b.y - d.y
                if (ddx * ddx + ddy * ddy < 0.5f && b.vy > 0) {
                    d.abaixo = true
                    regras.drop()
                    registo(TipoContacto.DROP, d.x, d.y, 0)
                }
            }
        }

        // drenagem
        if (b.y < linhaDrenagem && b.x < 17.5f) {
            b.activa = false
        }
    }

    private fun audioSaucer() { /* som tratado pelo mixer via regras */ }

    private fun reposicionarLancador(b: Bola) {
        b.x = plungerX; b.y = 3f; b.vx = 0f; b.vy = 0f
    }

    /** Move a bola de (ox,oy) para (nx,ny) resolvendo contactos. Devolve true se parou. */
    private fun resolverMovimento(b: Bola, ox: Float, oy: Float, nx: Float, ny: Float, regras: RuleEngine): Boolean {
        var melhorT = 2f
        var hitNx = 0f; var hitNy = 0f
        var tipo = TipoContacto.PAREDE
        var mat = Material.MADEIRA
        var lado = 0
        var bumperHit: Bumper? = null
        var slingHit: Sling? = null

        // Segmentos
        for (s in segs) {
            val r = closestOnSeg(ox, oy, nx, ny, s.x1, s.y1, s.x2, s.y2)
            val dx = r.first - ox; val dy = r.second - oy
            // distancia do ponto do movimento ao segmento
            val t = closestParam(ox, oy, nx, ny, s.x1, s.y1, s.x2, s.y2)
            val cx = ox + (nx - ox) * t; val cy = oy + (ny - oy) * t
            val ex = s.x2 - s.x1; val ey = s.y2 - s.y1
            val u = ((cx - s.x1) * ex + (cy - s.y1) * ey) / (ex * ex + ey * ey)
            if (u < 0f || u > 1f) continue
            val px = s.x1 + ex * u; val py = s.y1 + ey * u
            val ddx = cx - px; val ddy = cy - py
            val d2 = ddx * ddx + ddy * ddy
            if (d2 < raioBola * raioBola && d2 > 1e-9f) {
                val d = sqrt(d2)
                val tt = t - (raioBola - d) / sqrt((nx - ox) * (nx - ox) + (ny - oy) * (ny - oy) + 1e-9f)
                if (tt < melhorT) {
                    melhorT = tt.coerceIn(0f, 1f)
                    hitNx = ddx / d; hitNy = ddy / d
                    tipo = s.tipo; mat = s.mat; lado = s.lado
                }
            }
        }

        // Posts
        for (p in posts) {
            val t = circleSweep(ox, oy, nx, ny, p.x, p.y, p.r + raioBola)
            if (t >= 0f && t < melhorT) {
                melhorT = t
                val cx = ox + (nx - ox) * t; val cy = oy + (ny - oy) * t
                val ddx = cx - p.x; val ddy = cy - p.y
                val d = sqrt(ddx * ddx + ddy * ddy) + 1e-6f
                hitNx = ddx / d; hitNy = ddy / d
                tipo = p.tipo; mat = p.mat
            }
        }

        // Bumpers
        for (bu in bumpers) {
            val t = circleSweep(ox, oy, nx, ny, bu.x, bu.y, bu.r + raioBola)
            if (t >= 0f && t < melhorT) {
                melhorT = t
                val cx = ox + (nx - ox) * t; val cy = oy + (ny - oy) * t
                val ddx = cx - bu.x; val ddy = cy - bu.y
                val d = sqrt(ddx * ddx + ddy * ddy) + 1e-6f
                hitNx = ddx / d; hitNy = ddy / d
                tipo = TipoContacto.BUMPER; mat = Material.PLASTICO
                bumperHit = bu
            }
        }

        // Flippers (capsula em rotacao)
        val fEsqT = resolverFlipper(b, ox, oy, nx, ny, flipEsq)
        if (fEsqT.t >= 0f && fEsqT.t < melhorT) {
            melhorT = fEsqT.t; hitNx = fEsqT.nx; hitNy = fEsqT.ny
            tipo = TipoContacto.FLIPPER; mat = Material.METAL
        }
        val fDirT = resolverFlipper(b, ox, oy, nx, ny, flipDir)
        if (fDirT.t >= 0f && fDirT.t < melhorT) {
            melhorT = fDirT.t; hitNx = fDirT.nx; hitNy = fDirT.ny
            tipo = TipoContacto.FLIPPER; mat = Material.METAL
        }
        val fUpT = resolverFlipper(b, ox, oy, nx, ny, flipUpper)
        if (fUpT.t >= 0f && fUpT.t < melhorT) {
            melhorT = fUpT.t; hitNx = fUpT.nx; hitNy = fUpT.ny
            tipo = TipoContacto.FLIPPER; mat = Material.METAL
        }

        if (melhorT > 1f) return false

        // aplica resolucao
        b.x = ox + (nx - ox) * melhorT + hitNx * 0.001f
        b.y = oy + (ny - oy) * melhorT + hitNy * 0.001f

        val vn = b.vx * hitNx + b.vy * hitNy
        if (vn < 0) {
            val rest = restitution(mat)
            b.vx -= (1 + rest) * vn * hitNx
            b.vy -= (1 + rest) * vn * hitNy
        }

        // efeitos especiais
        when (tipo) {
            TipoContacto.BUMPER -> {
                bumperHit?.flash = 1f
                // impulso de pop
                b.vx += hitNx * 42f; b.vy += hitNy * 42f
                registo(tipo, b.x, b.y, 0)
            }
            TipoContacto.SLING -> {
                for (s in slings) {
                    val mx = (s.x1 + s.x2) * 0.5f; val my = (s.y1 + s.y2) * 0.5f
                    val ddx = b.x - mx; val ddy = b.y - my
                    val d = sqrt(ddx * ddx + ddy * ddy) + 1e-6f
                    b.vx += ddx / d * 34f; b.vy += ddy / d * 34f
                }
                registo(tipo, b.x, b.y, lado)
            }
            TipoContacto.FLIPPER -> {
                // transmissao do flipper em movimento
                val f = if (hitNx < 0) flipEsq else if (hitNy > 0 && b.y > 18f) flipUpper else flipDir
                if (f.t > 0.01f) {
                    val pvx = -sin(f.ang) * f.comp * 2.2f * f.t
                    val pvy = cos(f.ang) * f.comp * 2.2f * f.t
                    b.vx += pvx * 0.85f
                    b.vy += pvy * 0.85f
                }
            }
            TipoContacto.RAMPA -> {
                if (b.vy > 8f) {
                    b.emRampa = true
                    b.rampaT = 0f
                    registo(tipo, b.x, b.y, lado)
                }
            }
            TipoContacto.ORBITA -> { registo(tipo, b.x, b.y, 0) }
            else -> { if (vn < -25f) registo(tipo, b.x, b.y, lado) }
        }
        return true
    }

    private fun restitution(m: Material) = when (m) {
        Material.MADEIRA -> 0.55f
        Material.METAL -> 0.68f
        Material.BORRACHA -> 0.5f
        Material.PLASTICO -> 0.6f
    }

    private class SweepResult { var t = -1f; var nx = 0f; var ny = 0f }
    private val sweepRes = SweepResult()

    private fun resolverFlipper(b: Bola, ox: Float, oy: Float, nx: Float, ny: Float, f: Flipper): SweepResult {
        sweepRes.t = -1f
        val dirX = if (f.dir < 0) 1f else -1f
        val ex = f.x + cos(f.ang) * f.comp * dirX
        val ey = f.y + sin(f.ang) * f.comp
        val t = closestSegPoint(ox, oy, nx, ny, f.x, f.y, ex, ey)
        val cx = ox + (nx - ox) * t
        val cy = oy + (ny - oy) * t
        val ddx = cx - closestPointOnSeg(cx, cy, f.x, f.y, ex, ey).let { it.first - cx }
        // distancia correcta
        val cp = closestPointOnSeg(cx, cy, f.x, f.y, ex, ey)
        val ddx2 = cx - cp.first; val ddy2 = cy - cp.second
        val d2 = ddx2 * ddx2 + ddy2 * ddy2
        val rr = 0.32f + raioBola
        if (d2 < rr * rr && d2 > 1e-9f) {
            val d = sqrt(d2)
            sweepRes.t = t
            sweepRes.nx = ddx2 / d; sweepRes.ny = ddy2 / d
        }
        return sweepRes
    }

    private fun passoRampa(b: Bola, h: Double) {
        b.rampaT += h * 1.6
        if (b.rampaT >= 1f) {
            b.emRampa = false
            b.rampaT = 0f
            // saida da rampa: direccao consoante lado
            b.vy = -abs(b.vy) * 0.4f
            b.vx *= 0.6f
        }
    }

    // ---------------- helpers geometricos ----------------

    private fun closestOnSeg(ox: Float, oy: Float, nx: Float, ny: Float, x1: Float, y1: Float, x2: Float, y2: Float): Pair<Float, Float> {
        val t = closestParam(ox, oy, nx, ny, x1, y1, x2, y2)
        return Pair(ox + (nx - ox) * t, oy + (ny - oy) * t)
    }

    private fun closestParam(ox: Float, oy: Float, nx: Float, ny: Float, x1: Float, y1: Float, x2: Float, y2: Float): Float {
        val ex = x2 - x1; val ey = y2 - y1
        val dx = nx - ox; val dy = ny - oy
        val len2 = ex * ex + ey * ey + 1e-9f
        return (((x1 - ox) * ex + (y1 - oy) * ey) / len2).coerceIn(0f, 1f)
    }

    private fun closestPointOnSeg(px: Float, py: Float, x1: Float, y1: Float, x2: Float, y2: Float): Pair<Float, Float> {
        val ex = x2 - x1; val ey = y2 - y1
        val len2 = ex * ex + ey * ey + 1e-9f
        val t = (((px - x1) * ex + (py - y1) * ey) / len2).coerceIn(0f, 1f)
        return Pair(x1 + ex * t, y1 + ey * t)
    }

    private fun closestSegPoint(ox: Float, oy: Float, nx: Float, ny: Float, x1: Float, y1: Float, x2: Float, y2: Float): Float {
        return closestParam(ox, oy, nx, ny, x1, y1, x2, y2)
    }

    /** Varrimento circulo vs circulo estatico. Devolve t in [0,1] ou -1. */
    private fun circleSweep(ox: Float, oy: Float, nx: Float, ny: Float, cx: Float, cy: Float, r: Float): Float {
        val dx = nx - ox; val dy = ny - oy
        constVal = ox - cx; constVal2 = oy - cy
        val a = dx * dx + dy * dy
        if (a < 1e-9f) return -1f
        val b = 2f * (constVal * dx + constVal2 * dy)
        val c = constVal * constVal + constVal2 * constVal2 - r * r
        val disc = b * b - 4f * a * c
        if (disc < 0f) return -1f
        val t = (-b - sqrt(disc)) / (2f * a)
        return if (t >= 0f && t <= 1f) t else -1f
    }

    companion object {
        private const val DEG = PI / 180f
        private var constVal = 0f
        private var constVal2 = 0f
    }

    // ---------------- acoes ----------------

    fun lancar(carga: Float) {
        val b = bolas[0]
        b.activa = true
        b.x = plungerX; b.y = 3f
        b.vy = 60f + carga * 75f
        b.vx = 0f
        plungerForca = 0f
    }

    fun microImpulso() {
        for (i in 0 until bolasVivas) {
            val b = bolas[i]
            if (!b.activa) continue
            val ang = (b.x * 37f + b.y * 91f) % 6.28f
            b.vx += cos(ang) * 18f
            b.vy += abs(sin(ang)) * 18f + 10f
        }
    }

    fun nudge(dir: Float) {
        for (i in 0 until bolasVivas) {
            val b = bolas[i]
            if (!b.activa) continue
            b.vx += dir * 26f
            b.vy += 8f
        }
    }

    fun adicionarBolaMultiball() {
        for (i in 1 until 3) {
            if (!bolas[i].activa) {
                bolas[i].activa = true
                bolas[i].x = saucerX; bolas[i].y = saucerY - 2f
                bolas[i].vx = (if (i == 1) -20f else 20f)
                bolas[i].vy = -10f
                bolasVivas = max(bolasVivas, i + 1)
                return
            }
        }
    }

    fun drenarBola(): Boolean {
        var todas = true
        for (i in 0 until bolasVivas) {
            if (bolas[i].activa) { todas = false; break }
        }
        if (todas && bolasVivas > 0) {
            bolasVivas = 0
            return true
        }
        return false
    }

    fun novaPartida() {
        bolasVivas = 1
        bolas[0].activa = false
        bolas[1].activa = false
        bolas[2].activa = false
        bolas[0].x = plungerX; bolas[0].y = 3f
        bolas[0].vx = 0f; bolas[0].vy = 0f
        for (d in drops) { d.abaixo = false; d.t = 0f }
    }

    fun novaBola() {
        bolas[0].activa = false
        bolas[0].x = plungerX; bolas[0].y = 3f
        bolas[0].vx = 0f; bolas[0].vy = 0f
        bolasVivas = 1
    }
}

enum class TipoContacto { PAREDE, POST, BUMPER, SLING, RAMPA, ORBITA, FLIPPER, DROP, SAUCER }