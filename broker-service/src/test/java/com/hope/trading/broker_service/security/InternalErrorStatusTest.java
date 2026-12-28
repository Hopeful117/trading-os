package com.hope.trading.broker_service.security;

import static org.assertj.core.api.Assertions.assertThat;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** An internal failure must not look like an expired session: the web interface signs out on 401. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(InternalErrorStatusTest.FailingController.class)
class InternalErrorStatusTest {
    @Value("${local.server.port}")
    private int port;
    @Autowired
    private JwtSecurityProperties properties;

    @Test
    void anInternalFailureOfAnAuthenticatedRequestIsReportedAs500() throws Exception {
        HttpResponse<String> response = get("/test/internal-failure", token());

        assertThat(response.statusCode()).isEqualTo(500);
        assertThat(response.body()).doesNotContain("sensitive detail");
    }

    @Test
    void anonymousRequestsStayRefused() throws Exception {
        assertThat(get("/test/internal-failure", null).statusCode()).isEqualTo(401);
        assertThat(get("/error", null).statusCode()).isEqualTo(401);
    }

    private HttpResponse<String> get(String path, String token) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
        if (token != null) request.header("Authorization", "Bearer " + token);
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        }
    }

    private String token() {
        return Jwts.builder().issuer(properties.issuer()).subject(UUID.randomUUID().toString())
                .claim("username", "trader").claim("role", "ROLE_USER")
                .expiration(Date.from(Instant.now().plusSeconds(60)))
                .signWith(Keys.hmacShaKeyFor(Decoders.BASE64.decode(properties.secret()))).compact();
    }

    @TestConfiguration
    @RestController
    static class FailingController {
        @GetMapping("/test/internal-failure")
        String fail() {
            throw new IllegalStateException("sensitive detail");
        }
    }
}
