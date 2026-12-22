package de.iot.hub.telemetry;

import java.net.CookieManager;
import java.net.HttpCookie;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.boot.resttestclient.TestRestTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Signs in over real HTTP with the accounts and the ingestion key of the dev profile, which tests run with. */
final class TestAccess {
    private TestAccess() {
    }

    /** Headers a browser would send after signing in with the given dev account, plus the shared device key. */
    static Map<String, String> headers(int port, String account) throws Exception {
        var cookies = new CookieManager();
        var browser = HttpClient.newBuilder().cookieHandler(cookies).build();
        var loginPage = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/login"));

        browser.send(loginPage.build(), HttpResponse.BodyHandlers.discarding());
        var answer = browser.send(loginPage
                .header("Content-Type", "application/x-www-form-urlencoded")
                .header("X-XSRF-TOKEN", cookie(cookies, "XSRF-TOKEN"))
                .POST(HttpRequest.BodyPublishers.ofString("username=" + account + "&password=" + account))
                .build(), HttpResponse.BodyHandlers.discarding());
        assertEquals("/fleet/index.html", URI.create(answer.headers().firstValue("Location").orElseThrow()).getPath());
        // Signing in replaces the CSRF token; the next page brings the new one.
        browser.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/fleet/index.html")).build(),
                HttpResponse.BodyHandlers.discarding());

        return Map.of(
                "Cookie", cookies.getCookieStore().getCookies().stream()
                        .map(cookie -> cookie.getName() + "=" + cookie.getValue()).collect(Collectors.joining("; ")),
                "X-XSRF-TOKEN", cookie(cookies, "XSRF-TOKEN"),
                "X-API-Key", "dev-only-ingest-key");
    }

    private static String cookie(CookieManager cookies, String name) {
        return cookies.getCookieStore().getCookies().stream().filter(cookie -> cookie.getName().equals(name))
                .map(HttpCookie::getValue).findFirst()
                .orElseThrow(() -> new AssertionError("The service did not set the cookie " + name));
    }

    static void signIn(TestRestTemplate http, int port, String account) throws Exception {
        var headers = headers(port, account);
        var interceptors = http.getRestTemplate().getInterceptors();
        interceptors.clear();
        interceptors.add((request, body, execution) -> {
            headers.forEach(request.getHeaders()::set);
            return execution.execute(request, body);
        });
    }
}
