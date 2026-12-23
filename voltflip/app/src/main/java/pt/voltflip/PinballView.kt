package pt.voltflip

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView

/**
 * VOLTFLIP - mesa RC Night Grand Prix.
 * Loop proprio: simulacao a 240 Hz (substeps), render a 60 fps com interpolacao.
 * Zero alocacao no loop de jogo (pools pre-aquecidos).
 */
class PinballView(ctx: Context) : SurfaceView(ctx), SurfaceHolder.Callback, Runnable {

    private val mesa = Mesa()
    private val regras = RuleEngine()
    private val input = InputState()
    private val audio = AudioMixer(ctx)
    private val dmd = Dmd()
    private val camera = CameraFollow()
    private val particulas = ParticlePool(96)
    private val render = MesaRenderer()

    @Volatile private var aCorrer = false
    private var thread: Thread? = null

    // Simulacao
    private val dtSim = 1.0 / 240.0
    private var acum = 0.0
    private var tempoBola = 0.0

    // Interpolacao render
    private var alphaRender = 0f

    // Watchdog anti-encravamento
    private var tempoParado = 0.0

    // Nudge/tilt
    private var cooldownNudge = 0.0
    private var avisosTilt = 0
    private var tiltActivo = false

    // Qualidade adaptativa
    private var frameMsEma = 16.0
    private var tempoBaixo = 0.0
    private var nivelQualidade = 2 // 2=alto, 1=medio

    init {
        holder.addCallback(this)
        audio.preparar()
        regras.onChange = { evt ->
            dmd.callout(evt)
            audio.evento(evt)
        }
    }

    fun parar() {
        aCorrer = false
        thread?.join(300)
        audio.liberar()
    }

    override fun surfaceCreated(h: SurfaceHolder) {
        aCorrer = true
        thread = Thread(this).also { it.start() }
    }

    override fun surfaceChanged(h: SurfaceHolder, f: Int, w: Int, ht: Int) {
        mesa.definirEcrã(w, ht)
        render.preparar(w, ht)
    }

    override fun surfaceDestroyed(h: SurfaceHolder) {
        aCorrer = false
        thread?.join(500)
    }

    override fun run() {
        val hf = holder
        var ultimo = System.nanoTime()
        while (aCorrer) {
            var agora = System.nanoTime()
            var dt = (agora - ultimo) / 1e9
            ultimo = agora
            if (dt > 0.1) dt = 0.1 // protecao alt-tab

            // --- SIMULACAO 240 Hz ---
            acum += dt
            var substeps = 0
            while (acum >= dtSim && substeps < 60) {
                passoSim(dtSim)
                acum -= dtSim
                substeps++
            }
            alphaRender = (acum / dtSim).toFloat().coerceIn(0f, 1f)

            // --- RENDER ---
            val t0 = System.nanoTime()
            camera.seguir(mesa.bolaX, mesa.bolaY, mesa.bolaVx, mesa.bolaVy, dt)
            particulas.atualizar(dt)
            dmd.atualizar(dt, regras)
            audio.tick(dt, mesa.bolaVelocidade(), regras.multiball, tiltActivo)
            synchronized(hf) {
                val c = hf.lockCanvas()
                if (c != null) {
                    try {
                        c.drawColor(Color.BLACK)
                        render.desenhar(c, mesa, regras, camera, particulas, dmd, input, alphaRender, nivelQualidade, tempoBola)
                    } finally {
                        hf.unlockCanvasAndPost(c)
                    }
                }
            }
            val ms = (System.nanoTime() - t0) / 1e6
            frameMsEma = frameMsEma * 0.95 + ms * 0.05
            monitorizarQualidade(dt)
        }
    }

    private fun monitorizarQualidade(dt: Double) {
        if (frameMsEma > 18.0) {
            tempoBaixo += dt
            if (tempoBaixo > 10.0 && nivelQualidade > 1) {
                nivelQualidade--
                tempoBaixo = 0.0
                frameMsEma = 16.0
            }
        } else {
            tempoBaixo = 0.0
        }
    }

