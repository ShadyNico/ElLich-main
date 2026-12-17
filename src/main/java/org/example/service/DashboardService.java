/*
 * CONTEXTO INICIAL
 * Calcula el resumen de auditoria del inventario importado (tabla inventario_importado)
 * para el tablero /admin/dashboard: contadores, promedios, series para graficos, alertas
 * por umbral de CPU/RAM, resumen por dispositivo y los registros mas recientes.
 * Admite filtrar por ventana de tiempo (24h, semana, mes o todo) usando la marca de tiempo
 * declarada por el agente, que se parsea de forma tolerante. CPU y RAM se guardan como texto
 * y tambien se parsean tolerantemente; los valores no numericos se ignoran en promedios y
 * alertas. Todo se deriva de datos ya importados; este servicio no lee SQLite ni escribe.
 */
package org.example.service;

import org.example.entity.InventarioEquipo;
import org.example.repository.InventarioEquipoRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
public class DashboardService {

    private final InventarioEquipoRepository repository; // acceso a la tabla inventario_importado
    private final double umbralCpu;                      // % de CPU a partir del cual hay alerta
    private final double umbralRam;                      // % de RAM a partir del cual hay alerta

    /** Spring inyecta el repositorio y lee los umbrales de application.properties (@Value). */
    @Autowired
    public DashboardService(InventarioEquipoRepository repository,
                            @Value("${app.inventario.alerta-cpu:90.0}") double umbralCpu,
                            @Value("${app.inventario.alerta-ram:90.0}") double umbralRam) {
        this.repository = repository;
        this.umbralCpu = umbralCpu;
        this.umbralRam = umbralRam;
    }

    /** Ventana de tiempo del tablero. dias=null significa sin filtro (todo el historial). */
    public enum Rango {
        DIA("24h", 1), SEMANA("Semana", 7), MES("Mes", 30), TODO("Todo", null);
        public final String etiqueta;
        public final Integer dias;
        Rango(String etiqueta, Integer dias) { this.etiqueta = etiqueta; this.dias = dias; }
        public static Rango desde(String valor) {
            if (valor == null) return TODO;
            for (Rango r : values()) if (r.name().equalsIgnoreCase(valor)) return r;
            return TODO;
        }
    }

    /** Alerta por umbral. nivel: "alta" (rojo) o "media" (amarillo). */
    public record Alerta(String hostname, String ip, String tipo, double valor, String capturedAt, String nivel) {}

    /** Serie de barras: un dispositivo (hostname) y su numero de registros. */
    public record ConteoDispositivo(String hostname, long registros) {}

    /** Resumen por dispositivo (ultimo registro conocido) para el panel de red y el detalle. */
    public record DispositivoResumen(String hostname, String ip, String cpu, String ram,
                                     String capturedAt, long registros) {}

    /** Punto de la serie temporal de CPU/RAM. */
    public record PuntoSerie(String etiqueta, Double cpu, Double ram) {}

    /** Resumen completo que consume la vista del tablero. */
    public record Resumen(
            long totalRegistros,
            long dispositivosCount,
            Double cpuPromedio,
            Double ramPromedio,
            int alertasCriticas,
            double umbralCpu,
            double umbralRam,
            String rango,
            List<Alerta> alertas,
            List<ConteoDispositivo> porDispositivo,
            List<DispositivoResumen> dispositivos,
            List<PuntoSerie> serieTemporal,
            List<InventarioEquipo> recientes) {}

    /** Resumen sin filtro de tiempo (compatibilidad). */
    public Resumen calcular() {
        return calcular(Rango.TODO);
    }

