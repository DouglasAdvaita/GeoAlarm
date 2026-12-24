# GeoAlarm Rastreo - servidor minimo (solo biblioteca estandar de Python).
# Variables de entorno: WEB_PASSWORD (contrasena de la pagina), DEVICE_TOKEN
# (clave con la que GeoAlarm consulta y manda puntos), PORT (lo pone Render).
import base64
import hashlib
import hmac
import json
import os
import secrets
import sqlite3
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlparse

BASE = os.path.dirname(os.path.abspath(__file__))
DB_PATH = os.path.join(BASE, "rastreo.db")
WEB_PASSWORD = os.environ.get("WEB_PASSWORD", "")
WEB_USER = os.environ.get("WEB_USER", "")
DEVICE_TOKEN = os.environ.get("DEVICE_TOKEN", "")
PORT = int(os.environ.get("PORT", "8788"))
DURACION_BUSQUEDA_MS = 30 * 60 * 1000
DURACION_SONIDO_MS = 5 * 60 * 1000


def ahora_ms():
    return int(time.time() * 1000)


def db():
    conn = sqlite3.connect(DB_PATH)
    conn.row_factory = sqlite3.Row
    conn.execute(
        "CREATE TABLE IF NOT EXISTS puntos ("
        "id INTEGER PRIMARY KEY, recibido_ms INTEGER, lat REAL, lng REAL, "
        "precision_m REAL, velocidad REAL, bateria INTEGER)"
    )
    conn.execute(
        "CREATE TABLE IF NOT EXISTS estado (clave TEXT PRIMARY KEY, valor TEXT)"
    )
    conn.execute(
        "CREATE TABLE IF NOT EXISTS credenciales ("
        "id INTEGER PRIMARY KEY CHECK(id=1), usuario TEXT, clave_hash TEXT, salt TEXT)"
    )
    conn.execute(
        "CREATE TABLE IF NOT EXISTS cuentas ("
        "usuario TEXT PRIMARY KEY, clave_hash TEXT, salt TEXT)"
    )
    columnas = [r[1] for r in conn.execute("PRAGMA table_info(puntos)")]
    if "usuario" not in columnas:
        conn.execute("ALTER TABLE puntos ADD COLUMN usuario TEXT DEFAULT ''")
    return conn


def get_estado(conn, clave):
    row = conn.execute(
        "SELECT valor FROM estado WHERE clave=?", (clave,)
    ).fetchone()
    return row["valor"] if row else "0"


def set_estado(conn, clave, valor):
    conn.execute(
        "INSERT INTO estado(clave,valor) VALUES(?,?) "
        "ON CONFLICT(clave) DO UPDATE SET valor=excluded.valor",
        (clave, str(valor)),
    )
    conn.commit()


def credenciales_validas(usuario, clave):
    # Cada celular tiene su cuenta (tabla cuentas). Compatibilidad: la cuenta unica
    # vieja (tabla credenciales) y las del entorno siguen funcionando.
    conn = db()
    row = conn.execute(
        "SELECT clave_hash, salt FROM cuentas WHERE usuario=?", (usuario,)
    ).fetchone()
    if not row:
        row = conn.execute(
            "SELECT clave_hash, salt FROM credenciales WHERE id=1 AND usuario=?",
            (usuario,),
        ).fetchone()
    conn.close()
    if row:
        calculado = hashlib.pbkdf2_hmac(
            "sha256", clave.encode(), bytes.fromhex(row["salt"]), 100000
        ).hex()
        return hmac.compare_digest(calculado, row["clave_hash"])
    clave_ok = bool(WEB_PASSWORD) and hmac.compare_digest(clave, WEB_PASSWORD)
    usuario_ok = (not WEB_USER) or hmac.compare_digest(usuario, WEB_USER)
    return clave_ok and usuario_ok


def get_estado_user(conn, base, usuario):
    if usuario:
        row = conn.execute(
            "SELECT valor FROM estado WHERE clave=?", (base + "|" + usuario,)
        ).fetchone()
        if row:
            return int(row["valor"] or 0)
        # Sin clave propia: solo la cuenta principal hereda las claves viejas
        if usuario == WEB_USER or usuario == usuario_actual():
            return int(get_estado(conn, base) or 0)
        return 0
    return int(get_estado(conn, base) or 0)


def set_estado_user(conn, base, usuario, valor):
    if usuario:
        set_estado(conn, base + "|" + usuario, valor)
        # La cuenta principal tambien escribe las claves viejas (compatibilidad)
        if usuario == WEB_USER or usuario == usuario_actual():
            set_estado(conn, base, valor)
    else:
        set_estado(conn, base, valor)


