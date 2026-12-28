package com.hope.trading.trading_core.security;

import com.hope.trading.trading_core.dto.UserDto;
import com.hope.trading.trading_core.helper.Role;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** An internal failure must not look like a missing permission. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties =
        "security.jwt.secret=YWFhYWFhYWFhYWFhYWFhYWFhYWFhYWFhYWFhYWFhYWFhYWFhYWFhYWFhYWFhYWFh")
@ActiveProfiles("test")
@Import(InternalErrorStatusTest.FailingController.class)
class InternalErrorStatusTest {

    @Value("${local.server.port}")
    private int port;

    @Autowired
    private JwtServiceImpl jwtService;

    @Test
    void anInternalFailureOfAnAuthenticatedRequestIsReportedAs500() throws Exception {
        HttpResponse<String> response = get("/test/internal-failure", token());

        assertThat(response.statusCode()).isEqualTo(500);
        assertThat(response.body()).doesNotContain("sensitive detail");
    }

    @Test
    void anonymousRequestsStayRefused() throws Exception {
        assertThat(get("/test/internal-failure", null).statusCode()).isIn(401, 403);
        assertThat(get("/error", null).statusCode()).isIn(401, 403);
    }

    private HttpResponse<String> get(String path, String token) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
        if (token != null) request.header("Authorization", "Bearer " + token);
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        }
    }

    private String token() {
        UserDto user = new UserDto();
        user.setUserId(UUID.randomUUID());
        user.setUsername("trader");
        user.setEmail("trader@example.com");
        user.setRole(Role.ROLE_USER);
        return jwtService.generateToken(user);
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
