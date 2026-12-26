package ru.fazbear.campusdirectory.client;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import ru.fazbear.campusdirectory.api.ContactDto;
import ru.fazbear.campusdirectory.model.PersonalContact;

import static org.junit.jupiter.api.Assertions.*;

class HttpApiClientTest {
    private HttpServer server;
    private URI address;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        address = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    private void respondWith(String text) {
        server.createContext("/api/contacts", exchange -> {
            try (exchange) {
                byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
    }

    @Test
    void createContactReadsSavedContactFromServerResponse() throws IOException {
        respondWith("""
                {"id":42,"type":"PERSONAL","name":"Анна Иванова","phone":"123"}
                """);
        ContactDto newContact = ContactDto.from(null, new PersonalContact("Анна", "123", "", ""));

        try (var client = new HttpApiClient(address)) {
            ContactDto savedContact = client.createContact(newContact);

            assertEquals(42L, savedContact.id());
            assertEquals("Анна Иванова", savedContact.name());
        }
    }

    @Test
    void sameClientReconnectsAfterServerRestarts() throws IOException {
        var socket = server.getAddress();
        server.stop(0);
        try (var client = new HttpApiClient(address)) {
            var error = assertThrows(IOException.class, client::findAll);
            assertTrue(error.getMessage().contains("Нет соединения"));
            server = HttpServer.create(socket, 0);
            respondWith("[]");
            server.start();
            assertTrue(client.findAll().isEmpty());
        }
    }

    @Test
    void reportsTimeout() {
        server.createContext("/api/contacts", exchange -> {
            try (exchange) {
                Thread.sleep(800);
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
            }
        });
        try (var client = new HttpApiClient(address, Duration.ofMillis(200))) {
            var error = assertThrows(IOException.class, client::findAll);
            assertTrue(error.getMessage().contains("время ожидания"));
        }
    }

    @Test
    void reportsBrokenResponse() {
        respondWith("not json");
        try (var client = new HttpApiClient(address)) {
            var error = assertThrows(IOException.class, client::findAll);
            assertTrue(error.getMessage().contains("некорректные данные"));
        }
    }

    @Test
    void reportsConnectionClosedBeforeResponse() {
        server.createContext("/api/contacts", exchange -> exchange.close());
        try (var client = new HttpApiClient(address)) {
            var error = assertThrows(IOException.class, client::findAll);
            assertTrue(error.getMessage().contains("прервано"));
        }
    }
}
