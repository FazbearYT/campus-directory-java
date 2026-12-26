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
import com.fasterxml.jackson.databind.JsonNode;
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
        return getContactList(CONTACTS);
    }

    @Override
    public ContactDto findById(long id) throws IOException {
        byte[] responseBody = sendGetRequest(CONTACTS + "/" + id);
        return parseJsonResponse(responseBody, ContactDto.class);
    }

    @Override
    public List<ContactDto> findByName(String name) throws IOException {
        return getContactList(CONTACTS + "?name=" + encode(name));
    }

    @Override
    public List<ContactDto> autocomplete(String prefix) throws IOException {
        return getContactList(CONTACTS + "/search?prefix=" + encode(prefix));
    }

    @Override
    public int countByPrefix(String prefix) throws IOException {
        byte[] responseBody = sendGetRequest(CONTACTS + "/count?prefix=" + encode(prefix));
        return parseJsonResponse(responseBody, Integer.class);
    }

    @Override
    public ContactDto createContact(ContactDto contact) throws IOException {
        String requestJson = json.writeValueAsString(contact);
        HttpRequest request = newRequestBuilder(CONTACTS)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(requestJson))
                .build();

        HttpResponse<byte[]> response = sendAndReceive(request);
        byte[] responseBody = response.body();
        return parseJsonResponse(responseBody, ContactDto.class);
    }

    @Override
    public ContactDto updateContact(ContactDto contact) throws IOException {
        String requestJson = json.writeValueAsString(contact);
        HttpRequest request = newRequestBuilder(CONTACTS + "/" + contact.id())
                .header("Content-Type", "application/json")
                .PUT(HttpRequest.BodyPublishers.ofString(requestJson))
                .build();

        HttpResponse<byte[]> response = sendAndReceive(request);
        byte[] responseBody = response.body();
        return parseJsonResponse(responseBody, ContactDto.class);
    }

    @Override
    public void deleteContact(long id) throws IOException {
        HttpRequest request = newRequestBuilder(CONTACTS + "/" + id).DELETE().build();
        sendAndReceive(request);
    }

    @Override
    public TrieNodeSnapshot getTree() throws IOException {
        byte[] responseBody = sendGetRequest(CONTACTS + "/tree");
        return parseJsonResponse(responseBody, TrieNodeSnapshot.class);
    }

    @Override
    public long getRevision() throws IOException {
        byte[] responseBody = sendGetRequest(CONTACTS + "/revision");
        return parseJsonResponse(responseBody, Long.class);
    }

    @Override
    public byte[] exportContacts(String format, int version) throws IOException {
        String path = "/api/export?format=" + encode(format) + "&version=" + version;
        HttpRequest request = newRequestBuilder(path)
                .POST(HttpRequest.BodyPublishers.noBody())
                .build();
        HttpResponse<byte[]> response = sendAndReceive(request);
        return response.body();
    }

    @Override
    public void importContacts(String format, byte[] archive) throws IOException {
        HttpRequest request = newRequestBuilder("/api/import?format=" + encode(format))
                .header("Content-Type", "application/octet-stream")
                .POST(HttpRequest.BodyPublishers.ofByteArray(archive))
                .build();
        sendAndReceive(request);
    }

    private String encode(String text) {
        return URLEncoder.encode(text, StandardCharsets.UTF_8);
    }

    private HttpRequest.Builder newRequestBuilder(String path) {
        URI address = server.resolve(path);
        return HttpRequest.newBuilder(address).timeout(timeout);
    }

    private List<ContactDto> getContactList(String path) throws IOException {
        byte[] responseBody = sendGetRequest(path);
        ContactDto[] contacts = parseJsonResponse(responseBody, ContactDto[].class);
        return List.of(contacts);
    }

    private byte[] sendGetRequest(String path) throws IOException {
        HttpRequest request = newRequestBuilder(path).GET().build();
        HttpResponse<byte[]> response = sendAndReceive(request);
        return response.body();
    }

    private <T> T parseJsonResponse(byte[] responseBody, Class<T> resultType) throws IOException {
        try {
            T value = json.readValue(responseBody, resultType);
            if (value == null) {
                throw new IOException("Сервер вернул пустой результат");
            }
            return value;
        } catch (JsonProcessingException error) {
            throw new IOException("Сервер вернул некорректные данные", error);
        }
    }

    private HttpResponse<byte[]> sendAndReceive(HttpRequest request) throws IOException {
        HttpResponse<byte[]> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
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
            String detail = readErrorDetail(response);
            throw new IOException("HTTP " + response.statusCode() + ": " + detail);
        }
        return response;
    }

    private String readErrorDetail(HttpResponse<byte[]> response) throws IOException {
        String contentType = response.headers().firstValue("Content-Type").orElse("");
        if (!contentType.startsWith("application/problem+json")) {
            return "Ошибка запроса";
        }
        JsonNode problem = parseJsonResponse(response.body(), JsonNode.class);
        return problem.path("detail").asText("Ошибка запроса");
    }

    @Override
    public void close() {
        http.shutdownNow();
    }
}
