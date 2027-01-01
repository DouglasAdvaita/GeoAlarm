package io.github.douglasadvaita.geoalarm.service

import android.content.Context
import io.github.douglasadvaita.geoalarm.data.AppDatabase
import io.github.douglasadvaita.geoalarm.data.TrackDay
import io.github.douglasadvaita.geoalarm.util.TrackCodec
import io.github.douglasadvaita.geoalarm.util.TrackDates
import io.github.douglasadvaita.geoalarm.util.TrackPoint

object TrackCompactor {
    suspend fun compactDay(context: Context, dayKey: Int, deleteRaw: Boolean = true) {
        val dao = AppDatabase.get(context.applicationContext).trackDao()
        val records = dao.getPoints(dayKey)
        if (records.size < 2) return
        val points = records.map { TrackPoint(it.lat, it.lng, it.atMs) }
        val compact = TrackCodec.simplify(points, 10.0)
        if (compact.size < 2) return
        var distance = 0.0
        for (i in 1 until points.size) {
            val a = points[i - 1]
            val b = points[i]
            val d = TrackCodec.distanceM(a.lat, a.lng, b.lat, b.lng)
            if (d >= 3.0) distance += d
        }
        dao.upsertDay(
            TrackDay(
                dayKey = dayKey,
                startLat = points.first().lat,
                startLng = points.first().lng,
                startMs = points.first().atMs,
                endMs = points.last().atMs,
                distanceM = distance,
                encoded = TrackCodec.encode(compact)
            )
        )
        if (deleteRaw) dao.deletePoints(dayKey)
    }

    // Compacta el día de hoy al instante (para ver el recorrido recién hecho)
    // sin borrar los puntos crudos: el compactado diario de las 05:00 los
    // elimina recién al día siguiente, así no se pierde lo que siga grabando.
    suspend fun compactToday(context: Context) {
        compactDay(context, TrackDates.dayKey(System.currentTimeMillis()), deleteRaw = false)
    }

    suspend fun compactPreviousDay(context: Context) {
        val previous = java.time.LocalDate.now().minusDays(1)
        compactDay(context, TrackDates.dayKey(previous))
    }

    // Compacta cualquier dia con puntos crudos pendientes, aunque ya tenga
    // fila compactada (p. ej. si la fila se creo temprano y siguieron entrando
    // puntos, o si el aviso de las 05:00 no corrio). Sin esto, el dia queda
    // incompleto o no aparece en Recorridos aunque los puntos esten guardados.
    suspend fun compactMissingDays(context: Context) {
        val dao = AppDatabase.get(context.applicationContext).trackDao()
        val today = TrackDates.dayKey(System.currentTimeMillis())
        for (day in dao.pointDays()) {
            compactDay(context, day, deleteRaw = day != today)
        }
    }
}
