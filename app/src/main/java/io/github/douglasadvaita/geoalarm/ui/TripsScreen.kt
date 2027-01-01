package io.github.douglasadvaita.geoalarm.ui

import android.Manifest
import android.content.Context
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.location.Location
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Looper
import android.widget.Toast
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import io.github.douglasadvaita.geoalarm.data.AppDatabase
import io.github.douglasadvaita.geoalarm.data.TrackDay
import io.github.douglasadvaita.geoalarm.data.TrackStay
import io.github.douglasadvaita.geoalarm.service.TrackCompactor
import io.github.douglasadvaita.geoalarm.service.WatchService
import io.github.douglasadvaita.geoalarm.util.GpxExport
import io.github.douglasadvaita.geoalarm.util.TrackCodec
import io.github.douglasadvaita.geoalarm.util.TrackDates
import io.github.douglasadvaita.geoalarm.util.TrackPoint
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import io.github.douglasadvaita.geoalarm.util.TrackPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polygon
import org.osmdroid.views.overlay.Polyline
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun TripsScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val dao = remember { AppDatabase.get(ctx).trackDao() }
    val scope = rememberCoroutineScope()

    // Muestra el recorrido de hoy al instante y termina de compactar días
    // anteriores que hayan quedado con puntos crudos pendientes.
    LaunchedEffect(Unit) {
        TrackCompactor.compactMissingDays(ctx)
    }

    val today = LocalDate.now()
    var anchor by remember { mutableStateOf(today) }
    var mode by remember { mutableStateOf(ViewMode.WEEK) }
    var tracking by remember { mutableStateOf(TrackPrefs.enabled(ctx)) }
    var exporting by remember { mutableStateOf(false) }
    var myLat by remember { mutableStateOf<Double?>(null) }
    var myLng by remember { mutableStateOf<Double?>(null) }
    // Posición en vivo mientras la pantalla está abierta (se corta al salir)
    DisposableEffect(ctx, tracking) {
        var cb: LocationCallback? = null
        val hasPerm = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (tracking && hasPerm) {
            try {
                val fused = LocationServices.getFusedLocationProviderClient(ctx)
                fused.lastLocation.addOnSuccessListener { loc: Location? ->
                    if (loc != null) { myLat = loc.latitude; myLng = loc.longitude }
                }
                cb = object : LocationCallback() {
                    override fun onLocationResult(r: LocationResult) {
                        r.lastLocation?.let { myLat = it.latitude; myLng = it.longitude }
                    }
                }
                val req = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 10_000L)
                    .setMinUpdateDistanceMeters(5f)
                    .build()
                fused.requestLocationUpdates(req, cb as LocationCallback, Looper.getMainLooper())
            } catch (_: SecurityException) { cb = null }
        }
        onDispose {
            try {
                cb?.let { LocationServices.getFusedLocationProviderClient(ctx).removeLocationUpdates(it) }
            } catch (_: Exception) {}
        }
    }
    // Recompacta hoy cada 30 s: la línea del día crece sola en el mapa
    LaunchedEffect(tracking) {
        if (!tracking) return@LaunchedEffect
        while (true) {
            kotlinx.coroutines.delay(30_000L)
            try { TrackCompactor.compactToday(ctx) } catch (_: Exception) {}
        }
    }

    val range = when (mode) {
        ViewMode.DAY -> TrackDates.dayRange(anchor)
        ViewMode.WEEK -> TrackDates.weekRange(anchor)
        ViewMode.MONTH -> TrackDates.monthRange(anchor)
    }
    val fromKey = range.first
    val toKey = range.second
    val days by remember(fromKey, toKey) { dao.observeDays(fromKey, toKey) }
        .collectAsState(initial = emptyList())
    val stays by remember(fromKey, toKey) { dao.observeStays(fromKey, toKey) }
        .collectAsState(initial = emptyList())

    // En "Hoy" el slider recorre el día y mueve el puntero sobre el recorrido guardado.
    val dayPoints = remember(days, mode) {
        if (mode == ViewMode.DAY) {
            days.firstOrNull()?.let {
                TrackCodec.decode(it.startLat, it.startLng, it.startMs, it.encoded)
            } ?: emptyList()
        } else emptyList()
    }
    // El slider recorre la excursión: recorta solo el tiempo sin movimiento
    // anterior al primer viaje y posterior al último; las paradas intermedias cuentan.
    val dayPath = remember(dayPoints) { excursionPath(dayPoints) }
    var dayFrac by remember(fromKey, mode) { mutableStateOf(1f) }
    val dayPoint = remember(dayPath, dayFrac) { pointAt(dayPath, dayFrac) }

    val label = when (mode) {
        ViewMode.DAY -> {
            val d = TrackDates.dateOf(fromKey)
            TrackDates.weekdayShort(fromKey).replaceFirstChar { it.uppercase() } +
                " ${d.dayOfMonth} ${TrackDates.monthName(d).take(3)}"
        }
        ViewMode.MONTH -> TrackDates.monthName(anchor) + " " + anchor.year
        ViewMode.WEEK -> {
            val monday = TrackDates.dateOf(fromKey)
            val sunday = TrackDates.dateOf(toKey)
            "${monday.dayOfMonth} ${TrackDates.monthName(monday).take(3)} – " +
                "${sunday.dayOfMonth} ${TrackDates.monthName(sunday).take(3)}"
        }
    }

    val hasLocation = ContextCompat.checkSelfPermission(
        ctx, Manifest.permission.ACCESS_FINE_LOCATION
    ) == PackageManager.PERMISSION_GRANTED

    fun shift(dir: Long) {
        anchor = when (mode) {
            ViewMode.DAY -> anchor.plusDays(dir)
            ViewMode.WEEK -> anchor.plusDays(7 * dir)
            ViewMode.MONTH -> anchor.plusMonths(dir)
        }
    }

    fun toggleTracking(on: Boolean) {
        tracking = on
        TrackPrefs.setEnabled(ctx, on)
        val i = Intent(ctx, WatchService::class.java).apply { action = WatchService.ACTION_REFRESH }
        try {
            if (on) ContextCompat.startForegroundService(ctx, i) else ctx.startService(i)
        } catch (_: Exception) {}
    }

    fun export() {
        exporting = true
        scope.launch {
            val a = dao.getDays(fromKey, toKey)
            val b = dao.getStays(fromKey, toKey)
            if (a.isEmpty()) {
                exporting = false
                Toast.makeText(ctx, "No hay recorridos en el período", Toast.LENGTH_SHORT).show()
                return@launch
            }
            val gpx = GpxExport.build(a, b)
            val file = withContext(Dispatchers.IO) {
                GpxExport.write(ctx, "recorridos_${fromKey}_$toKey.gpx", gpx)
            }
            exporting = false
            if (file != null) GpxExport.share(ctx, file)
            else Toast.makeText(ctx, "No se pudo generar el archivo", Toast.LENGTH_SHORT).show()
        }
    }

    Scaffold(
        topBar = {
            androidx.compose.material3.TopAppBar(
                title = { Text("Recorridos") },
                navigationIcon = { TextButton(onClick = onBack) { Text("←", style = MaterialTheme.typography.headlineMedium) } }
            )
        }
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).padding(16.dp).verticalScroll(rememberScrollState())) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Switch(checked = tracking, onCheckedChange = { toggleTracking(it) })
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text("Seguimiento continuo", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "Guarda recorridos y permanencias de cada día. Solo en este teléfono.",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
        if (tracking && !hasLocation) {
            Text(
                "Falta permiso de ubicación: no se podrá registrar.",
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall
            )
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { shift(-1) }) { Text("‹") }
            Text(
                label,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center
            )
            TextButton(onClick = { mode = ViewMode.DAY; anchor = today }) { Text("Hoy") }
            TextButton(onClick = { shift(1) }) { Text("›") }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            for (m in listOf(ViewMode.DAY, ViewMode.WEEK, ViewMode.MONTH)) {
                val on = mode == m
                TextButton(onClick = { mode = m }) {
                    Text(
                        m.label,
                        fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                        color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            TextButton(enabled = !exporting, onClick = { export() }) {
                Text(if (exporting) "Exportando…" else "Exportar GPX")
            }
        }
        TripsMap(
            modifier = Modifier.fillMaxWidth().height(330.dp),
            days = days,
            stays = stays,
            rangeKey = "$fromKey-$toKey",
            singleDay = mode == ViewMode.DAY && days.size == 1,
            myLat = myLat,
            myLng = myLng,
            focusLat = dayPoint?.lat,
            focusLng = dayPoint?.lng
        )
        if (mode == ViewMode.DAY && dayPath.isNotEmpty()) {
            val selMs = dayPoint?.atMs ?: dayPath.last().atMs
            Slider(
                value = dayFrac,
                onValueChange = { dayFrac = it },
                modifier = Modifier.fillMaxWidth()
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(hhmm(dayPath.first().atMs), style = MaterialTheme.typography.labelSmall)
                Text(
                    hhmm(selMs),
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Bold
                )
                Text(hhmm(dayPath.last().atMs), style = MaterialTheme.typography.labelSmall)
            }
        }
        if (days.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            ModeLegendRow()
        }
        Spacer(Modifier.height(8.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(days, key = { it.dayKey }) { d -> LegendChip(d) }
        }
    }
    }
}

@Composable
private fun LegendChip(d: TrackDay) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(12.dp)
                .background(Color(dayColor(d.dayKey)), RoundedCornerShape(3.dp))
        )
        Spacer(Modifier.width(5.dp))
        Text(
            "${TrackDates.weekdayShort(d.dayKey)} ${TrackDates.dateOf(d.dayKey).dayOfMonth} · " +
                String.format(Locale.US, "%.1f", d.distanceM / 1000.0).replace('.', ',') + " km",
            style = MaterialTheme.typography.bodySmall
        )
    }
}

