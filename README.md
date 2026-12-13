# Sistema de auditoría de inventario de endpoints (ElLich)

Monolito **Spring Boot 3.4.3** (Java 21, MVC + Thymeleaf + JPA sobre **PostgreSQL**) cuyas interfaces web sirven **únicamente para auditar el inventario** de equipos. Un **agente** ligero, instalado en cada equipo, recolecta datos técnicos y los **transmite** a una API autenticada; el servidor los guarda en PostgreSQL y la interfaz los muestra en modo solo lectura.

Diseñado para **uso autorizado y transparente**: el agente es visible, se despliega por los canales oficiales de administración, recoge solo datos técnicos (hostname, IP, % CPU, % RAM) y nunca guarda nada en el equipo ni toca la base de datos.

## Arquitectura y flujo

```
Agente (equipo destino)  --HTTP(S) + Basic (rol AGENT)-->  API ElLich  -->  PostgreSQL  -->  Interfaz web (solo lectura)
```

1. El **agente** recolecta métricas técnicas en memoria y las envía con `POST /api/agentes/inventario` (autenticación HTTP Basic, rol `AGENT`).
2. La **API** autentica, valida y persiste en PostgreSQL; el servidor asigna la marca de tiempo.
3. La **interfaz web** (rol ADMIN) solo lee de PostgreSQL; nunca se conecta a los equipos.

Diagrama: [`docs/arquitectura.svg`](docs/arquitectura.svg).

## Estructura del repositorio

```text
ElLich-main/
├── src/main/java/org/example/
│   ├── Main.java                              # Arranque Spring Boot
│   ├── audit/AuditSecurityConfig.java         # Seguridad: login, roles ADMIN/AGENT, API de máquinas
│   ├── controller/InventarioController.java   # Inicio, inventario, tablero, ingesta del agente, export CSV
│   ├── service/InventarioImportService.java   # Ingesta en vivo + importación legada de inventario.db (SQLite)
│   ├── service/DashboardService.java          # Resumen, series, alertas y filtro de tiempo del tablero
│   ├── entity/InventarioEquipo.java           # Fila de inventario (tabla inventario_importado)
│   └── repository/InventarioEquipoRepository.java
├── src/main/resources/
│   ├── application.properties                 # PostgreSQL, TLS opcional, umbrales de alerta
│   ├── templates/{dashboard,inventario}.html  # Interfaz de auditoría (solo lectura)
│   └── static/{css/ios-dashboard.css, js/dashboard-ios.js}
├── cliente_python/agente_inventario/          # Agente (transmite sin estado local)
│   ├── spyware.py                             #   agente principal (psutil + requests)
│   ├── agente_simple.py                       #   agente mínimo sin dependencias (Linux)
│   ├── config.json, requirements.txt, Spyware.spec, README.md
├── docs/{LIVE_AUDIT.md, arquitectura.svg}
├── datos/                                     # (opcional, ignorado) inventario.db legado a importar
├── pom.xml
└── iniciar-ellich.cmd                         # Lanzador local (Windows)
```

## Interfaces (solo auditoría del inventario)

| Ruta | Rol | Uso |
| --- | --- | --- |
| `/` y `/agentes` | USER/ADMIN | Redirigen al tablero. |
| `/admin/dashboard` | ADMIN | Tablero (resumen, gráficos, dispositivos, alertas, logs). Filtro `?rango=DIA\|SEMANA\|MES\|TODO`. |
| `/admin/inventario` | ADMIN | Tabla del inventario importado. |
| `/admin/inventario/export.csv` | ADMIN | Descarga el inventario en CSV. |
| `/api/agentes/inventario` | AGENT | Ingesta en vivo del agente (form-urlencoded). |

## Ejecución

1. PostgreSQL en marcha con la base `auditoria_db` (configurable con `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USER`, `DB_PASSWORD`).
2. Arranca el servidor:

   ```powershell
   $env:AUDIT_ADMIN_PASSWORD="clave-admin-larga"
   $env:AUDIT_AGENT_PASSWORD="clave-agent-larga"
   mvn spring-boot:run
   ```

   En Windows también puedes usar `.\iniciar-ellich.cmd`. Inicia sesión como `admin` en `http://localhost:8080` (redirige al tablero). Sin `AUDIT_ADMIN_PASSWORD`, usa la clave local de `target/.local-admin-password`.

3. Ejecuta el agente en un equipo con la misma `AUDIT_AGENT_PASSWORD` (ver [`cliente_python/agente_inventario/README.md`](cliente_python/agente_inventario/README.md)); sus datos aparecen en el tablero y en `/admin/inventario`.

Detalles de seguridad, HTTPS opcional y datos: [`docs/LIVE_AUDIT.md`](docs/LIVE_AUDIT.md).

## Pruebas

```powershell
mvn test
```

Verifican la importación desde SQLite y la ingesta en vivo (con deduplicación por `source_id`), el cálculo del tablero (contadores, promedios, alertas por umbral y filtro de tiempo) y el arranque del contexto web (login público, `/admin/**` solo ADMIN, redirección del inicio y render de las vistas), usando H2.