def guardar_credenciales(usuario, clave):
    salt = secrets.token_hex(16)
    clave_hash = hashlib.pbkdf2_hmac(
        "sha256", clave.encode(), bytes.fromhex(salt), 100000
    ).hex()
    conn = db()
    conn.execute(
        "INSERT INTO cuentas(usuario,clave_hash,salt) VALUES(?,?,?) "
        "ON CONFLICT(usuario) DO UPDATE SET clave_hash=excluded.clave_hash, "
        "salt=excluded.salt",
        (usuario, clave_hash, salt),
    )
    conn.commit()
    conn.close()


def usuario_actual():
    conn = db()
    row = conn.execute(
        "SELECT usuario FROM credenciales WHERE id=1"
    ).fetchone()
    conn.close()
    return row["usuario"] if row else WEB_USER


def firma(payload):
    return hmac.new(
        WEB_PASSWORD.encode(), payload.encode(), hashlib.sha256
    ).hexdigest()


def cookie_nueva(usuario):
    payload = "%s:%d" % (usuario, ahora_ms() + 7 * 24 * 3600 * 1000)
    token = base64.urlsafe_b64encode(payload.encode()).decode()
    return token + "." + firma(payload)


def cookie_valida(headers):
    # Devuelve el usuario de la sesion, o None si no hay sesion valida.
    if not WEB_PASSWORD:
        return None
    cruda = headers.get("Cookie", "")
    for parte in cruda.split(";"):
        parte = parte.strip()
        if parte.startswith("rastreo="):
            token = parte[len("rastreo="):]
            if "." not in token:
                return None
            b64, sig = token.rsplit(".", 1)
            try:
                payload = base64.urlsafe_b64decode(b64.encode()).decode()
            except Exception:
                return None
            if not hmac.compare_digest(sig, firma(payload)):
                return None
            try:
                usuario, vence = payload.rsplit(":", 1)
                if int(vence) > ahora_ms():
                    return usuario
            except Exception:
                return None
    return None


def dispositivo_ok(headers):
    if not DEVICE_TOKEN:
        return False
    token = headers.get("X-Device-Token", "")
    return hmac.compare_digest(token, DEVICE_TOKEN)


