/*
 * CONTEXTO INICIAL
 * Interceptor HTTP (HandlerInterceptor de Spring MVC): se ejecuta antes y después de cada
 * petición manejada por un controlador. Aquí mide el tiempo de respuesta y registra método,
 * ruta, estado y duración. Es un ejemplo de "middleware" de aplicación, distinto del filtro
 * de seguridad: no cambia la respuesta, solo observa. Se registra en WebConfig.
 */
package org.example.web;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

@Component
public class RequestTimingInterceptor implements HandlerInterceptor {

    private static final Logger log = LoggerFactory.getLogger(RequestTimingInterceptor.class);
    private static final String INICIO = "inicioMs";

    @Override
    public boolean preHandle(HttpServletRequest req, HttpServletResponse res, Object handler) {
        req.setAttribute(INICIO, System.currentTimeMillis());
        return true; // continúa la cadena
    }

    @Override
    public void afterCompletion(HttpServletRequest req, HttpServletResponse res, Object handler, Exception ex) {
        Object inicio = req.getAttribute(INICIO);
        long ms = inicio == null ? -1 : System.currentTimeMillis() - (Long) inicio;
        log.info("{} {} -> {} ({} ms)", req.getMethod(), req.getRequestURI(), res.getStatus(), ms);
    }
}
