package de.iot.hub.telemetry;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The showcase setup: its snapshot needs no login, everything else stays closed, no account exists. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles({"prod", "demo"})
class DemoAccessIntegrationTest {
    @Autowired private MockMvc mvc;

    /** Nginx stores no answer that sets a cookie or forbids caching. */
    @Test
    void snapshotStaysCacheableForNginx() throws Exception {
        mvc.perform(get("/api/v1/demo/snapshot")).andExpect(status().isOk())
                .andExpect(header().doesNotExist("Set-Cookie"))
                .andExpect(header().doesNotExist("Cache-Control"))
                .andExpect(header().doesNotExist("Expires"));
    }

    @Test
    void onlyTheSnapshotIsPublic() throws Exception {
        mvc.perform(get("/api/v1/demo/snapshot")).andExpect(status().isOk());
        mvc.perform(get("/api/v1/fleet")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/telemetry")).andExpect(status().isUnauthorized());
        // No key is configured here, so even a blank or the well-known dev key opens nothing.
        mvc.perform(post("/api/v1/telemetry").header("X-API-Key", "")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/telemetry").header("X-API-Key", "dev-only-ingest-key"))
                .andExpect(status().isUnauthorized());
    }
}