PAGINA = r"""<!doctype html>
<html lang="es">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>GeoAlarm - Donde esta el celular</title>
<link rel="stylesheet" href="https://unpkg.com/leaflet@1.9.4/dist/leaflet.css">
<style>
 body{font-family:system-ui,sans-serif;margin:0;background:#111;color:#eee}
 header{padding:12px 16px;background:#1c1c1c}
 h1{font-size:20px;margin:0 0 8px}
 #mapa{height:55vh}
 button{background:#2e7d32;color:#fff;border:0;border-radius:10px;
   padding:14px 18px;font-size:17px;margin:6px 6px 6px 0}
 button.sec{background:#555}
 input{padding:12px;font-size:17px;border-radius:8px;border:1px solid #555;
   background:#222;color:#fff;width:220px}
 #info{padding:12px 16px;font-size:16px;line-height:1.5}
 .tarjeta{background:#1c1c1c;padding:16px;margin:16px;border-radius:12px}
 a{color:#8bc34a}
</style>
</head>
<body>
<header><h1>GeoAlarm - ubicar celular</h1>
<div id="zonaBotones" style="display:none">
 <button id="btnBuscar">Buscar ahora (30 min)</button>
 <button id="btnSonar">Que suene cada segundo</button>
 <button id="btnDetener" class="sec">Detener busqueda</button>
</div></header>
<div id="login" class="tarjeta">
 <p>Usuario:</p>
 <input type="email" id="usuario" autocomplete="username" placeholder="tu correo">
 <p>Contrasena:</p>
 <input type="password" id="clave" autocomplete="current-password">
 <button id="btnEntrar">Entrar</button>
 <p id="errorLogin" style="color:#e57373"></p>
</div>
<div id="contenido" style="display:none">
 <div id="mapa"></div>
 <div id="info">Cargando...</div>
</div>
<script src="https://unpkg.com/leaflet@1.9.4/dist/leaflet.js"></script>
<script>
let mapa=null, marcador=null, linea=null;
function hora(ms){ return ms ? new Date(ms).toLocaleString() : "-"; }
function ritmo(ms){
 if(!ms) return "-";
 let s=Math.max(0,Math.round((Date.now()-ms)/1000));
 if(s<60) return "hace "+s+" seg";
 let m=Math.round(s/60);
 if(m<60) return "hace "+m+" min";
 let h=Math.round(m/60);
 if(h<48) return "hace "+h+" h";
 return "hace "+Math.round(h/24)+" dias";
}
async function cargar(){
 let r=await fetch("/api/datos");
 if(r.status===401){ document.getElementById("login").style.display="block"; return; }
 document.getElementById("login").style.display="none";
 document.getElementById("contenido").style.display="block";
 document.getElementById("zonaBotones").style.display="block";
 let d=await r.json();
 if(!mapa){
   mapa=L.map("mapa").setView([-34.9,-56.2],13);
   L.tileLayer("https://tile.openstreetmap.org/{z}/{x}/{y}.png",
     {maxZoom:19,attribution:"OpenStreetMap"}).addTo(mapa);
   marcador=L.marker([0,0]).addTo(mapa);
   linea=L.polyline([],{color:"#2e7d32",weight:4}).addTo(mapa);
 }
 let pts=d.puntos||[];
 if(pts.length){
   let u=pts[pts.length-1];
   marcador.setLatLng([u.lat,u.lng]);
   linea.setLatLngs(pts.map(p=>[p.lat,p.lng]));
   let buscando=d.ping_hasta>Date.now();
   document.getElementById("info").innerHTML=
     "<b>Ultima ubicacion:</b> "+hora(u.recibido_ms)+" ("+ritmo(u.recibido_ms)+")<br>"+
     "Lat "+u.lat.toFixed(6)+", Lon "+u.lng.toFixed(6)+
     " - precision "+Math.round(u.precision_m||0)+" m<br>"+
     (u.bateria!=null ? "Bateria: "+u.bateria+"%<br>" : "")+
     (buscando ? "<b>Busqueda activa hasta "+hora(d.ping_hasta)+
        "</b> - el celular manda la ubicacion cada minuto.<br>"
       : "Sin busqueda activa: toca Buscar ahora y en un minuto el celular empieza a mandar su ubicacion.<br>")+
     "El celular se conecto por ultima vez "+ritmo(d.ultimo_contacto)+" ("+hora(d.ultimo_contacto)+").<br>"+
     "Puntos en esta lista: "+pts.length;
   mapa.setView([u.lat,u.lng],Math.max(mapa.getZoom(),16));
 } else {
   document.getElementById("info").textContent=
     "Todavia no hay ubicaciones. Toca Buscar ahora y espera un minuto.";
 }
}
document.getElementById("btnEntrar").onclick=async()=>{
 let usuario=document.getElementById("usuario").value;
 let clave=document.getElementById("clave").value;
 let r=await fetch("/api/login",{method:"POST",headers:{"Content-Type":"application/json"},
   body:JSON.stringify({user:usuario,password:clave})});
 if(r.ok){ cargar(); }
 else document.getElementById("errorLogin").textContent="Contrasena incorrecta.";
};
document.getElementById("btnBuscar").onclick=async()=>{
 await fetch("/api/buscar",{method:"POST"}); cargar();
};
document.getElementById("btnSonar").onclick=async()=>{
 await fetch("/api/sonar",{method:"POST"}); cargar();
};
document.getElementById("btnDetener").onclick=async()=>{
 await fetch("/api/detener",{method:"POST"}); cargar();
};
cargar();
setInterval(cargar,15000);
</script>
</body>
</html>
"""