@Composable
private fun TripsMap(
    modifier: Modifier,
    days: List<TrackDay>,
    stays: List<TrackStay>,
    rangeKey: String,
    singleDay: Boolean = false,
    myLat: Double?,
    myLng: Double?,
    focusLat: Double? = null,
    focusLng: Double? = null
) {
    val fitRef = remember { arrayOf("") }
    var mapView by remember { mutableStateOf<org.osmdroid.views.MapView?>(null) }
    Box(modifier.clipToBounds()) {
    AndroidView(
        modifier = Modifier.fillMaxSize().clipToBounds(),
        factory = { c: Context ->
            org.osmdroid.views.MapView(c).apply {
                mapView = this
                setTileSource(TileSourceFactory.MAPNIK)
                setMultiTouchControls(true)
                setTilesScaledToDpi(true)
                onResume()
                controller.setZoom(12.0)
                controller.setCenter(GeoPoint(-34.9011, -56.1645))
            }
        },
        update = { mv ->
            mv.overlays.clear()
            val all = ArrayList<GeoPoint>()
            val density = mv.resources.displayMetrics.density
            for (d in days) {
                val pts = TrackCodec.decode(d.startLat, d.startLng, d.startMs, d.encoded)
                if (pts.size >= 2) {
                    // Un trazo por modo (a pie, bici, auto, avión) dentro del mismo día.
                    // En un solo día, cada tramo entre pausas tiene su propio color.
                    val runList = TrackModes.runs(pts)
                    val colors = runColors(runList, singleDay, d.dayKey)
                    runList.forEachIndexed { idx, run ->
                        mv.overlays.add(Polyline().apply {
                            setPoints(run.points.map { GeoPoint(it.lat, it.lng) })
                            outlinePaint.color = colors[idx]
                            TrackModes.applyStyle(this, run.mode, density)
                        })
                    }
                    all.add(GeoPoint(pts.first().lat, pts.first().lng))
                    all.add(GeoPoint(pts.last().lat, pts.last().lng))
                }
            }
            for (s in stays) {
                val color = if (singleDay) LEG_COLORS[0] else dayColor(s.dayKey)
                val rgb = color and 0x00FFFFFF
                val c = GeoPoint(s.lat, s.lng)
                all.add(c)
                mv.overlays.add(Polygon().apply {
                    points = Polygon.pointsAsCircle(c, s.radiusM.toDouble())
                        .filterIndexed { i, _ -> i % 18 == 0 }
                    fillColor = rgb or 0x33000000
                    strokeColor = rgb or (0x99000000.toInt())
                    strokeWidth = 2f
                })
                mv.overlays.add(Marker(mv).apply {
                    position = c
                    // Misma convención que el resto: el pin indica desde su punta inferior.
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                    title = "Permanencia"
                    snippet = "${s.radiusM.toInt()} m de radio"
                })
            }
            val pinLat = focusLat ?: myLat
            val pinLng = focusLng ?: myLng
            if (pinLat != null && pinLng != null) {
                val me = GeoPoint(pinLat, pinLng)
                all.add(me)
                mv.overlays.add(Marker(mv).apply {
                    position = me
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                    title = "Yo"
                    icon = mePin(mv)
                })
            }
            mv.invalidate()
            val fitKey = "$rangeKey-${days.size}-${stays.size}-${days.firstOrNull()?.endMs ?: 0}"
            if (all.isNotEmpty() && fitRef[0] != fitKey) {
                mv.post {
                    // Sin tamaño medido el encuadre sale con zoom absurdo: esperar al layout.
                    if (mv.width <= 0 || mv.height <= 0) return@post
                    fitRef[0] = fitKey
                    try {
                        if (all.size > 1) {
                            // Encuadre con contexto: al entrar nunca más cerca de ~600 m de ancho,
                            // así se ven unas 6 manzanas alrededor del recorrido.
                            val bb = BoundingBox.fromGeoPoints(all)
                            val cLat = (bb.latNorth + bb.latSouth) / 2.0
                            val cLng = (bb.lonEast + bb.lonWest) / 2.0
                            val cosLat = kotlin.math.cos(Math.toRadians(cLat)).coerceAtLeast(0.2)
                            val halfLat = maxOf((bb.latNorth - bb.latSouth) / 2.0, 0.0054 / 2.0)
                            val halfLng = maxOf((bb.lonEast - bb.lonWest) / 2.0, 0.0054 / 2.0 / cosLat)
                            mv.zoomToBoundingBox(
                                BoundingBox(cLat + halfLat, cLng + halfLng, cLat - halfLat, cLng - halfLng),
                                false,
                                60
                            )
                        } else {
                            mv.controller.setZoom(16.0)
                            mv.controller.setCenter(all[0])
                        }
                    } catch (_: Exception) {}
                }
            }
        },
        onRelease = { mv ->
            try { mv.onPause() } catch (_: Exception) {}
            mv.onDetach()
        }
    )
        FloatingActionButton(
            onClick = {
                if (myLat != null && myLng != null) {
                    mapView?.controller?.animateTo(GeoPoint(myLat!!, myLng!!))
                    mapView?.controller?.setZoom(17.0)
                }
            },
            modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp)
        ) { Text("📍") }
    }
}

