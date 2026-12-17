/*
 * CONTEXTO INICIAL
 * Capa de PRESENTACIÓN (web). Traduce peticiones HTTP a llamadas de la capa de servicio y
 * devuelve vistas Thymeleaf o respuestas simples. Es la única interfaz: solo auditoría del
 * inventario. Contiene también la ruta de ingesta del agente (/api/agentes/**), protegida por
 * la cadena de seguridad de máquina (Basic, rol AGENT).
 */
package org.example.controller;

import com.fasterxml.jackson.core.JsonProcessingException;       // excepción al serializar a JSON
import com.fasterxml.jackson.databind.ObjectMapper;              // serializador JSON (objetos -> texto JSON)
import jakarta.servlet.http.HttpServletResponse;                 // respuesta HTTP cruda (para fijar cabeceras del CSV)
import org.example.entity.InventarioEquipo;                      // entidad de una fila de inventario
import org.example.ingesta.IngestaAsyncService;                  // capa asíncrona de la ingesta (pool acotado)
import org.example.ingesta.IngestaCircuitBreaker;                // cortacircuitos ante fallos repetidos de BD
import org.example.service.DashboardService;                     // servicio que calcula el resumen del tablero
import org.example.service.DashboardService.Rango;               // enum del filtro de tiempo (DIA/SEMANA/MES/TODO)
import org.example.service.DashboardService.Resumen;             // DTO con todo lo que consume el tablero
import org.example.service.InventarioImportService;              // servicio de ingesta/importación del inventario
import org.example.service.InventarioImportService.ResultadoImportacion; // resultado de una importación
import org.springframework.core.task.TaskRejectedException;      // se lanza cuando el pool de ingesta está saturado
import org.springframework.http.HttpStatus;                      // códigos de estado HTTP (202, 503, ...)
import org.springframework.http.ResponseEntity;                  // respuesta HTTP con código y cuerpo controlados
import org.springframework.stereotype.Controller;                // marca la clase como controlador MVC (devuelve vistas)
import org.springframework.ui.Model;                             // "bolsa" de datos que se pasa a la vista
import org.springframework.web.bind.annotation.GetMapping;       // mapea peticiones GET
import org.springframework.web.bind.annotation.PostMapping;      // mapea peticiones POST
import org.springframework.web.bind.annotation.RequestParam;     // enlaza parámetros de la petición a argumentos
import org.springframework.web.bind.annotation.ResponseBody;     // devuelve el valor tal cual (sin pasar por una vista)
import org.springframework.web.servlet.mvc.support.RedirectAttributes; // atributos que sobreviven a un redirect (flash)

import java.util.List;

@Controller
public class InventarioController {

    // --- Dependencias (inyección por constructor: IoC) ---
    private final InventarioImportService inventarioService; // lógica de inventario (ingesta/importación/listado)
    private final DashboardService dashboardService;         // lógica del resumen del tablero
    private final IngestaAsyncService ingestaAsync;          // ingesta en segundo plano (pool acotado)
    private final IngestaCircuitBreaker circuito;            // cortacircuitos ante fallos repetidos de BD
    private final ObjectMapper json = new ObjectMapper();    // convierte listas Java a texto JSON para los gráficos

    /** Spring crea esta clase pasando los servicios ya construidos (contenedor IoC). */
    public InventarioController(InventarioImportService inventarioService, DashboardService dashboardService,
                                IngestaAsyncService ingestaAsync, IngestaCircuitBreaker circuito) {
        this.inventarioService = inventarioService; // guarda la referencia al servicio de inventario
        this.dashboardService = dashboardService;   // guarda la referencia al servicio del tablero
        this.ingestaAsync = ingestaAsync;           // servicio asíncrono de ingesta
        this.circuito = circuito;                   // cortacircuitos de la ingesta
    }

    /**
     * Página de inicio. Cualquier entrada por "/" o "/agentes" se redirige al tablero,
     * que es la pantalla principal de auditoría.
     */
    @GetMapping({"/", "/agentes"})
    public String inicio() {
        return "redirect:/admin/dashboard"; // 302 hacia el tablero
    }

    /**
     * Muestra la tabla del inventario importado.
     * @param model recibe los datos que la plantilla inventario.html pintará
     * @return nombre lógico de la vista ("inventario" -> templates/inventario.html)
     */
    @GetMapping("/admin/inventario")
    public String verInventario(Model model) {
        model.addAttribute("inventario", inventarioService.listarInventario()); // filas a mostrar
        model.addAttribute("ruta", inventarioService.rutaConfigurada());         // ruta del inventario.db legado
        return "inventario";
    }

    /**
     * Importa (de forma manual) un inventario.db legado de SQLite a PostgreSQL.
     * Patrón Post/Redirect/Get: tras el POST redirige para evitar reenvíos al recargar.
     * El mensaje de resultado viaja como "flash" (sobrevive solo al siguiente render).
     */
    @PostMapping("/admin/inventario/importar")
    public String importar(RedirectAttributes redirect) {
        ResultadoImportacion resultado = inventarioService.importar();        // ejecuta la importación
        redirect.addFlashAttribute("importOk", resultado.ok());               // ¿fue correcta?
        redirect.addFlashAttribute("importMensaje", resultado.mensaje());     // texto a mostrar
        return "redirect:/admin/inventario";                                  // vuelve a la tabla
    }