class Manejador(BaseHTTPRequestHandler):
    def log_message(self, fmt, *args):
        pass

    def responder(self, codigo, cuerpo, tipo="application/json", extra=None):
        if isinstance(cuerpo, (dict, list)):
            cuerpo = json.dumps(cuerpo)
        datos = cuerpo.encode() if isinstance(cuerpo, str) else cuerpo
        self.send_response(codigo)
        self.send_header("Content-Type", tipo)
        self.send_header("Content-Length", str(len(datos)))
        if extra:
            for k, v in extra:
                self.send_header(k, v)
        self.end_headers()
        self.wfile.write(datos)

    def leer_json(self):
        largo = int(self.headers.get("Content-Length", "0") or 0)
        if largo <= 0:
            return {}
        try:
            return json.loads(self.rfile.read(largo).decode())
        except Exception:
            return {}

    def do_GET(self):
        ruta = urlparse(self.path).path
        if ruta == "/":
            self.responder(200, PAGINA, "text/html; charset=utf-8")
            return
        if ruta == "/api/salud":
            self.responder(200, {"ok": True})
            return
        if ruta == "/api/estado":
            if not dispositivo_ok(self.headers):
                self.responder(401, {"error": "token"})
                return
            usuario_dev = self.headers.get("X-User", "")
            conn = db()
            set_estado_user(conn, "ultimo_contacto", usuario_dev, ahora_ms())
            hasta = get_estado_user(conn, "ping_hasta", usuario_dev)
            sonar_hasta = get_estado_user(conn, "sonar_hasta", usuario_dev)
            conn.close()
            self.responder(200, {"ping": ahora_ms() < hasta, "hasta": hasta,
                                  "sonar": ahora_ms() < sonar_hasta,
                                  "sonar_hasta": sonar_hasta})
            return
        if ruta == "/api/credenciales":
            if not dispositivo_ok(self.headers):
                self.responder(401, {"error": "token"})
                return
            self.responder(200, {"user": usuario_actual()})
            return
        if ruta == "/api/datos":
            usuario_web = cookie_valida(self.headers)
            if not usuario_web:
                self.responder(401, {"error": "login"})
                return
            conn = db()
            hasta = get_estado_user(conn, "ping_hasta", usuario_web)
            sonar_hasta = get_estado_user(conn, "sonar_hasta", usuario_web)
            contacto = get_estado_user(conn, "ultimo_contacto", usuario_web)
            filas = conn.execute(
                "SELECT recibido_ms,lat,lng,precision_m,velocidad,bateria "
                "FROM puntos WHERE usuario=? OR usuario='' OR usuario IS NULL "
                "ORDER BY recibido_ms DESC LIMIT 500",
                (usuario_web,),
            ).fetchall()
            conn.close()
            puntos = [dict(f) for f in reversed(filas)]
            self.responder(200, {
                "ping_hasta": hasta,
                "sonar_hasta": sonar_hasta,
                "ultimo_contacto": contacto,
                "puntos": puntos,
            })
            return
        self.responder(404, {"error": "no esta"})

    def do_POST(self):
        ruta = urlparse(self.path).path
        if ruta == "/api/login":
            datos = self.leer_json()
            clave = str(datos.get("password", ""))
            usuario = str(datos.get("user", ""))
            if credenciales_validas(usuario, clave):
                cookie = "rastreo=%s; Path=/; HttpOnly; Max-Age=604800; SameSite=Lax" % cookie_nueva(usuario)
                self.responder(200, {"ok": True}, extra=[("Set-Cookie", cookie)])
            else:
                time.sleep(1)
                self.responder(401, {"error": "clave"})
            return
        if ruta == "/api/buscar":
            usuario_web = cookie_valida(self.headers)
            if not usuario_web:
                self.responder(401, {"error": "login"})
                return
            conn = db()
            hasta = ahora_ms() + DURACION_BUSQUEDA_MS
            set_estado_user(conn, "ping_hasta", usuario_web, hasta)
            conn.close()
            self.responder(200, {"ok": True, "hasta": hasta})
            return
        if ruta == "/api/sonar":
            usuario_web = cookie_valida(self.headers)
            if not usuario_web:
                self.responder(401, {"error": "login"})
                return
            conn = db()
            ahora = ahora_ms()
            set_estado_user(conn, "sonar_hasta", usuario_web, ahora + DURACION_SONIDO_MS)
            # Al sonar tambien se activa la busqueda de ubicacion por 30 min
            set_estado_user(conn, "ping_hasta", usuario_web, ahora + DURACION_BUSQUEDA_MS)
            conn.close()
            self.responder(200, {"ok": True})
            return
        if ruta == "/api/detener":
            usuario_web = cookie_valida(self.headers)
            if not usuario_web:
                self.responder(401, {"error": "login"})
                return
            conn = db()
            set_estado_user(conn, "ping_hasta", usuario_web, 0)
            set_estado_user(conn, "sonar_hasta", usuario_web, 0)
            conn.close()
            self.responder(200, {"ok": True})
            return
        if ruta == "/api/credenciales":
            if not dispositivo_ok(self.headers):
                self.responder(401, {"error": "token"})
                return
            datos = self.leer_json()
            usuario = str(datos.get("user", "")).strip()
            clave = str(datos.get("password", ""))
            if not usuario or len(clave) < 4:
                self.responder(400, {"error": "usuario/clave"})
                return
            guardar_credenciales(usuario, clave)
            self.responder(200, {"ok": True, "user": usuario})
            return
        if ruta == "/api/punto":
            if not dispositivo_ok(self.headers):
                self.responder(401, {"error": "token"})
                return
            datos = self.leer_json()
            try:
                lat = float(datos["lat"]); lng = float(datos["lng"])
            except Exception:
                self.responder(400, {"error": "lat/lng"})
                return
            usuario_punto = str(datos.get("user", "")).strip()
            conn = db()
            conn.execute(
                "INSERT INTO puntos(recibido_ms,lat,lng,precision_m,velocidad,bateria,usuario) "
                "VALUES(?,?,?,?,?,?,?)",
                (
                    ahora_ms(), lat, lng,
                    float(datos.get("precision_m") or 0),
                    float(datos.get("velocidad") or 0),
                    datos.get("bateria"),
                    usuario_punto,
                ),
            )
            conn.commit()
            set_estado_user(conn, "ultimo_contacto", usuario_punto, ahora_ms())
            conn.close()
            self.responder(200, {"ok": True})
            return
        self.responder(404, {"error": "no esta"})


if __name__ == "__main__":
    db().close()
    print("GeoAlarm Rastreo en puerto", PORT, flush=True)
    ThreadingHTTPServer(("0.0.0.0", PORT), Manejador).serve_forever()
