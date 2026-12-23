package de.iot.hub.telemetry;

import com.jayway.jsonpath.JsonPath;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.unauthenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Who may do what, through the real filter chains and a real PostgreSQL. The CSRF cookie itself is covered by
 * the tests that sign in over HTTP with {@link TestAccess}, because csrf() here replaces its repository.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@TestPropertySource(properties = "telemetry.access.accounts.disabled.role=ADMIN")
class SecurityIntegrationTest {
    private static final String TELEMETRY = "/api/v1/telemetry";
    private static final String KEYS = "/api/v1/device-keys";
    private static final String INGEST_KEY = "dev-only-ingest-key";

    @Autowired private MockMvc mvc;
    @Autowired private JdbcTemplate jdbc;

    // --- devices ---

    @Test
    void readingWithoutOrWithUnknownKeyIsRejectedAndNotStored() throws Exception {
        String sensor = sensor();
        mvc.perform(reading(sensor)).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
        mvc.perform(reading(sensor).header("X-API-Key", "thk_wrong")).andExpect(status().isUnauthorized());
        mvc.perform(reading(sensor).header("X-API-Key", "")).andExpect(status().isUnauthorized());
        assertEquals(0, storedReadings(sensor));
    }

    @Test
    void sharedKeyReportsForEverySensor() throws Exception {
        mvc.perform(reading(sensor()).header("X-API-Key", INGEST_KEY)).andExpect(status().isCreated());
        mvc.perform(reading(sensor()).header("X-API-Key", INGEST_KEY)).andExpect(status().isCreated());
    }