    /**
     * Tablero de auditoría. Calcula el resumen según el rango de tiempo pedido y entrega,
     * además de los datos, las series serializadas a JSON que consumen los gráficos.
     * @param rangoParam valor de ?rango= (por defecto TODO)
     */
    @GetMapping("/admin/dashboard")
    public String dashboard(@RequestParam(name = "rango", defaultValue = "TODO") String rangoParam,
                            Model model) throws JsonProcessingException {
        Rango rango = Rango.desde(rangoParam);              // convierte el texto a enum de forma segura
        Resumen r = dashboardService.calcular(rango);       // calcula todo el resumen filtrado por tiempo
        model.addAttribute("r", r);                         // el objeto resumen completo
        model.addAttribute("rango", rango.name());          // rango activo (para marcar el botón)
        model.addAttribute("rangos", Rango.values());       // todos los rangos (para dibujar el filtro)

        // Las series van como texto JSON; la vista las lee con JSON.parse (no ejecuta HTML).
        model.addAttribute("labelsDispositivos",            // etiquetas del gráfico de barras (hostnames)
                json.writeValueAsString(r.porDispositivo().stream().map(d -> d.hostname()).toList()));
        model.addAttribute("datosDispositivos",             // valores del gráfico de barras (nº registros)
                json.writeValueAsString(r.porDispositivo().stream().map(d -> d.registros()).toList()));
        model.addAttribute("labelsTiempo",                  // eje X del gráfico de líneas (marcas de tiempo)
                json.writeValueAsString(r.serieTemporal().stream().map(p -> p.etiqueta()).toList()));
        model.addAttribute("serieCpu",                      // línea de CPU
                json.writeValueAsString(r.serieTemporal().stream().map(p -> p.cpu()).toList()));
        model.addAttribute("serieRam",                      // línea de RAM
                json.writeValueAsString(r.serieTemporal().stream().map(p -> p.ram()).toList()));
        model.addAttribute("dispositivosJson",              // datos para el detalle de cada dispositivo
                json.writeValueAsString(r.dispositivos()));
        return "dashboard";
    }

    /**
     * Ingesta en vivo del agente. Bajo /api/agentes/** => cadena de seguridad de máquina
     * (HTTP Basic, rol AGENT, sin sesión ni CSRF). Recibe form-urlencoded.
     *
     * Procesamiento ASÍNCRONO y no bloqueante del hilo HTTP:
     *  - 202 Accepted: se aceptó y se encoló para guardarse en segundo plano (CompletableFuture).
     *  - 503 Service Unavailable: el cortacircuitos está ABIERTO (BD con fallos repetidos) o el
     *    pool acotado está saturado (bulkhead). El agente reintentará más tarde (backoff).
     */
    @PostMapping("/api/agentes/inventario")
    public ResponseEntity<Void> ingestaInventario(@RequestParam String hostname,                 // obligatorio
                                                  @RequestParam(required = false) String ip,      // opcionales
                                                  @RequestParam(required = false) String cpu,
                                                  @RequestParam(required = false) String ram,
                                                  @RequestParam(required = false) String descripcion) {
        // 1) Circuit breaker: si la BD viene fallando, rechaza rápido (fail-fast) sin encolar.
        if (!circuito.permitirPaso()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build(); // 503
        }
        try {
            // 2) Encola en el pool acotado; devuelve de inmediato (no espera el guardado).
            ingestaAsync.procesar(hostname, ip, cpu, ram, descripcion);
            return ResponseEntity.accepted().build();                            // 202
        } catch (TaskRejectedException e) {
            // 3) Pool + cola llenos (sobrecarga): se protege la app en vez de desbordarse.
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build(); // 503
        }
    }

    /**
     * Exporta el inventario como CSV (RFC 4180) para auditorías externas.
     * Fija el tipo y la cabecera de descarga, y construye el texto fila a fila.
     */
    @GetMapping("/admin/inventario/export.csv")
    @ResponseBody
    public String exportarCsv(HttpServletResponse response) {
        response.setContentType("text/csv; charset=UTF-8");                                  // tipo de contenido
        response.setHeader("Content-Disposition", "attachment; filename=\"inventario-auditoria.csv\""); // forzar descarga
        // Cabecera de columnas:
        StringBuilder sb = new StringBuilder("source_id,hostname,ip,cpu,ram,descripcion,captured_at,imported_at\n");
        List<InventarioEquipo> items = inventarioService.listarInventario();                 // todas las filas
        for (InventarioEquipo i : items) {                                                   // una línea por registro
            sb.append(csv(i.getSourceId() == null ? "" : i.getSourceId().toString())).append(',')
              .append(csv(i.getHostname())).append(',')
              .append(csv(i.getIp())).append(',')
              .append(csv(i.getCpu())).append(',')
              .append(csv(i.getRam())).append(',')
              .append(csv(i.getDescripcion())).append(',')
              .append(csv(i.getCapturedAt())).append(',')
              .append(csv(i.getImportedAt() == null ? "" : i.getImportedAt().toString())).append('\n');
        }
        return sb.toString(); // el texto CSV completo se devuelve como cuerpo de la respuesta
    }

    /**
     * Escapa un campo según RFC 4180: si contiene comillas, comas o saltos de línea,
     * se encierra entre comillas y las comillas internas se duplican.
     */
    private static String csv(String valor) {
        if (valor == null) return "";                                                   // nulo -> vacío
        if (valor.contains("\"") || valor.contains(",") || valor.contains("\n") || valor.contains("\r")) {
            return '"' + valor.replace("\"", "\"\"") + '"';                              // entrecomilla y duplica "
        }
        return valor;                                                                   // sin caracteres especiales
    }
}
