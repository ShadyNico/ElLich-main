/*
 * CONTEXTO INICIAL
 * Manejo centralizado de excepciones (@ControllerAdvice). Captura los errores no controlados
 * de cualquier controlador, los registra en el log y muestra una página de error genérica,
 * sin exponer la traza al usuario. Diferencia los errores de datos inválidos (400) de los
 * errores internos (500). Evita repetir try/catch en cada controlador.
 */
package org.example.web;

import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;

@ControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    /** Datos inválidos del cliente: 400 Bad Request. */
    @ExceptionHandler({IllegalArgumentException.class, IllegalStateException.class})
    public String datosInvalidos(RuntimeException ex, Model model, HttpServletResponse res) {
        log.warn("Petición inválida: {}", ex.getMessage());
        res.setStatus(HttpStatus.BAD_REQUEST.value());
        model.addAttribute("codigo", 400);
        model.addAttribute("mensaje", "Datos inválidos en la solicitud.");
        return "error";
    }

    /** Cualquier otro error no controlado: 500, sin filtrar la traza al usuario. */
    @ExceptionHandler(Exception.class)
    public String errorInterno(Exception ex, Model model, HttpServletResponse res) {
        log.error("Error no controlado", ex);
        res.setStatus(HttpStatus.INTERNAL_SERVER_ERROR.value());
        model.addAttribute("codigo", 500);
        model.addAttribute("mensaje", "Ocurrió un error interno. Revisa el registro del servidor.");
        return "error";
    }
}