    @Test
    void deviceKeyReportsOnlyItsOwnSensorUntilItIsRevoked() throws Exception {
        String own = sensor();
        String foreign = sensor();
        String issued = issue(own);
        String key = JsonPath.read(issued, "$.key");
        int id = JsonPath.read(issued, "$.id");

        mvc.perform(reading(own).header("X-API-Key", key)).andExpect(status().isCreated());
        mvc.perform(reading(foreign).header("X-API-Key", key)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
        assertEquals(0, storedReadings(foreign));

        for (int i = 0; i < 2; i++) { // revoking twice is harmless
            mvc.perform(delete(KEYS + "/" + id).with(user("boss").roles("ADMIN")).with(csrf()))
                    .andExpect(status().isNoContent());
        }
        mvc.perform(reading(own).header("X-API-Key", key)).andExpect(status().isUnauthorized());
        assertEquals(1, storedReadings(own));
    }

    @Test
    void keyIsShownOnceAndStoredOnlyAsHash() throws Exception {
        String sensor = sensor();
        String key = JsonPath.read(issue(sensor), "$.key");

        String stored = jdbc.queryForObject("SELECT key_hash FROM device_keys WHERE sensor_id = ?", String.class, sensor);
        assertNotEquals(key, stored);
        assertEquals(64, stored.length());
        String list = mvc.perform(get(KEYS).with(user("boss").roles("ADMIN"))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertTrue(list.contains(sensor));
        assertFalse(list.contains(key) || list.contains(stored));
    }

    @Test
    void deviceKeyOpensNothingElseAndSignedInPersonCannotReport() throws Exception {
        mvc.perform(get("/api/v1/fleet").header("X-API-Key", INGEST_KEY)).andExpect(status().isUnauthorized());
        mvc.perform(get(TELEMETRY).header("X-API-Key", INGEST_KEY)).andExpect(status().isUnauthorized());

        MockHttpSession admin = signIn("admin");
        mvc.perform(reading(sensor()).session(admin).with(csrf())).andExpect(status().is4xxClientError());
    }

    // --- people ---

    @ParameterizedTest
    @ValueSource(strings = {"/api/v1/fleet", "/api/v1/live", "/api/v1/anomalies", TELEMETRY, KEYS,
            "/api/v1/temperature-incidents?sensorId=X", "/api/v1/analytics/X"})
    void anonymousApiRequestGets401AsJson(String path) throws Exception {
        mvc.perform(get(path)).andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.message").value("Authentication required"))
                .andExpect(header().doesNotExist("Set-Cookie"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/", "/fleet", "/fleet/index.html", "/swagger-ui/index.html"})
    void anonymousBrowserIsSentToTheLoginForm(String path) throws Exception {
        mvc.perform(get(path).accept(MediaType.TEXT_HTML)).andExpect(redirectedUrl("/login"));
    }

    @Test
    void healthStatusIsPublicButItsDetailsAreNot() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.components").doesNotExist());
        mvc.perform(get("/actuator/health").with(user("boss").roles("ADMIN")))
                .andExpect(jsonPath("$.components.db").exists());
    }

    /** 404 means that the request passed the access rules and reached the controller. */
    @ParameterizedTest
    @CsvSource({
            "VIEWER,   GET,    /api/v1/fleet,                                      200",
            "OPERATOR, GET,    /api/v1/fleet,                                      200",
            "ADMIN,    GET,    /api/v1/fleet,                                      200",
            "VIEWER,   PUT,    /api/v1/temperature-incidents/999/acknowledgement,  403",
            "OPERATOR, PUT,    /api/v1/temperature-incidents/999/acknowledgement,  404",
            "ADMIN,    PUT,    /api/v1/temperature-incidents/999/acknowledgement,  404",
            "VIEWER,   GET,    /api/v1/device-keys,                                403",
            "OPERATOR, GET,    /api/v1/device-keys,                                403",
            "OPERATOR, DELETE, /api/v1/device-keys/999,                            403",
            "ADMIN,    GET,    /api/v1/device-keys,                                200",
            "ADMIN,    DELETE, /api/v1/device-keys/999,                            404",
            "OPERATOR, GET,    /actuator/metrics,                                  403",
            "ADMIN,    GET,    /actuator/metrics,                                  200",
            "ADMIN,    DELETE, /api/v1/fleet,                                      403"})
    void rolesDecideWhatIsAllowed(String role, String method, String path, int expected) throws Exception {
        mvc.perform(request(HttpMethod.valueOf(method), path).with(user("someone").roles(role)).with(csrf()))
                .andExpect(status().is(expected));
    }

    @Test
    void changingRequestWithoutCsrfTokenIsRejected() throws Exception {
        mvc.perform(put("/api/v1/temperature-incidents/999/acknowledgement").with(user("someone").roles("OPERATOR")))
                .andExpect(status().isForbidden());
    }

    @Test
    void signingInOpensTheFleetPageAndSigningOutClosesIt() throws Exception {
        MockHttpSession session = signIn("viewer");
        mvc.perform(get("/api/v1/fleet").session(session)).andExpect(status().isOk());

        mvc.perform(post("/logout").session(session).with(csrf())).andExpect(redirectedUrl("/login?logout"));
        assertTrue(session.isInvalid());
        mvc.perform(get("/login?logout")).andExpect(status().isOk());
    }

    @Test
    void wrongPasswordAndAccountWithoutPasswordCannotSignIn() throws Exception {
        mvc.perform(formLogin().user("admin").password("wrong")).andExpect(unauthenticated());
        mvc.perform(formLogin().user("disabled").password("")).andExpect(unauthenticated());
    }

    private MockHttpSession signIn(String account) throws Exception {
        return (MockHttpSession) mvc.perform(formLogin().user(account).password(account))
                .andExpect(authenticated().withUsername(account))
                .andExpect(redirectedUrl("/fleet/index.html"))
                .andReturn().getRequest().getSession(false);
    }

    private String issue(String sensor) throws Exception {
        return mvc.perform(post(KEYS).with(user("boss").roles("ADMIN")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"sensorId\":\"" + sensor + "\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
    }

    private static String sensor() {
        return "SECURITY-" + UUID.randomUUID();
    }

    private static MockHttpServletRequestBuilder reading(String sensor) {
        return post(TELEMETRY).contentType(MediaType.APPLICATION_JSON).content("""
                {"eventId":"%s","sensorId":"%s","location":"Test","voltage":230,"current":5,"frequency":50,
                 "temperature":45,"vibration":2}""".formatted(UUID.randomUUID(), sensor));
    }

    private int storedReadings(String sensor) {
        return jdbc.queryForObject("SELECT count(*) FROM telemetry_data WHERE sensor_id = ?", Integer.class, sensor);
    }
}
