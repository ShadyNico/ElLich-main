/*
 * CONTEXTO INICIAL
 * Prueba de arranque del contexto web reducido (solo auditoría de inventario).
 * Verifica que la aplicación levanta, que el login es público, que /admin requiere ADMIN,
 * que el inicio redirige al tablero y que las vistas de inventario y tablero se renderizan.
 * Usa H2 en modo PostgreSQL; no depende de la base del usuario.
 */
package org.example.audit;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:ellichweb;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver", "spring.datasource.username=sa",
        "spring.datasource.password=", "spring.jpa.hibernate.ddl-auto=create-drop",
        "app.audit.admin-password=test-admin-password-123"
})
@AutoConfigureMockMvc
class ElLichWebTest {

    @Autowired
    MockMvc mvc;

    @Test
    void loginEsPublico() throws Exception {
        mvc.perform(get("/login")).andExpect(status().isOk());
    }

    @Test
    void adminRequiereAutenticacion() throws Exception {
        mvc.perform(get("/admin/dashboard")).andExpect(status().is3xxRedirection());
    }

    @Test
    void inicioRedirigeAlTablero() throws Exception {
        mvc.perform(get("/").with(user("admin").roles("ADMIN")))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/dashboard"));
    }

    @Test
    void renderizaTableroEInventario() throws Exception {
        mvc.perform(get("/admin/dashboard").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk()).andExpect(view().name("dashboard"));
        mvc.perform(get("/admin/inventario").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk()).andExpect(view().name("inventario"));
    }
}
