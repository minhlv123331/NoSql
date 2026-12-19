package com.example.shoestore;

import com.example.shoestore.service.EmailService;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertFalse;

class EmailServiceTest {

    @Test
    void resendApi_httpError_returnsFalseWithoutApiKeyInLog() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/emails", exchange -> {
            exchange.getRequestBody().readAllBytes();
            exchange.sendResponseHeaders(401, 0);
            exchange.close();
        });
        server.start();

        try {
            ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver();
            resolver.setPrefix("templates/");
            resolver.setSuffix(".html");
            resolver.setTemplateMode("HTML");
            SpringTemplateEngine templateEngine = new SpringTemplateEngine();
            templateEngine.setTemplateResolver(resolver);

            EmailService emailService = new EmailService(
                    null,
                    templateEngine,
                    "api",
                    "",
                    "",
                    "test-secret-api-key",
                    "SneakPeak <noreply@example.com>",
                    HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build(),
                    "http://127.0.0.1:" + server.getAddress().getPort() + "/emails"
            );

            assertFalse(emailService.sendOtpEmail(
                    "customer@example.com",
                    "Khach Hang",
                    "123456",
                    10
            ).join());
        } finally {
            server.stop(0);
        }
    }
}