// Leyenda del trazo: a pie continuo, trotar rayas finas, bici rayas gruesas, auto puntos, avión puntos grandes
@Composable
private fun ModeLegendRow() {
    val c = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        ModeLegend("a pie", c, 1.8f, null)
        ModeLegend("trotar", c, 2.2f, floatArrayOf(6f, 5f))
        ModeLegend("bici", c, 3.4f, floatArrayOf(9f, 5f))
        ModeLegend("auto", c, 4.2f, floatArrayOf(0.1f, 12f))
        ModeLegend("avión", c, 7f, floatArrayOf(0.1f, 18f))
    }
}

@Composable
private fun ModeLegend(label: String, color: Color, strokeDp: Float, dashDp: FloatArray?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(22.dp, 10.dp)) {
            drawLine(
                color = color,
                start = Offset(0f, size.height / 2f),
                end = Offset(size.width, size.height / 2f),
                strokeWidth = strokeDp.dp.toPx(),
                cap = StrokeCap.Round,
                pathEffect = dashDp?.let { d ->
                    PathEffect.dashPathEffect(d.map { it.dp.toPx() }.toFloatArray(), 0f)
                }
            )
        }
        Spacer(Modifier.width(3.dp))
        Text(label, style = MaterialTheme.typography.labelSmall)
    }
}

