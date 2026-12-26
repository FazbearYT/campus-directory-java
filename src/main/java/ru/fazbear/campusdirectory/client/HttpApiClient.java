package ru.fazbear.campusdirectory.client;

import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import ru.fazbear.campusdirectory.api.ContactDto;
import ru.fazbear.campusdirectory.trie.TrieNodeSnapshot;

public final class HttpApiClient implements ApiClient {
    private static final String CONTACTS = "/api/contacts";
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(3);
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build();
    private final ObjectMapper json = new ObjectMapper();
    private final URI server;
    private final Duration timeout;

    public HttpApiClient(URI server) {
        this(server, Duration.ofSeconds(30));
    }

    HttpApiClient(URI server, Duration timeout) {
        this.server = server;
        this.timeout = timeout;
    }

    @Override
    public List<ContactDto> findAll() throws IOException {
        return List.of(get(CONTACTS, ContactDto[].class));
    }

    @Override
    public ContactDto findById(long id) throws IOException {
        return get(CONTACTS + "/" + id, ContactDto.class);
    }

    @Override
    public List<ContactDto> findByName(String name) throws IOException {
        return List.of(get(CONTACTS + "?name=" + encode(name), ContactDto[].class));
    }

    @Override
    public List<ContactDto> autocomplete(String prefix) throws IOException {
        return List.of(get(CONTACTS + "/search?prefix=" + encode(prefix), ContactDto[].class));
    }

    @Override
    public int countByPrefix(String prefix) throws IOException {
        return get(CONTACTS + "/count?prefix=" + encode(prefix), Integer.class);
    }

    @Override
    public ContactDto create(ContactDto contact) throws IOException {
        var request = request(CONTACTS).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(contact)));
        return readJson(send(request), ContactDto.class);
    }

    @Override
    public ContactDto update(ContactDto contact) throws IOException {
        var request = request(CONTACTS + "/" + contact.id()).header("Content-Type", "application/json")
                .PUT(HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(contact)));
        return readJson(send(request), ContactDto.class);
    }

    @Override
    public void deleteContacts(int count) throws IOException {
        send(request("/delete?count=" + count).DELETE());
    }

    @Override
    public TrieNodeSnapshot getTree() throws IOException {
        return get(CONTACTS + "/tree", TrieNodeSnapshot.class);
    }

    @Override
    public long getRevision() throws IOException {
        return get(CONTACTS + "/revision", Long.class);
    }

    @Override
    public byte[] exportContacts(String format, int version) throws IOException {
        return send(request("/api/export?format=" + encode(format) + "&version=" + version)
                .POST(HttpRequest.BodyPublishers.noBody()));
    }

    @Override
    public void importContacts(String format, byte[] bytes) throws IOException {
        send(request("/api/import?format=" + encode(format))
                .header("Content-Type", "application/octet-stream")
                .POST(HttpRequest.BodyPublishers.ofByteArray(bytes)));
    }

    private String encode(String text) {
        return URLEncoder.encode(text, StandardCharsets.UTF_8);
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(server.resolve(path)).timeout(timeout);
    }

    private <T> T get(String path, Class<T> type) throws IOException {
        return readJson(send(request(path).GET()), type);
    }

    private <T> T readJson(byte[] bytes, Class<T> type) throws IOException {
        try {
            T value = json.readValue(bytes, type);
            if (value == null) {
                throw new IOException("Сервер вернул пустой результат");
            }
            return value;
        } catch (JsonProcessingException error) {
            throw new IOException("Сервер вернул некорректные данные", error);
        }
    }

    private byte[] send(HttpRequest.Builder request) throws IOException {
        HttpResponse<byte[]> response;
        try {
            response = http.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
        } catch (HttpTimeoutException error) {
            throw new IOException("Истекло время ожидания ответа сервера", error);
        } catch (ConnectException error) {
            throw new IOException("Нет соединения с " + server + ". Запустите сервер и нажмите «Обновить».", error);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IOException("Запрос прерван", error);
        } catch (IOException error) {
            throw new IOException("Соединение с сервером прервано", error);
        }
        if (response.statusCode() >= 300) {
            String detail = "Ошибка запроса";
            if (response.headers().firstValue("Content-Type").orElse("").startsWith("application/problem+json")) {
                detail = readJson(response.body(), com.fasterxml.jackson.databind.JsonNode.class)
                        .path("detail").asText(detail);
            }
            throw new IOException("HTTP " + response.statusCode() + ": " + detail);
        }
        return response.body();
    }

    @Override
    public void close() {
        http.shutdownNow();
    }
}
