/*
 * CONTEXTO INICIAL
 * Programación orientada a aspectos (AOP). Este aspecto intercepta la ejecución de los métodos
 * de la capa de servicio (org.example.service) de forma transversal, sin tocar su código, y
 * registra el método y su duración. Es una preocupación transversal (logging) separada de la
 * lógica de negocio, complementaria a los interceptores HTTP (que operan a nivel de petición).
 */
package org.example.web;

import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Aspect
@Component
public class LoggingAspect {

    private static final Logger log = LoggerFactory.getLogger(LoggingAspect.class);

    @Around("execution(* org.example.service..*(..))")
    public Object medirServicio(ProceedingJoinPoint pjp) throws Throwable {
        long inicio = System.currentTimeMillis();
        try {
            return pjp.proceed();
        } finally {
            long ms = System.currentTimeMillis() - inicio;
            log.debug("Servicio {} ({} ms)", pjp.getSignature().toShortString(), ms);
        }
    }
}
