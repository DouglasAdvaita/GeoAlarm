package io.github.douglasadvaita.geoalarm.util

import android.content.Context

// Preferencias del rastreo a pedido desde la web. Por defecto prendido:
// pregunta cada minuto si hay busqueda pedida (sin pedir: no manda nada).
object RastreoPrefs {
    private const val P = "rastreo_prefs"
    private const val K_ON = "enabled"
    private const val K_USER = "user"
    private const val K_PASS = "password"
    private const val K_OWN_USER = "own_user"
    private const val K_OWN_PASS = "own_password"

    fun enabled(ctx: Context): Boolean =
        ctx.getSharedPreferences(P, Context.MODE_PRIVATE).getBoolean(K_ON, true)

    fun setEnabled(ctx: Context, on: Boolean) {
        ctx.getSharedPreferences(P, Context.MODE_PRIVATE).edit().putBoolean(K_ON, on).apply()
    }

    fun user(ctx: Context): String =
        ctx.getSharedPreferences(P, Context.MODE_PRIVATE).getString(K_USER, "") ?: ""

    fun password(ctx: Context): String =
        ctx.getSharedPreferences(P, Context.MODE_PRIVATE).getString(K_PASS, "") ?: ""

    fun setCredenciales(ctx: Context, user: String, password: String) {
        ctx.getSharedPreferences(P, Context.MODE_PRIVATE).edit()
            .putString(K_USER, user)
            .putString(K_PASS, password)
            .apply()
    }

    // Cuenta propia de este celular (con la que reporta su ubicacion)
    fun ownUser(ctx: Context): String =
        ctx.getSharedPreferences(P, Context.MODE_PRIVATE).getString(K_OWN_USER, "") ?: ""

    fun ownPass(ctx: Context): String =
        ctx.getSharedPreferences(P, Context.MODE_PRIVATE).getString(K_OWN_PASS, "") ?: ""

    fun setOwnUser(ctx: Context, user: String) {
        ctx.getSharedPreferences(P, Context.MODE_PRIVATE).edit().putString(K_OWN_USER, user).apply()
    }

    fun setOwnPass(ctx: Context, password: String) {
        ctx.getSharedPreferences(P, Context.MODE_PRIVATE).edit().putString(K_OWN_PASS, password).apply()
    }
}
