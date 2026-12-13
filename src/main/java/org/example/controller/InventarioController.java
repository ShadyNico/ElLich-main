/*
 * CONTEXTO INICIAL
 * Interfaz de auditoria (solo lectura) del inventario recolectado por el proyecto Spyware.
 * GET /admin/inventario muestra los equipos ya importados desde inventario.db.
 * POST /admin/inventario/importar lee el archivo SQLite y carga los registros nuevos.
 * GET /admin/dashboard presenta el tablero (resumen, graficos, alertas, dispositivos, log)
 * con filtro de tiempo (?rango=DIA|SEMANA|MES|TODO).
 * GET /admin/inventario/export.csv descarga el inventario para auditorias externas.
 * Todas las rutas estan bajo /admin/** y exigen rol ADMIN (ver AuditSecurityConfig).
 * El formulario de importacion viaja con el token CSRF que Thymeleaf anade automaticamente.
 */
package org.example.controller;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import org.example.entity.InventarioEquipo;
import org.example.service.DashboardService;
import org.example.service.DashboardService.Rango;
import org.example.service.DashboardService.Resumen;
import org.example.service.InventarioImportService;
import org.example.service.InventarioImportService.ResultadoImportacion;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;

@Controller
public class InventarioController {

    // Inyección de dependencias por constructor (IoC): campos final, sin acoplar a @Autowired.
    private final InventarioImportService inventarioService;
    private final DashboardService dashboardService;
    private final ObjectMapper json = new ObjectMapper();

    public InventarioController(InventarioImportService inventarioService, DashboardService dashboardService) {
        this.inventarioService = inventarioService;
        this.dashboardService = dashboardService;
    }

    /** Inicio: redirige al tablero de auditoría del inventario. */
    @GetMapping({"/", "/agentes"})
    public String inicio() {
        return "redirect:/admin/dashboard";
    }

    /** GET /admin/inventario: lista el inventario importado para auditarlo. */
    @GetMapping("/admin/inventario")
    public String verInventario(Model model) {
        model.addAttribute("inventario", inventarioService.listarInventario());
        model.addAttribute("ruta", inventarioService.rutaConfigurada());
        return "inventario";
    }

    /** POST /admin/inventario/importar: importa los registros nuevos desde inventario.db. */
    @PostMapping("/admin/inventario/importar")
    public String importar(RedirectAttributes redirect) {
        ResultadoImportacion resultado = inventarioService.importar();
        redirect.addFlashAttribute("importOk", resultado.ok());
        redirect.addFlashAttribute("importMensaje", resultado.mensaje());
        return "redirect:/admin/inventario";
    }

    /** GET /admin/dashboard: tablero de auditoria del inventario, filtrable por tiempo. */
    @GetMapping("/admin/dashboard")
    public String dashboard(@RequestParam(name = "rango", defaultValue = "TODO") String rangoParam,
                            Model model) throws JsonProcessingException {
        Rango rango = Rango.desde(rangoParam);
        Resumen r = dashboardService.calcular(rango);
        model.addAttribute("r", r);
        model.addAttribute("rango", rango.name());
        model.addAttribute("rangos", Rango.values());
        // Series serializadas a JSON para Chart.js; la vista las lee desde <script type="application/json">.
        model.addAttribute("labelsDispositivos",
                json.writeValueAsString(r.porDispositivo().stream().map(d -> d.hostname()).toList()));
        model.addAttribute("datosDispositivos",
                json.writeValueAsString(r.porDispositivo().stream().map(d -> d.registros()).toList()));
        model.addAttribute("labelsTiempo",
                json.writeValueAsString(r.serieTemporal().stream().map(p -> p.etiqueta()).toList()));
        model.addAttribute("serieCpu",
                json.writeValueAsString(r.serieTemporal().stream().map(p -> p.cpu()).toList()));
        model.addAttribute("serieRam",
                json.writeValueAsString(r.serieTemporal().stream().map(p -> p.ram()).toList()));
        model.addAttribute("dispositivosJson", json.writeValueAsString(r.dispositivos()));
        return "dashboard";
    }

    /**
     * POST /api/agentes/inventario: ingesta en vivo del agente de inventario.
     * Ruta bajo /api/agentes/** => cadena de maquina (HTTP Basic, rol AGENT, sin sesion ni CSRF).
     * Recibe form-urlencoded con datos tecnicos; el servidor asigna la marca de tiempo.
     * No almacena nada en el equipo origen: persiste directamente en la base central.
     */
    @PostMapping("/api/agentes/inventario")
    @ResponseBody
    public void ingestaInventario(@RequestParam String hostname,
                                  @RequestParam(required = false) String ip,
                                  @RequestParam(required = false) String cpu,
                                  @RequestParam(required = false) String ram,
                                  @RequestParam(required = false) String descripcion) {
        inventarioService.registrarDesdeAgente(hostname, ip, cpu, ram, descripcion);
    }

    /** GET /admin/inventario/export.csv: descarga el inventario como CSV para auditoria. */
    @GetMapping("/admin/inventario/export.csv")
    @ResponseBody
    public String exportarCsv(HttpServletResponse response) {
        response.setContentType("text/csv; charset=UTF-8");
        response.setHeader("Content-Disposition", "attachment; filename=\"inventario-auditoria.csv\"");
        StringBuilder sb = new StringBuilder("source_id,hostname,ip,cpu,ram,descripcion,captured_at,imported_at\n");
        List<InventarioEquipo> items = inventarioService.listarInventario();
        for (InventarioEquipo i : items) {
            sb.append(csv(i.getSourceId() == null ? "" : i.getSourceId().toString())).append(',')
              .append(csv(i.getHostname())).append(',')
              .append(csv(i.getIp())).append(',')
              .append(csv(i.getCpu())).append(',')
              .append(csv(i.getRam())).append(',')
              .append(csv(i.getDescripcion())).append(',')
              .append(csv(i.getCapturedAt())).append(',')
              .append(csv(i.getImportedAt() == null ? "" : i.getImportedAt().toString())).append('\n');
        }
        return sb.toString();
    }

    /** Escapa un campo CSV segun RFC 4180 (comillas, comas y saltos de linea). */
    private static String csv(String valor) {
        if (valor == null) return "";
        if (valor.contains("\"") || valor.contains(",") || valor.contains("\n") || valor.contains("\r")) {
            return '"' + valor.replace("\"", "\"\"") + '"';
        }
        return valor;
    }
}
