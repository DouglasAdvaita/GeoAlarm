package io.github.douglasadvaita.geoalarm.util

import android.content.Context

// Preferencias del rastreo a pedido desde la web. Por defecto prendido:
// pregunta cada minuto si hay busqueda pedida (sin pedir: no manda nada).
object RastreoPrefs {
    private const val P = "rastreo_prefs"
    private const val K_ON = "enabled"

    fun enabled(ctx: Context): Boolean =
        ctx.getSharedPreferences(P, Context.MODE_PRIVATE).getBoolean(K_ON, true)

    fun setEnabled(ctx: Context, on: Boolean) {
        ctx.getSharedPreferences(P, Context.MODE_PRIVATE).edit().putBoolean(K_ON, on).apply()
    }
}