// Deduce el modo de cada tramo a partir de la velocidad y lo dibuja con un trazo propio.
// El análisis se hace sobre el recorrido completo del día y con la velocidad suavizada en
// ventanas de 60 s, de modo que un salto de GPS o un semáforo no cambian el trazo.
private object TrackModes {
    enum class Mode { STOP, WALK, RUN, BIKE, CAR, PLANE }

    data class Run(val mode: Mode, val points: List<TrackPoint>)

    fun runs(points: List<TrackPoint>): List<Run> {
        val n = points.size - 1
        if (n < 1) return emptyList()
        val dist = DoubleArray(n)
        val secs = DoubleArray(n)
        val mids = LongArray(n)
        for (i in 0 until n) {
            val a = points[i]
            val b = points[i + 1]
            dist[i] = TrackCodec.distanceM(a.lat, a.lng, b.lat, b.lng)
            secs[i] = ((b.atMs - a.atMs) / 1000.0).coerceAtLeast(1.0)
            mids[i] = a.atMs + (b.atMs - a.atMs) / 2
        }
        val prefD = DoubleArray(n + 1)
        val prefS = DoubleArray(n + 1)
        for (i in 0 until n) {
            prefD[i + 1] = prefD[i] + dist[i]
            prefS[i + 1] = prefS[i] + secs[i]
        }
        val kmh = DoubleArray(n)
        var lo = 0
        var hi = 0
        for (i in 0 until n) {
            while (lo < i && mids[i] - mids[lo] > 30_000) lo++
            if (hi < i) hi = i
            while (hi + 1 < n && mids[hi + 1] - mids[i] <= 30_000) hi++
            val s = prefS[hi + 1] - prefS[lo]
            kmh[i] = if (s <= 0.0) 0.0 else (prefD[hi + 1] - prefD[lo]) / s * 3.6
        }
        val modes = Array(n) { classify(kmh[it]) }
        mergeShort(modes, secs)

        val out = ArrayList<Run>()
        var start = 0
        for (i in 0..n) {
            if (i == n || modes[i] != modes[start]) {
                var mode = modes[start]
                if (mode == Mode.PLANE) {
                    var d = 0.0
                    for (k in start until i) d += dist[k]
                    if (d < 5_000.0) mode = Mode.CAR
                }
                if (mode != Mode.STOP) out.add(Run(mode, points.subList(start, i + 1)))
                start = i
            }
        }
        return out
    }

