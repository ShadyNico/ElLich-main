#!/usr/bin/env python3
"""
Agente de inventario MÍNIMO, sin dependencias (solo biblioteca estándar de Python 3).
Pensado para Linux (p. ej. Kali): no requiere pip, psutil ni requests, ni wine.

Recolecta datos técnicos del equipo (hostname, IP, % CPU, % RAM) y los ENVÍA a la API
de ElLich. No guarda nada en disco. La interfaz lee desde el servidor.

Uso:
    export AUDIT_AGENT_PASSWORD="tu-credencial-agent"
    python3 agente_simple.py http://<IP-DEL-SERVIDOR>:8080/api/agentes/inventario --once

    # Sin --once: envía cada 300 s (o SERVER_INTERVAL segundos).
"""
import base64
import os
import socket
import sys
import time
import urllib.request
import urllib.parse
import urllib.error


def cpu_percent(intervalo=0.5):
    """% de uso de CPU leyendo /proc/stat dos veces (Linux)."""
    try:
        def leer():
            # La primera línea de /proc/stat trae los tiempos acumulados de CPU.
            with open("/proc/stat") as f:
                partes = f.readline().split()[1:]   # descarta la palabra "cpu"
            nums = list(map(int, partes))
            idle = nums[3] + (nums[4] if len(nums) > 4 else 0)  # idle + iowait
            return sum(nums), idle                  # (tiempo total, tiempo ocioso)
        t1, i1 = leer()                             # primera muestra
        time.sleep(intervalo)                       # espera un instante
        t2, i2 = leer()                             # segunda muestra
        dt, di = t2 - t1, i2 - i1                    # diferencia total y ociosa
        # % uso = (tiempo no ocioso / tiempo total) en el intervalo
        return round(100.0 * (dt - di) / dt, 1) if dt > 0 else 0.0
    except Exception:
        return ""                                   # a prueba de fallos


def ram_percent():
    """% de RAM usada leyendo /proc/meminfo (Linux)."""
    try:
        info = {}
        with open("/proc/meminfo") as f:
            for linea in f:
                k, v = linea.split(":")
                info[k.strip()] = int(v.strip().split()[0])
        total = info.get("MemTotal", 0)
        disp = info.get("MemAvailable", info.get("MemFree", 0))
        return round(100.0 * (total - disp) / total, 1) if total else ""
    except Exception:
        return ""


def ip_local(server_url):
    """IP de salida hacia el servidor (evita 127.0.1.1)."""
    try:
        host = urllib.parse.urlparse(server_url).hostname or "8.8.8.8"
        s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        s.connect((host, 80))
        ip = s.getsockname()[0]
        s.close()
        return ip
    except Exception:
        try:
            return socket.gethostbyname(socket.gethostname())
        except Exception:
            return ""


def enviar(server_url, usuario, password):
    datos = {
        "hostname": socket.gethostname(),
        "ip": ip_local(server_url),
        "cpu": str(cpu_percent()),
        "ram": str(ram_percent()),
    }
    cuerpo = urllib.parse.urlencode(datos).encode("utf-8")              # cuerpo form-urlencoded
    cred = base64.b64encode(f"{usuario}:{password}".encode()).decode() # HTTP Basic = base64(user:pass)
    req = urllib.request.Request(server_url, data=cuerpo, method="POST")
    req.add_header("Authorization", "Basic " + cred)                   # cabecera de autenticación
    req.add_header("Content-Type", "application/x-www-form-urlencoded") # tipo del cuerpo
    try:
        with urllib.request.urlopen(req, timeout=10) as resp:
            print(f"Inventario enviado ({datos['hostname']}). Estado HTTP {resp.status}.")
            return True
    except urllib.error.HTTPError as e:
        print(f"[HTTP {e.code}] El servidor rechazó la petición "
              f"({'credencial' if e.code in (401, 403) else 'error'}).")
    except urllib.error.URLError as e:
        print(f"[CONEXIÓN] No se pudo alcanzar {server_url}: {e.reason}")
    except Exception as e:
        print(f"[ERROR] {e}")
    return False


def main():
    # Destino grabado (IP del SERVIDOR; la del equipo destino se detecta sola).
    # La credencial NO se graba: se toma de la variable de entorno AUDIT_AGENT_PASSWORD.
    SERVER_POR_DEFECTO = "http://192.168.57.118:8080/api/agentes/inventario"

    args = [a for a in sys.argv[1:] if a != "--once"]
    once = "--once" in sys.argv
    server_url = args[0] if args else os.environ.get("SERVER_URL", SERVER_POR_DEFECTO)
    usuario = os.environ.get("AGENT_USER", "agent")
    password = os.environ.get("AUDIT_AGENT_PASSWORD", "")
    if not password:
        print("Falta AUDIT_AGENT_PASSWORD (la misma credencial del servidor).")
        sys.exit(1)

    print(f"Agente mínimo. Destino: {server_url}")
    if not server_url.lower().startswith("https://"):
        print("Aviso: sin HTTPS, los datos viajan sin cifrar (ok para pruebas locales).")

    if once:
        enviar(server_url, usuario, password)
        return
    intervalo = int(os.environ.get("SERVER_INTERVAL", "300"))
    try:
        while True:
            enviar(server_url, usuario, password)
            time.sleep(intervalo)
    except KeyboardInterrupt:
        print("Agente detenido.")


if __name__ == "__main__":
    main()
