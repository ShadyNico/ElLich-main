/*
 * CONTEXTO INICIAL
 * Configuración de Spring MVC. Registra el interceptor HTTP de medición de tiempos como
 * middleware de la aplicación, excluyendo los recursos estáticos para no ensuciar el log.
 * Usa inyección por constructor del interceptor (IoC).
 */
package org.example.web;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebConfig implements WebMvcConfigurer {

    private final RequestTimingInterceptor timingInterceptor;

    public WebConfig(RequestTimingInterceptor timingInterceptor) {
        this.timingInterceptor = timingInterceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(timingInterceptor)
                .excludePathPatterns("/css/**", "/js/**", "/error", "/favicon.ico");
    }
}