    // Umbrales ajustados con los recorridos guardados: trotar 6,5-8,9 km/h,
    // bici 10-13,5 km/h y auto/bus 18-90 km/h. Deja aire entre los tres grupos.
    private fun classify(kmh: Double): Mode = when {
        kmh < 1.8 -> Mode.STOP
        kmh < 6.0 -> Mode.WALK
        kmh < 9.5 -> Mode.RUN
        kmh < 16.0 -> Mode.BIKE
        kmh < 160.0 -> Mode.CAR
        else -> Mode.PLANE
    }

    // Un tramo más corto que el mínimo de su modo se absorbe por el vecino más largo
    private fun mergeShort(modes: Array<Mode>, secs: DoubleArray) {
        repeat(3) {
            var i = 0
            while (i < modes.size) {
                var j = i
                while (j + 1 < modes.size && modes[j + 1] == modes[i]) j++
                var dur = 0.0
                for (k in i..j) dur += secs[k]
                if (dur < minSecs(modes[i])) {
                    val left = if (i > 0) neighborSecs(modes, secs, i - 1, -1) else -1.0
                    val right = if (j + 1 < modes.size) neighborSecs(modes, secs, j + 1, 1) else -1.0
                    val target = when {
                        left < 0.0 && right < 0.0 -> modes[i]
                        left < 0.0 -> modes[j + 1]
                        right < 0.0 -> modes[i - 1]
                        left >= right -> modes[i - 1]
                        else -> modes[j + 1]
                    }
                    for (k in i..j) modes[k] = target
                }
                i = j + 1
            }
        }
    }