    /**
     * Construye el resumen del tablero para un rango de tiempo.
     * Usa programación funcional (Streams/lambdas) para contar, promediar y agrupar.
     */
    public Resumen calcular(Rango rango) {
        // 1) Trae todas las filas y las filtra por la ventana de tiempo pedida.
        List<InventarioEquipo> todos = filtrar(repository.findAll(), rango);

        long total = todos.size();                         // total de registros en el rango
        // Dispositivos distintos = hostnames únicos no vacíos.
        long dispositivosCount = todos.stream()
                .map(InventarioEquipo::getHostname)        // nos quedamos con el hostname
                .filter(h -> h != null && !h.isBlank())    // descartamos nulos/vacíos
                .distinct().count();                       // cuenta los distintos

        // 2) Promedios y alertas. "media" = 85% del umbral (amarillo); "alta" = umbral (rojo).
        double umbralMedioCpu = umbralCpu * 0.85;
        double umbralMedioRam = umbralRam * 0.85;
        double sumaCpu = 0, sumaRam = 0;                   // acumuladores para el promedio
        int nCpu = 0, nRam = 0, criticas = 0;              // nº de valores válidos y nº de alertas rojas
        List<Alerta> alertas = new ArrayList<>();
        for (InventarioEquipo i : todos) {                 // recorre cada registro
            Double cpu = parseNumero(i.getCpu());          // texto -> número (o null si no es numérico)
            Double ram = parseNumero(i.getRam());
            if (cpu != null) {                             // solo si hay valor de CPU
                sumaCpu += cpu; nCpu++;                     // acumula para el promedio
                String nivel = nivel(cpu, umbralCpu, umbralMedioCpu); // ¿alta/media/sin alerta?
                if (nivel != null) { alertas.add(new Alerta(i.getHostname(), i.getIp(), "CPU", cpu, i.getCapturedAt(), nivel));
                    if (nivel.equals("alta")) criticas++; } // cuenta las críticas (rojas)
            }
            if (ram != null) {                             // lo mismo para la RAM
                sumaRam += ram; nRam++;
                String nivel = nivel(ram, umbralRam, umbralMedioRam);
                if (nivel != null) { alertas.add(new Alerta(i.getHostname(), i.getIp(), "RAM", ram, i.getCapturedAt(), nivel));
                    if (nivel.equals("alta")) criticas++; }
            }
        }
        Double cpuProm = nCpu > 0 ? redondear(sumaCpu / nCpu) : null; // promedio o null si no hubo datos
        Double ramProm = nRam > 0 ? redondear(sumaRam / nRam) : null;

        // 3) Registros por dispositivo (para el gráfico de barras), ordenados de más a menos.
        Map<String, Long> conteo = new LinkedHashMap<>();  // hostname -> nº de registros
        for (InventarioEquipo i : todos) {
            conteo.merge(nombre(i.getHostname()), 1L, Long::sum); // suma 1 por aparición
        }
        List<ConteoDispositivo> porDispositivo = conteo.entrySet().stream()
                .map(e -> new ConteoDispositivo(e.getKey(), e.getValue()))              // par -> record
                .sorted(Comparator.comparingLong(ConteoDispositivo::registros).reversed()) // mayor primero
                .toList();

        // 4) Último registro conocido de cada dispositivo (para el panel de red y el detalle).
        Map<String, InventarioEquipo> ultimos = new LinkedHashMap<>();
        for (InventarioEquipo i : todos) {
            String h = nombre(i.getHostname());
            InventarioEquipo previo = ultimos.get(h);
            // Se queda con el de fecha más reciente (compara el texto de la marca de tiempo).
            if (previo == null || fechaTexto(i.getCapturedAt()).compareTo(fechaTexto(previo.getCapturedAt())) >= 0) {
                ultimos.put(h, i);
            }
        }
        List<DispositivoResumen> dispositivos = ultimos.entrySet().stream()
                .map(e -> new DispositivoResumen(e.getKey(), e.getValue().getIp(), e.getValue().getCpu(),
                        e.getValue().getRam(), e.getValue().getCapturedAt(), conteo.getOrDefault(e.getKey(), 0L)))
                .sorted(Comparator.comparing(DispositivoResumen::hostname))               // orden alfabético
                .toList();

        // 5) Serie temporal CPU/RAM, ordenada por fecha; solo los últimos 50 puntos.
        List<PuntoSerie> serie = todos.stream()
                .sorted(Comparator.comparing(i -> fechaTexto(i.getCapturedAt())))          // cronológico
                .map(i -> new PuntoSerie(etiquetaTiempo(i.getCapturedAt()), parseNumero(i.getCpu()), parseNumero(i.getRam())))
                .toList();
        if (serie.size() > 50) serie = serie.subList(serie.size() - 50, serie.size());     // recorta a 50

        // 6) Últimos 10 registros (para la pestaña "Logs"), más recientes primero.
        List<InventarioEquipo> recientes = todos.stream()
                .sorted(Comparator.comparing((InventarioEquipo i) -> fechaTexto(i.getCapturedAt())).reversed())
                .limit(10).toList();

        // 7) Empaqueta todo en el DTO que consume la vista.
        return new Resumen(total, dispositivosCount, cpuProm, ramProm, criticas,
                umbralCpu, umbralRam, rango.name(), alertas, porDispositivo, dispositivos, serie, recientes);
    }

