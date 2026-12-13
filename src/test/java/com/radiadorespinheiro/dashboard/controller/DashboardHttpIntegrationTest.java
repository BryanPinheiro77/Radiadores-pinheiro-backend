package com.radiadorespinheiro.dashboard.controller;

import com.radiadorespinheiro.auth.config.JwtUtil;
import com.radiadorespinheiro.user.domain.User;
import com.radiadorespinheiro.user.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.url=jdbc:h2:mem:dashboardhttptest;NON_KEYWORDS=VALUE",
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect"
})
@ActiveProfiles("test")
class DashboardHttpIntegrationTest {
    @LocalServerPort private int port;
    @Autowired private UserRepository userRepository;
    @Autowired private JwtUtil jwtUtil;

    @Test
    void shouldMeasureAuthenticatedColdAndWarmHttpRequests() throws Exception {
        userRepository.save(User.builder().name("Teste local").login("dashboard-http-test")
                .password("not-used-by-jwt-filter").active(true).build());
        LocalDate today = LocalDate.now();
        URI uri = URI.create("http://localhost:" + port + "/api/dashboard/summary?start=" + today + "&end=" + today);
        try (HttpClient client = HttpClient.newHttpClient()) {
            var unauthenticated = client.send(HttpRequest.newBuilder(uri).GET().build(), HttpResponse.BodyHandlers.ofString());
            assertThat(unauthenticated.statusCode()).isIn(401, 403);
            HttpRequest request = HttpRequest.newBuilder(uri)
                    .header("Authorization", "Bearer " + jwtUtil.generateToken("dashboard-http-test")).GET().build();
            String previousBody = null;
            for (String state : new String[]{"cold", "warm"}) {
                long started = System.nanoTime();
                var response = client.send(request, HttpResponse.BodyHandlers.ofString());
                double duration = (System.nanoTime() - started) / 1_000_000.0;
                assertThat(response.statusCode()).isEqualTo(200);
                String serverTiming = response.headers().firstValue("Server-Timing").orElseThrow();
                assertThat(serverTiming).matches("dashboard;dur=\\d+\\.\\d{2}");
                assertThat(response.body()).contains("\"monthlyChart\"", "\"currentMonthReport\"");
                if (previousBody != null) assertThat(response.body()).isEqualTo(previousBody);
                previousBody = response.body();
                System.out.printf(Locale.ROOT, "Authenticated HTTP %s: total=%.2fms %s%n", state, duration, serverTiming);
            }
            var reportRequest = HttpRequest.newBuilder(URI.create("http://localhost:" + port
                            + "/api/reports/summary?start=" + today + "&end=" + today))
                    .header("Authorization", request.headers().firstValue("Authorization").orElseThrow()).GET().build();
            var report = client.send(reportRequest, HttpResponse.BodyHandlers.ofString());
            assertThat(report.statusCode()).isEqualTo(200);
            assertThat(report.headers().firstValue("Server-Timing").orElseThrow()).matches("report;dur=\\d+\\.\\d{2}");
            assertThat(report.body()).contains("\"report\"", "\"categoryRevenue\"", "\"categoryExpenses\"", "\"categoryProfit\"");
            var cachedReport = client.send(reportRequest, HttpResponse.BodyHandlers.ofString());
            assertThat(cachedReport.statusCode()).isEqualTo(200);
            assertThat(cachedReport.body()).isEqualTo(report.body());
        }
    }
}
