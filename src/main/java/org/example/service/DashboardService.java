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

    private final InventarioEquipoRepository repository;
    private final double umbralCpu;
    private final double umbralRam;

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

    public Resumen calcular(Rango rango) {
        List<InventarioEquipo> todos = filtrar(repository.findAll(), rango);

        long total = todos.size();
        long dispositivosCount = todos.stream()
                .map(InventarioEquipo::getHostname)
                .filter(h -> h != null && !h.isBlank())
                .distinct().count();

        double umbralMedioCpu = umbralCpu * 0.85;
        double umbralMedioRam = umbralRam * 0.85;
        double sumaCpu = 0, sumaRam = 0;
        int nCpu = 0, nRam = 0, criticas = 0;
        List<Alerta> alertas = new ArrayList<>();
        for (InventarioEquipo i : todos) {
            Double cpu = parseNumero(i.getCpu());
            Double ram = parseNumero(i.getRam());
            if (cpu != null) {
                sumaCpu += cpu; nCpu++;
                String nivel = nivel(cpu, umbralCpu, umbralMedioCpu);
                if (nivel != null) { alertas.add(new Alerta(i.getHostname(), i.getIp(), "CPU", cpu, i.getCapturedAt(), nivel));
                    if (nivel.equals("alta")) criticas++; }
            }
            if (ram != null) {
                sumaRam += ram; nRam++;
                String nivel = nivel(ram, umbralRam, umbralMedioRam);
                if (nivel != null) { alertas.add(new Alerta(i.getHostname(), i.getIp(), "RAM", ram, i.getCapturedAt(), nivel));
                    if (nivel.equals("alta")) criticas++; }
            }
        }
        Double cpuProm = nCpu > 0 ? redondear(sumaCpu / nCpu) : null;
        Double ramProm = nRam > 0 ? redondear(sumaRam / nRam) : null;

        // Registros por dispositivo (orden descendente por numero de registros).
        Map<String, Long> conteo = new LinkedHashMap<>();
        for (InventarioEquipo i : todos) {
            conteo.merge(nombre(i.getHostname()), 1L, Long::sum);
        }
        List<ConteoDispositivo> porDispositivo = conteo.entrySet().stream()
                .map(e -> new ConteoDispositivo(e.getKey(), e.getValue()))
                .sorted(Comparator.comparingLong(ConteoDispositivo::registros).reversed())
                .toList();

        // Resumen por dispositivo: ultimo registro conocido de cada hostname.
        Map<String, InventarioEquipo> ultimos = new LinkedHashMap<>();
        for (InventarioEquipo i : todos) {
            String h = nombre(i.getHostname());
            InventarioEquipo previo = ultimos.get(h);
            if (previo == null || fechaTexto(i.getCapturedAt()).compareTo(fechaTexto(previo.getCapturedAt())) >= 0) {
                ultimos.put(h, i);
            }
        }
        List<DispositivoResumen> dispositivos = ultimos.entrySet().stream()
                .map(e -> new DispositivoResumen(e.getKey(), e.getValue().getIp(), e.getValue().getCpu(),
                        e.getValue().getRam(), e.getValue().getCapturedAt(), conteo.getOrDefault(e.getKey(), 0L)))
                .sorted(Comparator.comparing(DispositivoResumen::hostname))
                .toList();

        // Serie temporal ordenada por captura; ultimos 50 puntos para no saturar el grafico.
        List<PuntoSerie> serie = todos.stream()
                .sorted(Comparator.comparing(i -> fechaTexto(i.getCapturedAt())))
                .map(i -> new PuntoSerie(etiquetaTiempo(i.getCapturedAt()), parseNumero(i.getCpu()), parseNumero(i.getRam())))
                .toList();
        if (serie.size() > 50) serie = serie.subList(serie.size() - 50, serie.size());

        List<InventarioEquipo> recientes = todos.stream()
                .sorted(Comparator.comparing((InventarioEquipo i) -> fechaTexto(i.getCapturedAt())).reversed())
                .limit(10).toList();

        return new Resumen(total, dispositivosCount, cpuProm, ramProm, criticas,
                umbralCpu, umbralRam, rango.name(), alertas, porDispositivo, dispositivos, serie, recientes);
    }

    private static List<InventarioEquipo> filtrar(List<InventarioEquipo> items, Rango rango) {
        if (rango == null || rango.dias == null) return items;
        LocalDateTime corte = LocalDateTime.now().minusDays(rango.dias);
        return items.stream()
                .filter(i -> parseFecha(i.getCapturedAt()).map(f -> !f.isBefore(corte)).orElse(false))
                .toList();
    }

    private static String nombre(String hostname) {
        return (hostname == null || hostname.isBlank()) ? "(desconocido)" : hostname;
    }

    private static String nivel(double valor, double umbralAlto, double umbralMedio) {
        if (valor >= umbralAlto) return "alta";
        if (valor >= umbralMedio) return "media";
        return null;
    }

    private static Double parseNumero(String valor) {
        if (valor == null || valor.isBlank()) return null;
        try {
            return Double.parseDouble(valor.trim().replace(',', '.').replace("%", ""));
        } catch (NumberFormatException e) {
            return null;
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