    /** Filtra por ventana de tiempo: deja solo los registros cuya fecha no es anterior al corte. */
    private static List<InventarioEquipo> filtrar(List<InventarioEquipo> items, Rango rango) {
        if (rango == null || rango.dias == null) return items;      // TODO: sin filtro, devuelve todo
        LocalDateTime corte = LocalDateTime.now().minusDays(rango.dias); // límite inferior de tiempo
        return items.stream()
                // parsea la fecha; incluye solo si existe y no es anterior al corte
                .filter(i -> parseFecha(i.getCapturedAt()).map(f -> !f.isBefore(corte)).orElse(false))
                .toList();
    }

    /** Hostname legible: sustituye nulo/vacío por un marcador. */
    private static String nombre(String hostname) {
        return (hostname == null || hostname.isBlank()) ? "(desconocido)" : hostname;
    }

    /** Clasifica un valor contra sus umbrales: "alta" (rojo), "media" (amarillo) o null (sin alerta). */
    private static String nivel(double valor, double umbralAlto, double umbralMedio) {
        if (valor >= umbralAlto) return "alta";
        if (valor >= umbralMedio) return "media";
        return null;
    }

    /** Convierte texto a número de forma tolerante (admite coma decimal y '%'); null si no es numérico. */
    private static Double parseNumero(String valor) {
        if (valor == null || valor.isBlank()) return null;
        try {
            return Double.parseDouble(valor.trim().replace(',', '.').replace("%", ""));
        } catch (NumberFormatException e) {
            return null; // texto no numérico -> se ignora
        }
    }

    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /** Parsea la marca de tiempo del agente (ISO o con espacio, con o sin fracciones). */
    static Optional<LocalDateTime> parseFecha(String capturedAt) {
        if (capturedAt == null || capturedAt.isBlank()) return Optional.empty();
        String s = capturedAt.trim().replace('T', ' ');
        try {
            if (s.length() >= 19) return Optional.of(LocalDateTime.parse(s.substring(0, 19), FMT));
            if (s.length() == 16) return Optional.of(LocalDateTime.parse(s + ":00", FMT));
            if (s.length() == 10) return Optional.of(LocalDate.parse(s).atStartOfDay());
        } catch (RuntimeException ignored) {
            // formato no reconocido: se trata como sin fecha
        }
        return Optional.empty();
    }

    /** Clave de orden estable: la fecha original en texto (ISO ordena cronologicamente). */
    private static String fechaTexto(String capturedAt) {
        return capturedAt == null ? "" : capturedAt.replace('T', ' ');
    }

    private static double redondear(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    /** Acorta la marca de tiempo a minutos para las etiquetas del grafico. */
    private static String etiquetaTiempo(String capturedAt) {
        if (capturedAt == null || capturedAt.isBlank()) return "—";
        String t = capturedAt.replace('T', ' ');
        return t.length() >= 16 ? t.substring(0, 16) : t;
    }
}
