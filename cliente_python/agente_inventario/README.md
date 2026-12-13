# Agente de inventario transparente

Agente ligero que recolecta **solo datos técnicos** del equipo (hostname, IP, % de CPU y
% de RAM) y los **transmite** a la base central de ElLich mediante un endpoint autenticado.
**No almacena datos localmente** (no usa SQLite ni escribe archivos de datos) y **no recolecta
información personal, teclas ni pantallas**. La interfaz web de ElLich lee los datos desde el
servidor; no hay que ejecutar nada en cada equipo para consultarlos.

Está pensado para **uso autorizado y transparente**: se despliega por los canales oficiales de
administración (GPO, Intune, SCCM…), el proceso es visible y las personas usuarias están informadas.

Forma parte del repositorio ElLich (`cliente_python/agente_inventario/`). El servidor y la
interfaz de auditoría están en la raíz del repositorio; ver `../../docs/LIVE_AUDIT.md`.

## Requisitos

```powershell
pip install -r requirements.txt
```

## Configuración

Edita `config.json` (junto al script) o define la ruta con la variable `SPYWARE_CONFIG`:

| Clave | Descripción |
| --- | --- |
| `server_url` | Endpoint de ingesta de ElLich. Usa **HTTPS** en producción. |
| `interval_seconds` | Intervalo de envío en modo servicio. |
| `timeout_seconds` | Tiempo máximo de espera por petición. |
| `tls_verify` | `true` verifica el certificado TLS del servidor (recomendado). |
| `agent_user` | Usuario de máquina (rol AGENT en ElLich). |
| `description` | Texto opcional incluido en cada envío. |
| `max_reintentos` | Reintentos en memoria ante errores de red. |

La **credencial** no se guarda en el código ni en `config.json`: se toma de la variable de
entorno `AUDIT_AGENT_PASSWORD`, que debe coincidir con la del servidor ElLich.

```powershell
$env:AUDIT_AGENT_PASSWORD="la-misma-credencial-agent-del-servidor"
```

## Ejecución

```powershell
python spyware.py --once   # envía una vez y termina (útil para probar)
```

```powershell
python spyware.py          # modo servicio: envía cada interval_seconds
```

Para despliegue, ejecútalo como servicio de Windows (p. ej. NSSM o `sc.exe`) o como tarea del
Programador de tareas; en Linux, con un servicio y temporizador de `systemd`.

## Seguridad y gobernanza

- **TLS**: usa `https://` y `tls_verify: true`. El agente avisa si la URL no es HTTPS. Para activar HTTPS en el servidor y generar un certificado local, ver `../../docs/LIVE_AUDIT.md` (sección «API por HTTPS»). Con certificado autofirmado en pruebas locales, pon `"tls_verify": false`.
- **Autenticación**: HTTP Basic con el usuario `agent` (rol AGENT) sobre la cadena de seguridad
  de máquina de ElLich (sin sesión de navegador ni CSRF). Para mayor robustez, migrar a un
  **token por equipo** o **mTLS** (ver `../../docs/LIVE_AUDIT.md`).
- **Permisos mínimos** en el servidor: el rol AGENT solo puede ingerir; la lectura/administración
  es de los roles USER/ADMIN en la interfaz web.
- **Sin estado local**: nada se guarda en el equipo; el servidor asigna la marca de tiempo.
- **Retención y registros**: se gestionan en el servidor según la política de la organización.
