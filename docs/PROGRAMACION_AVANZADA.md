# Programación avanzada — dónde se aplica cada tema

Este documento mapea los temas del temario a su ubicación concreta en el código de ElLich. El proyecto corresponde al **Incremento 1: servicio bloqueante en N capas** (Proyecto 1.1); los temas reactivos (bloque 2.3) pertenecen al **Incremento 2** (Proyecto 2.1) y se indican como pendientes, con el punto exacto donde se integrarían.

Rutas relativas a la raíz del repositorio.

## 1.1 Spring: fundamentos

### 1.1.1 Inyección de dependencias (IoC)
- `controller/InventarioController.java` — inyección **por constructor** (campos `final`, sin `@Autowired` en campos).
- `service/DashboardService.java` y `service/InventarioImportService.java` — constructor con `@Autowired` y `@Value` para la configuración.
- `web/WebConfig.java` — recibe el interceptor por constructor.
- `audit/AuditSecurityConfig.java` — beans (`@Bean`) gestionados por el contenedor IoC (`PasswordEncoder`, `UserDetailsService`, `SecurityFilterChain`).

### 1.1.2 Manejo de excepciones
- `web/GlobalExceptionHandler.java` — `@ControllerAdvice` con `@ExceptionHandler`: centraliza errores (400 datos inválidos, 500 interno), registra en log y no filtra la traza.
- `templates/error.html` — página de error genérica.
- `service/InventarioImportService.java` — `try/catch` controlado al leer SQLite y al importar (devuelve un resultado, no rompe la transacción).

### 1.1.3 Interceptores HTTP
- `web/RequestTimingInterceptor.java` — `HandlerInterceptor` que mide tiempo y registra método, ruta y estado de cada petición.
- `web/WebConfig.java` — registra el interceptor (`addInterceptors`), excluyendo estáticos.

## 1.2 Ecosistema Spring

| Tema | Dónde |
| --- | --- |
| 1.2.1 Spring Tools | Entorno (IntelliJ IDEA / VS Code); no es código del repo. |
| 1.2.2 Spring Initializr | `pom.xml` con `spring-boot-starter-parent` y los *starters* (estructura generada por Initializr). |
| 1.2.3 Spring DevTools | `pom.xml` → dependencia `spring-boot-devtools` (recarga en desarrollo, solo activa en dev). |
| 1.2.4 Spring Boot | `Main.java` (`@SpringBootApplication`); autoconfiguración y Tomcat embebido. |
| 1.2.5 Spring MVC | `controller/InventarioController.java` (`@Controller`, `@GetMapping`/`@PostMapping`), vistas Thymeleaf, `web/WebConfig.java`. |
| 1.2.6 Spring Data | `repository/InventarioEquipoRepository.java` (`JpaRepository`, consulta derivada `findAllByOrderByCapturedAtDesc`, `@Query`). |
| 1.2.7 Spring REST | Endpoints `@ResponseBody`: ingesta del agente y `export.csv` en `InventarioController`. No es una API REST/JSON completa (eso corresponde al Incremento 2). |

## 1.3 Arquitectura en N capas

### 1.3.1 Conceptos y fundamentos
Separación por capas, cada una con una responsabilidad:
- **Presentación**: `controller/InventarioController.java` + `templates/*.html`.
- **Negocio/servicio**: `service/DashboardService.java`, `service/InventarioImportService.java`.
- **Persistencia**: `repository/InventarioEquipoRepository.java`.
- **Dominio/datos**: `entity/InventarioEquipo.java` (tabla `inventario_importado`).

### 1.3.2 Middleware
- Seguridad: `audit/AuditSecurityConfig.java` (cadenas de filtros de Spring Security: máquina `/api/agentes/**` con Basic/AGENT y navegador con login/CSRF).
- Observabilidad: `web/RequestTimingInterceptor.java`.

## 1.4 DevOps

| Tema | Dónde |
| --- | --- |
| 1.4.1 Cultura y filosofía | Integración y entrega continuas automatizadas; pruebas en cada cambio. |
| 1.4.2 CI/CD | `.github/workflows/ci.yml` — compila y ejecuta `mvn test` en cada push y PR. |
| 1.4.3 Herramientas | Maven (build), GitHub Actions (CI), PyInstaller (empaquetado del agente), túnel (cloudflared/ngrok) para exposición. |
| 1.4.4 Ciclo de vida | `pom.xml` (fases build/test/package), `iniciar-ellich.cmd` (ejecución local). |

**Proyecto 1.1 (Incremento 1): servicio bloqueante en N capas** — es este repositorio: Spring MVC *thread-per-request* sobre Tomcat con JDBC/JPA **bloqueante** (`spring.jpa.open-in-view=false`, `HikariCP`). Repositorio versionado, con pruebas y demostración.

## 2.1 Paradigmas de programación

- **2.1.1 Programación bloqueante** — modelo actual: cada petición usa un hilo y el acceso a datos (JDBC/JPA) es bloqueante. Ver `controller` → `service` → `repository`.
- **2.1.2 Programación no bloqueante** — *pendiente (Incremento 2)*: migración a WebFlux/R2DBC.
- **2.1.3 Programación orientada a aspectos (AOP)** — `web/LoggingAspect.java` (`@Aspect` con `@Around` sobre `org.example.service..*`): logging transversal sin tocar la lógica de negocio.

## 2.2 Programación funcional

- **2.2.1 Conceptos / 2.2.2 Lambdas / 2.2.3 Interfaces funcionales / 2.2.4 Streams API**:
  - `service/DashboardService.java` — uso intensivo de **Streams** y **lambdas**: `stream().map(...).filter(...).sorted(Comparator.comparing(...)).toList()`, `merge`, `Optional`, reducciones para promedios, agrupación por dispositivo y construcción de series.
  - `controller/InventarioController.java` — `stream().map(d -> d.hostname()).toList()` para las series de los gráficos.
  - Interfaces funcionales: `Comparator`, `Function`/lambdas pasadas a los métodos de `Stream` y `Optional`.

## 2.3 Programación reactiva — *pendiente (Incremento 2 / Proyecto 2.1)*

No implementado en este incremento bloqueante. Dónde se integraría en la evolución:
- **2.3.2 / 2.3.3 Flujos asíncronos y no bloqueantes** — reemplazar Spring MVC por **WebFlux** y JPA por **R2DBC**.
- **2.3.4 Modelo publicador–suscriptor** — exponer el inventario como `Flux<InventarioEquipo>` (o `Flow.Publisher`), por ejemplo un stream SSE de registros en vivo.
- **2.3.5 APIs reactivas y no bloqueantes** — endpoints que devuelvan `Mono`/`Flux`.

**Proyecto 2.1 (Incremento 2): API reactiva y comparación** — repositorio evolucionado, mediciones bloqueante vs no bloqueante y decisión técnica. Es el siguiente incremento, no parte de esta entrega.