    private fun neighborSecs(modes: Array<Mode>, secs: DoubleArray, from: Int, step: Int): Double {
        var k = from
        var s = 0.0
        var guard = 0
        while (k in modes.indices && modes[k] == modes[from] && guard < 10_000) {
            s += secs[k]
            k += step
            guard++
        }
        return s
    }

    private fun minSecs(m: Mode): Double = when (m) {
        Mode.WALK -> 20.0
        Mode.RUN -> 25.0
        Mode.BIKE -> 30.0
        Mode.CAR -> 45.0
        Mode.PLANE -> 120.0
        Mode.STOP -> 60.0
    }

    fun applyStyle(poly: Polyline, mode: Mode, density: Float) {
        val p = poly.outlinePaint
        p.isAntiAlias = true
        p.strokeCap = Paint.Cap.ROUND
        p.pathEffect = null
        when (mode) {
            Mode.WALK -> p.strokeWidth = 1.8f * density
            Mode.RUN -> {
                p.strokeWidth = 2.2f * density
                p.pathEffect = DashPathEffect(floatArrayOf(6f * density, 5f * density), 0f)
            }
            Mode.BIKE -> {
                p.strokeWidth = 3.4f * density
                p.pathEffect = DashPathEffect(floatArrayOf(9f * density, 5f * density), 0f)
            }
            Mode.CAR -> {
                p.strokeWidth = 4.2f * density
                p.pathEffect = DashPathEffect(floatArrayOf(0.1f, 12f * density), 0f)
            }
            Mode.PLANE -> {
                p.strokeWidth = 7f * density
                p.pathEffect = DashPathEffect(floatArrayOf(0.1f, 18f * density), 0f)
            }
            Mode.STOP -> p.strokeWidth = 2f * density
        }
    }
}

// Lunes celeste, martes rojo, miércoles amarillo, jueves azul,
// viernes rosa, sábado verde, domingo naranja
private enum class ViewMode(val label: String) {
    DAY("Día"),
    WEEK("Semana"),
    MONTH("Mes")
}

private fun dayColor(dayKey: Int): Int = when (TrackDates.weekdayOf(dayKey)) {
    DayOfWeek.MONDAY -> 0xFF4FC3F7.toInt()
    DayOfWeek.TUESDAY -> 0xFFE53935.toInt()
    DayOfWeek.WEDNESDAY -> 0xFFFDD835.toInt()
    DayOfWeek.THURSDAY -> 0xFF1E88E5.toInt()
    DayOfWeek.FRIDAY -> 0xFFF06292.toInt()
    DayOfWeek.SATURDAY -> 0xFF43A047.toInt()
    DayOfWeek.SUNDAY -> 0xFFFB8C00.toInt()
}

