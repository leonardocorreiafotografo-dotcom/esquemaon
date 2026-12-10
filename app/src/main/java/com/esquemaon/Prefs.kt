package com.esquemaon

import android.content.Context
import android.content.SharedPreferences

/** Preferências do app (somente neste aparelho). */
object Prefs {
    private var sp: SharedPreferences? = null

    fun init(ctx: Context) {
        if (sp == null) sp = ctx.applicationContext.getSharedPreferences("eo", Context.MODE_PRIVATE)
    }

    private fun p(): SharedPreferences = sp ?: throw IllegalStateException("Prefs.init não foi chamado")

    fun getBool(key: String, def: Boolean): Boolean = p().getBoolean(key, def)
    fun putBool(key: String, v: Boolean) { p().edit().putBoolean(key, v).apply() }
    fun getInt(key: String, def: Int): Int = p().getInt(key, def)
    fun putInt(key: String, v: Int) { p().edit().putInt(key, v).apply() }
    fun getLong(key: String, def: Long): Long = p().getLong(key, def)
    fun putLong(key: String, v: Long) { p().edit().putLong(key, v).apply() }
    fun getString(key: String, def: String): String = p().getString(key, def) ?: def
    fun putString(key: String, v: String) { p().edit().putString(key, v).apply() }
    /** Grava já (antes de o app fechar): usado para guardar o erro que derrubou o app. */
    fun putStringNow(key: String, v: String) { p().edit().putString(key, v).commit() }
    fun clearAll() { p().edit().clear().apply() }

    // Chaves usadas em mais de um lugar
    const val SHOW_DISTANCE = "showDistance"     // mostrar faixa de distância no meu card
    const val VIBRATE = "vibrate"                // vibração curta nos avisos
    const val RELAY_ONLY_CHARGING = "relayCharging" // repassar mensagens de outros só carregando
    const val ZONE_AUTO = "zoneAuto"           // ponto de encontro: sugerir automático
    const val COUPLE_MODE = "coupleMode"       // modalidade padrão com casais
    const val RELAY_LIMIT_MB = "relayLimitMb"    // limite diário de repasse
}
