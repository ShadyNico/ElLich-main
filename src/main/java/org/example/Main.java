/*
 * CONTEXTO INICIAL
 * Punto de entrada del monolito Spring Boot. Al ejecutar main, Spring crea el servidor
 * HTTP, conecta JPA con PostgreSQL y descubre los componentes dentro de org.example.
 * Los controladores atienden peticiones, los servicios aplican las reglas y los repositorios
 * acceden a las tablas. Las vistas HTML se construyen con Thymeleaf.
 */
package org.example;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

// @SpringBootApplication activa la autoconfiguración y el escaneo de componentes de org.example.
@SpringBootApplication
public class Main {

    /** Punto de entrada: arranca el contenedor de Spring y el servidor web embebido (Tomcat). */
    public static void main(String[] args) {
        SpringApplication.run(Main.class, args); // levanta toda la aplicación
    }
}
