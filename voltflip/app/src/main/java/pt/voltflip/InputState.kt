package pt.voltflip

/** Estado de input partilhado entre UI e simulacao. Sem alocacao por frame. */
class InputState {
    @Volatile var flipEsqPremido = false
    @Volatile var flipDirPremido = false
    @Volatile var plungerPuxado = false
    @Volatile var plungerLargo = false
    @Volatile var plungerCarga = 0f
    @Volatile var nudgeDir = 0f // -1 esq, +1 dir

    fun consumirLargo() { plungerLargo = false }
}