// Colores de los tramos cuando se mira un solo día: sin amarillo ni gris,
// para distinguir la ida de la vuelta cuando el recorrido se superpone.
private val LEG_COLORS = intArrayOf(
    0xFF1E88E5.toInt(), // azul
    0xFFE53935.toInt(), // rojo
    0xFF43A047.toInt(), // verde
    0xFF8E24AA.toInt(), // violeta
    0xFFF4511E.toInt(), // naranja
    0xFF00897B.toInt(), // verde azulado
    0xFFD81B60.toInt(), // magenta
    0xFF3949AB.toInt()  // índigo
)

// Una pausa de 10 minutos o más separa un tramo (ida o vuelta) del siguiente.
private const val PAUSE_MS = 10 * 60_000L

// Color por tramo: en un solo día cada ida o vuelta entre pausas cambia de color;
// en varios días manda el color del día.
private fun runColors(runs: List<TrackModes.Run>, singleDay: Boolean, dayKey: Int): List<Int> {
    val base = dayColor(dayKey)
    if (!singleDay) return List(runs.size) { base }
    val out = ArrayList<Int>(runs.size)
    var leg = 0
    for (i in runs.indices) {
        if (i > 0) {
            val prevEnd = runs[i - 1].points.last().atMs
            val start = runs[i].points.first().atMs
            if (start - prevEnd >= PAUSE_MS) leg++
        }
        out.add(LEG_COLORS[leg % LEG_COLORS.size])
    }
    return out
}

// Punto del recorrido en una fracción del tramo (0 = inicio, 1 = fin).
// Durante una parada sin puntos nuevos, el puntero se queda en el último punto
// conocido hasta que vuelve a haber movimiento, mostrando la permanencia.
private fun pointAt(points: List<TrackPoint>, frac: Float): TrackPoint? {
    if (points.isEmpty()) return null
    val a = points.first().atMs
    val b = points.last().atMs
    if (b <= a) return points.last()
    val t = a + ((b - a) * frac.coerceIn(0f, 1f)).toLong()
    var lo = 0
    var hi = points.size - 1
    while (lo < hi) {
        val mid = (lo + hi + 1) / 2
        if (points[mid].atMs <= t) lo = mid else hi = mid - 1
    }
    return points[lo]
}

// Recorta el día a la excursión: desde el primer tramo con movimiento hasta el
// último, conservando todo lo intermedio (paradas y permanencias). Si no hay
// ningún tramo con movimiento, se usa el día completo.
private fun excursionPath(points: List<TrackPoint>): List<TrackPoint> {
    if (points.size < 2) return emptyList()
    val runs = TrackModes.runs(points).filter { it.points.size >= 2 }
    if (runs.isEmpty()) return points
    val startMs = runs.first().points.first().atMs
    val endMs = runs.last().points.last().atMs
    val trimmed = points.filter { it.atMs in startMs..endMs }
    return if (trimmed.size >= 2) trimmed else points
}

private fun hhmm(ms: Long): String {
    val t = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalTime()
    return String.format(Locale.US, "%02d:%02d", t.hour, t.minute)
}

// Pin gris con el punto rojo en la punta: el rojo marca la posición exacta,
// no el centro del globo del ícono. Instancia propia para no teñir otros pines.
private fun mePin(mv: org.osmdroid.views.MapView): android.graphics.drawable.Drawable? {
    val ctx = mv.context
    val density = ctx.resources.displayMetrics.density
    val pin = ContextCompat.getDrawable(ctx, org.osmdroid.library.R.drawable.marker_default)?.mutate() ?: return null
    pin.setTint(0xFF9E9E9E.toInt())
    val dot = (10 * density).toInt()
    val dotDrawable = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(0xFFE53935.toInt())
        setStroke((2 * density).toInt(), 0xFFFFFFFF.toInt())
    }
    val layer = LayerDrawable(arrayOf(pin, dotDrawable))
    layer.setLayerInset(1, (pin.intrinsicWidth - dot) / 2, pin.intrinsicHeight - dot, (pin.intrinsicWidth - dot) / 2, 0)
    return layer
}
