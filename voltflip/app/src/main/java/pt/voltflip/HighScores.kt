package pt.voltflip

import android.content.Context

/** Top 10 high scores locais, persistidos em SharedPreferences. */
object HighScores {
    private const val PREF = "voltflip_scores"
    private const val KEY = "scores"
    private var ctx: Context? = null

    fun init(c: Context) { ctx = c.applicationContext }

    fun registar(pontos: Long) {
        val c = ctx ?: return
        val p = c.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val lista = ler(p).toMutableList()
        lista.add(pontos)
        lista.sortDescending()
        val top = lista.take(10)
        p.edit().putString(KEY, top.joinToString(",")).apply()
    }

    fun top(): List<Long> {
        val c = ctx ?: return emptyList()
        return ler(c.getSharedPreferences(PREF, Context.MODE_PRIVATE))
    }

    private fun ler(p: android.content.SharedPreferences): List<Long> {
        val s = p.getString(KEY, "") ?: ""
        if (s.isBlank()) return emptyList()
        return s.split(",").mapNotNull { it.toLongOrNull() }
    }
}