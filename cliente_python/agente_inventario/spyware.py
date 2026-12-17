"""
Agente de inventario transparente para ElLich.

Recolecta SOLO datos técnicos del equipo (hostname, IP, % de CPU y % de RAM) y los
TRANSMITE a un servidor central autenticado. No almacena nada localmente (no usa SQLite
ni escribe archivos de datos) y no recolecta información personal, teclas ni pantallas.

Diseñado para uso autorizado: se despliega por los canales oficiales de administración,
el proceso es visible y las personas usuarias están informadas. La interfaz web de ElLich
lee los datos desde el servidor; no es necesario ejecutar nada en cada equipo para consultar.

Configuración: config.json junto a este archivo (ver config.json de ejemplo).
Credencial: se toma de la variable de entorno AUDIT_AGENT_PASSWORD (nunca del código).

Uso:
    python spyware.py            # modo servicio: envía cada interval_seconds
    python spyware.py --once     # envía una sola vez y termina
"""
import argparse
import json
import logging
import os
import socket
import sys
import time
from pathlib import Path

import psutil
import requests

logging.basicConfig(level=logging.INFO, format="%(asctime)s - %(levelname)s - %(message)s")
logger = logging.getLogger("InventarioAgente")

# Destino grabado para el .exe autocontenido (sin config.json en el equipo destino).
# La credencial NO se graba en el código: se toma de la variable de entorno AUDIT_AGENT_PASSWORD.
CONFIG_POR_DEFECTO = {
    "server_url": "https://outlook-hamster-jokester.ngrok-free.dev/api/agentes/inventario",
    "interval_seconds": 300,
    "timeout_seconds": 10,
    "tls_verify": True,
    "agent_user": "agent",
    "description": "",
    "max_reintentos": 3,
}


def _ruta_config_por_defecto():
    """config.json junto al ejecutable si está empaquetado (PyInstaller), o junto al script."""
    if getattr(sys, "frozen", False):
        return Path(sys.executable).with_name("config.json")
    return Path(__file__).with_name("config.json")


def cargar_config():
    """Carga config.json (variable SPYWARE_CONFIG, o junto al ejecutable/script)."""
    ruta = Path(os.environ.get("SPYWARE_CONFIG", _ruta_config_por_defecto()))
    config = dict(CONFIG_POR_DEFECTO)
    if ruta.is_file():
        try:
            config.update(json.loads(ruta.read_text(encoding="utf-8")))
        except (ValueError, OSError) as e:
            logger.warning("No se pudo leer %s (%s); se usan valores por defecto.", ruta, e)
    else:
        logger.info("No existe %s; se usan valores por defecto.", ruta)
    return config


def recolectar():
    """Recolecta métricas técnicas. A prueba de fallos: nunca crashea (p. ej. bajo wine)."""
    try:
        cpu = psutil.cpu_percent(interval=1)   # % de CPU medido durante 1 segundo
    except Exception:
        cpu = ""                               # si falla, se envía vacío (no rompe)
    try:
        ram = psutil.virtual_memory().percent  # % de RAM usada
    except Exception:
        ram = ""
    try:
        hostname = socket.gethostname()        # nombre del equipo
    except Exception:
        hostname = "desconocido"
    try:
        ip = socket.gethostbyname(hostname)    # IP asociada al hostname
    except Exception:
        ip = ""
    # Devuelve un diccionario listo para enviar como formulario (todo texto).
    return {"hostname": hostname, "ip": ip, "cpu": str(cpu), "ram": str(ram)}


def enviar(config, password):
    """Envía un inventario al servidor central. No escribe nada en disco."""
    datos = recolectar()                              # métricas a enviar
    if config.get("description"):                     # descripción opcional
        datos["descripcion"] = config["description"]

    reintentos = int(config.get("max_reintentos", 3)) # nº de intentos ante fallos de red
    espera = 2                                        # segundos de espera inicial (backoff)
    for intento in range(1, reintentos + 1):
        try:
            resp = requests.post(                     # POST form-urlencoded al servidor
                config["server_url"],                 # URL destino (del config)
                data=datos,                           # cuerpo del formulario
                auth=(config.get("agent_user", "agent"), password), # HTTP Basic (usuario+credencial)
                timeout=float(config.get("timeout_seconds", 10)),   # tope de espera
                verify=bool(config.get("tls_verify", True)),        # verificar certificado TLS
            )
            resp.raise_for_status()                   # lanza excepción si el estado es 4xx/5xx
            logger.info("Inventario enviado (%s). Estado HTTP %s.", datos["hostname"], resp.status_code)
            return True
        except requests.exceptions.SSLError:
            logger.error("[TLS] Falló la verificación del certificado. Revisa el servidor o tls_verify.")
            return False  # no reintentar un problema de confianza TLS
        except requests.exceptions.ConnectionError:
            logger.error("[CONEXIÓN] Servidor inalcanzable (intento %s/%s).", intento, reintentos)
        except requests.exceptions.Timeout:
            logger.error("[TIMEOUT] El servidor tardó demasiado (intento %s/%s).", intento, reintentos)
        except requests.exceptions.HTTPError as e:
            logger.error("[HTTP %s] %s", e.response.status_code if e.response else "?", e)
            if e.response is not None and e.response.status_code in (401, 403):
                return False  # credencial inválida: reintentar no ayuda
        if intento < reintentos:
            time.sleep(espera)
            espera *= 2  # backoff exponencial, todo en memoria
    return False


def main():
    # Lee los argumentos de línea de comandos (solo --once).
    parser = argparse.ArgumentParser(description="Agente de inventario transparente (sin almacenamiento local).")
    parser.add_argument("--once", action="store_true", help="Enviar una sola vez y terminar.")
    args = parser.parse_args()

    config = cargar_config()                                 # carga configuración (archivo o por defecto)
    password = os.environ.get("AUDIT_AGENT_PASSWORD", "")    # credencial desde variable de entorno
    if not password:                                         # sin credencial no se puede autenticar
        logger.error("Configura AUDIT_AGENT_PASSWORD (la misma credencial AGENT del servidor).")
        sys.exit(1)

    if not str(config.get("server_url", "")).lower().startswith("https://"):
        logger.warning("server_url no usa HTTPS: los datos viajarían sin cifrar. Usa TLS en producción.")

    logger.info("Agente de inventario iniciado. Destino: %s", config["server_url"])
    if args.once:                                            # modo "una vez": envía y termina
        enviar(config, password)
        return

    # Modo servicio: envía en bucle cada 'interval_seconds' hasta Ctrl+C.
    intervalo = int(config.get("interval_seconds", 300))
    try:
        while True:
            enviar(config, password)
            time.sleep(intervalo)
    except KeyboardInterrupt:                                # Ctrl+C: salida limpia
        logger.info("Agente detenido por el usuario.")


if __name__ == "__main__":
    main()
