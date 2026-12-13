# Auditoría de inventario de ElLich

ElLich es un monolito Spring Boot 3.4.3 (Java 21, MVC + Thymeleaf + JPA sobre PostgreSQL) cuyas **interfaces web sirven únicamente para auditar el inventario** de equipos recolectado por el agente (`cliente_python/agente_inventario`). El agente transmite datos técnicos a una API autenticada; el servidor los guarda en PostgreSQL y la interfaz los muestra en modo solo lectura.

> Nota: las pantallas anteriores de captura web en vivo (keylog/DOM) y de gestión de agentes se eliminaron. El sistema queda centrado en el inventario.

## Flujo

```
Agente (equipo destino)  --HTTP(S) + Basic (rol AGENT)-->  API ElLich  -->  PostgreSQL  -->  Interfaz web (solo lectura)
```

El agente recolecta `hostname`, IP, % CPU y % RAM, y los envía; no guarda nada localmente ni toca la base de datos. El servidor asigna la marca de tiempo y persiste. La interfaz solo lee de PostgreSQL; nunca se conecta a los equipos.

## Rutas

| Método y ruta | Rol | Uso |
| --- | --- | --- |
| GET `/` y `/agentes` | USER/ADMIN | Redirigen al tablero. |
| GET `/admin/dashboard` | ADMIN | Tablero (resumen, gráficos, dispositivos, alertas, logs), filtro `?rango=DIA\|SEMANA\|MES\|TODO`. |
| GET `/admin/inventario` | ADMIN | Tabla del inventario importado. |
| POST `/admin/inventario/importar` | ADMIN (CSRF) | Importa un `inventario.db` (SQLite) legado, si existe. |
| GET `/admin/inventario/export.csv` | ADMIN | Descarga el inventario en CSV (RFC 4180). |
| POST `/api/agentes/inventario` | AGENT (Basic) | Ingesta en vivo del agente (form-urlencoded: `hostname`, `ip`, `cpu`, `ram`, `descripcion`). |

## Datos

Tabla **`inventario_importado`** (PostgreSQL): `id`, `source_id` (nulo en ingesta en vivo), `cpu`, `ram`, `hostname`, `ip`, `descripcion`, `captured_at`, `imported_at`. Hibernate la crea sola (`ddl-auto=update`).

## Seguridad

- **Cadena de máquina** (`/api/agentes/**`): HTTP Basic, rol `AGENT`, sin sesión ni CSRF. Configura `AUDIT_AGENT_PASSWORD` en servidor y agente.
- **Cadena de navegador**: login de formulario con CSRF; todo `/admin/**` requiere rol `ADMIN`. Sin `AUDIT_ADMIN_PASSWORD`, usa la clave local de `target/.local-admin-password` (usuario `admin`).
- El agente nunca lleva credenciales de base de datos.

## HTTPS (opcional)

El servidor soporta TLS por `server.ssl.*` (variables `SSL_ENABLED`, `SSL_KEYSTORE`, `SSL_KEYSTORE_PASSWORD`, `SSL_ALIAS`), desactivado por defecto. Genera un keystore PKCS12 local con `keytool` (`CN=localhost`, SAN `localhost`/`127.0.0.1`) y arranca con `SSL_ENABLED=true`, `AUDIT_ORIGIN=https://...` y `COOKIE_SECURE=true`.

## Ejecución

PostgreSQL en marcha (base `auditoria_db`), luego:

~~~powershell
$env:AUDIT_ADMIN_PASSWORD="clave-admin-larga"
$env:AUDIT_AGENT_PASSWORD="clave-agent-larga"
mvn spring-boot:run
~~~

Inicia sesión como `admin` en `http://localhost:8080` (redirige al tablero). Ejecuta el agente (`cliente_python/agente_inventario`) con la misma `AUDIT_AGENT_PASSWORD` para ver registros en vivo.

## Pruebas

~~~powershell
mvn test
~~~

Cubren el servicio de importación desde SQLite (incluida la ingesta en vivo y la deduplicación por `source_id`) y el cálculo del resumen del tablero (contadores, promedios, alertas por umbral y filtro de tiempo), usando H2.