    private fun passoSim(dt: Double) {
        tempoBola += dt
        cooldownNudge = (cooldownNudge - dt).coerceAtLeast(0.0)

        if (regras.estado == Estado.ATTRACT) {
            // attract: bola em repouso no lancador
            return
        }

        mesa.passoFisica(dt, input, regras)

        // Contactos -> regras
        for (hit in mesa.drenarContactos()) {
            regras.contacto(hit)
            when (hit.tipo) {
                TipoContacto.BUMPER -> { particulas.faisca(hit.x, hit.y); audio.sfx("bumper", hit.x) }
                TipoContacto.SLING -> { particulas.faisca(hit.x, hit.y); audio.sfx("sling", hit.x) }
                TipoContacto.RAMPA -> { regras.rampa(hit.lado); audio.sfx("rampa", hit.x) }
                TipoContacto.SPINNER -> audio.sfx("spinner", hit.x)
                else -> {}
            }
        }

        // Plunger
        if (regras.estado == Estado.LANCAMENTO && input.plungerPuxado) {
            mesa.plungerForca = input.plungerCarga
        }
        if (input.plungerLargo && regras.estado == Estado.LANCAMENTO) {
            mesa.lancar(input.plungerCarga)
            regras.lancar()
            audio.sfx("lancamento", 0f)
            if (input.plungerCarga > 0.85) regras.skillShot()
        }

        // Watchdog anti-encravamento
        if (regras.estado == Estado.JOGO && !regras.multiball) {
            if (mesa.bolaVelocidade() < 0.15) {
                tempoParado += dt
                if (tempoParado > 1.2) {
                    mesa.microImpulso()
                    tempoParado = 0.0
                }
            } else tempoParado = 0.0
        }

        // Bola perdida
        if (mesa.drenarBola()) {
            audio.sfx("drain", 0f)
            val fim = regras.bolaPerdida()
            if (fim) {
                audio.fimPartida()
                dmd.callout("FIM")
            }
        }

        // Flippers: input no mesmo frame
        mesa.passoFlippers(dt, input.flipEsqPremido, input.flipDirPremido)
    }

    // ---------------- INPUT ----------------

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val w = width.toFloat(); val h = height.toFloat()
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val i = e.actionIndex
                val x = e.getX(i); val y = e.getY(i)
                processarToque(x, y, true)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val i = e.actionIndex
                val x = e.getX(i); val y = e.getY(i)
                processarToque(x, y, false)
            }
        }
        return true
    }

    private fun processarToque(x: Float, y: Float, premido: Boolean) {
        val zonaBaixa = y > height * 0.72f
        if (zonaBaixa) {
            if (x < width * 0.42f) { input.flipEsqPremido = premido; if (premido) audio.sfx("flipper", -0.6f) }
            else if (x > width * 0.58f) { input.flipDirPremido = premido; if (premido) audio.sfx("flipper", 0.6f) }
            else {
                // zona central: nudge ou plunger
                if (regras.estado == Estado.LANCAMENTO && premido) {
                    input.plungerPuxado = true
                } else if (premido) {
                    nudge()
                }
                if (!premido) { input.plungerLargo = true; input.plungerPuxado = false }
            }
        } else {
            if (premido) regras.tocarAttract()
        }
    }

    private fun nudge() {
        if (cooldownNudge > 0 || tiltActivo) return
        cooldownNudge = 0.45
        mesa.nudge(input.nudgeDir)
        avisosTilt++
        if (avisosTilt >= 3) {
            tiltActivo = true
            regras.tilt()
            audio.sfx("tilt", 0f)
        } else {
            audio.sfx("nudge", 0f)
        }
    }

    override fun onKeyDown(k: Int, e: android.view.KeyEvent): Boolean {
        when (k) {
            android.view.KeyEvent.KEYCODE_VOLUME_DOWN -> { input.flipEsqPremido = true; return true }
            android.view.KeyEvent.KEYCODE_VOLUME_UP -> { input.flipDirPremido = true; return true }
        }
        return super.onKeyDown(k, e)
    }

    override fun onKeyUp(k: Int, e: android.view.KeyEvent): Boolean {
        when (k) {
            android.view.KeyEvent.KEYCODE_VOLUME_DOWN -> { input.flipEsqPremido = false; return true }
            android.view.KeyEvent.KEYCODE_VOLUME_UP -> { input.flipDirPremido = false; return true }
        }
        return super.onKeyUp(k, e)
    }
}