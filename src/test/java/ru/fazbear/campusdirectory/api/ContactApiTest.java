package ru.fazbear.campusdirectory.api;

import java.net.URI;
import java.net.http.*;
import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;

import ru.fazbear.campusdirectory.DirectoryServer;
import ru.fazbear.campusdirectory.client.HttpApiClient;
import ru.fazbear.campusdirectory.model.EmergencyContact;
import ru.fazbear.campusdirectory.model.PersonalContact;
import ru.fazbear.campusdirectory.service.ContactDirectory;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

class ContactApiTest {
    private static final String CONTACTS = "/api/contacts";
    private static final String ANNA = """
            {"type":"PERSONAL","name":"Анна","phone":"123"}
            """;
    private static final HttpClient http = HttpClient.newHttpClient();
    private static final ObjectMapper json = new ObjectMapper();
    private static ServletWebServerApplicationContext server;
    private static ContactDirectory directory;
    private static URI address;

    @BeforeAll
    static void startServer() {
        server = (ServletWebServerApplicationContext) new SpringApplicationBuilder(DirectoryServer.class)
                .headless(false).run("--server.port=0");
        address = URI.create("http://127.0.0.1:" + server.getWebServer().getPort());
        directory = server.getBean(ContactDirectory.class);
    }

    @AfterAll
    static void stopServer() {
        server.close();
        http.close();
    }

    @BeforeEach
    void clearDirectory() {
        directory.replaceAll(List.of());
    }

    private HttpResponse<byte[]> send(String method, String path, byte[] body) throws Exception {
        var request = HttpRequest.newBuilder(address.resolve(path))
                .header("Content-Type", "application/json")
                .method(method, HttpRequest.BodyPublishers.ofByteArray(body)).build();
        return http.send(request, HttpResponse.BodyHandlers.ofByteArray());
    }

    private JsonNode get(String path) throws Exception {
        var response = send("GET", path, new byte[0]);
        assertEquals(200, response.statusCode(), new String(response.body(), UTF_8));
        return json.readTree(response.body());
    }

    private String create(String body) throws Exception {
        var response = send("POST", CONTACTS, body.getBytes(UTF_8));
        assertEquals(201, response.statusCode(), new String(response.body(), UTF_8));
        return response.headers().firstValue("Location").orElseThrow();
    }

    private JsonNode checkProblem(int status, HttpResponse<byte[]> response) throws Exception {
        assertEquals(status, response.statusCode());
        assertTrue(response.headers().firstValue("Content-Type").orElseThrow().startsWith("application/problem+json"));
        JsonNode problem = json.readTree(response.body());
        assertEquals(status, problem.get("status").asInt());
        return problem;
    }

    @Test
    void clientEditsContactByItsOriginalId() throws Exception {
        try (var client = new HttpApiClient(address)) {
            var first = client.create(ContactDto.from(null, new PersonalContact("А + Б & В", "123", "", "")));
            var edited = ContactDto.from(first.id(), new PersonalContact("Галина", "456", "", ""));
            client.update(edited);
            assertEquals(edited, client.findById(first.id()));
        }
    }

    @Test
    void clientEncodesSpecialCharactersInSearch() throws Exception {
        try (var client = new HttpApiClient(address)) {
            String name = "А + Б & В?#";
            var saved = client.create(ContactDto.from(null, new PersonalContact(name, "123", "", "")));
            assertEquals(List.of(saved), client.findByName(name));
            assertEquals(1, client.countByPrefix("А + Б &"));
            assertEquals(List.of(saved), client.autocomplete("А + Б &"));
            assertEquals(1, client.getTree().subtreeContactCount());
        }
    }

    @Test
    void clientShowsServerMessageAfterDeletion() throws Exception {
        try (var client = new HttpApiClient(address)) {
            var saved = client.create(ContactDto.from(null, new PersonalContact("Анна", "123", "", "")));
            client.deleteContacts(1);
            var error = assertThrows(java.io.IOException.class, () -> client.findById(saved.id()));
            assertTrue(error.getMessage().contains("404"));
            assertTrue(error.getMessage().contains("не найден"));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"json", "bin"})
    void clientImportsDowngradedArchive(String format) throws Exception {
        try (var client = new HttpApiClient(address)) {
            var original = new PersonalContact("Анна", "123", "", "", "Заметка", true);
            client.create(ContactDto.from(null, original));
            byte[] archive = client.exportContacts(format, 2);
            client.importContacts(format, archive);
            var restored = client.findAll().getFirst();
            assertEquals("Заметка", restored.note());
            assertFalse(restored.favorite());
        }
    }

    @Test
    void locationPointsToNewContact() throws Exception {
        assertEquals("Анна", get(create(ANNA)).get("name").asText());
    }

    @Test
    void renameKeepsIdAndLeavesNamesakeAlone() throws Exception {
        String first = create(ANNA);
        String second = create(ANNA.replace("123", "456"));
        var result = send("PUT", second, ANNA.replace("Анна", "Вера").getBytes(UTF_8));
        assertEquals(200, result.statusCode());
        assertEquals("Вера", get(second).get("name").asText());
        assertEquals("Анна", get(first).get("name").asText());
    }

    @Test
    void concurrentRenamesKeepOneEntry() throws Exception {
        String location = create(ANNA);
        var request = HttpRequest.newBuilder(address.resolve(location)).header("Content-Type", "application/json");
        var first = request.PUT(HttpRequest.BodyPublishers.ofString(ANNA.replace("Анна", "Вера"))).build();
        var second = request.PUT(HttpRequest.BodyPublishers.ofString(ANNA.replace("Анна", "Ирина"))).build();
        var firstResponse = http.sendAsync(first, HttpResponse.BodyHandlers.discarding());
        var secondResponse = http.sendAsync(second, HttpResponse.BodyHandlers.discarding());
        assertEquals(200, firstResponse.get().statusCode());
        assertEquals(200, secondResponse.get().statusCode());
        assertEquals(1, get(CONTACTS).size());
        assertTrue(List.of("Вера", "Ирина").contains(get(location).get("name").asText()));
    }

    @Test
    void filtersBySeveralFields() throws Exception {
        create(ANNA);
        create(ANNA.replace("123", "456"));
        assertEquals(1, get(CONTACTS + "?name=анна&phone=456&favorite=false").size());
    }

    @Test
    void searchIncludesLongerNames() throws Exception {
        create(ANNA);
        create(ANNA.replace("Анна", "Аннабель"));
        assertEquals(2, get(CONTACTS + "/search?prefix=Анна").size());
    }

    @Test
    void countUsesPrefix() throws Exception {
        create(ANNA);
        create(ANNA.replace("Анна", "Вера"));
        assertEquals(1, get(CONTACTS + "/count?prefix=ан").asInt());
    }

    @Test
    void bulkDeleteRemovesExactlyTheRequestedEditableContacts() throws Exception {
        directory.replaceAll(List.of(new EmergencyContact("Аварийный", "112", "", "НГТУ")));
        create(ANNA);
        create(ANNA.replace("Анна", "Вера"));
        String remaining = create(ANNA.replace("Анна", "Яна"));

        var response = send("DELETE", "/delete?count=2", new byte[0]);

        assertEquals(204, response.statusCode());
        assertEquals(0, response.body().length);
        assertEquals(2, get(CONTACTS).size());
        assertEquals(1, get(CONTACTS + "?type=EMERGENCY").size());
        assertEquals("Яна", get(remaining).get("name").asText());
    }

    @ParameterizedTest
    @ValueSource(strings = {"?count=2", "?count=0", "?count=-1", "?count=abc", ""})
    void invalidBulkDeleteLeavesDirectoryUntouched(String query) throws Exception {
        directory.replaceAll(List.of(new EmergencyContact("Аварийный", "112", "", "НГТУ")));
        create(ANNA);
        var before = get(CONTACTS);

        checkProblem(400, send("DELETE", "/delete" + query, new byte[0]));

        assertEquals(before, get(CONTACTS));
    }

    @Test
    void deletedContactIsNotFound() throws Exception {
        String location = create(ANNA);
        assertEquals(204, send("DELETE", location, new byte[0]).statusCode());
        checkProblem(404, send("GET", location, new byte[0]));
    }

    @Test
    void legacyArchiveMigratesOnImport() throws Exception {
        try (var file = getClass().getResourceAsStream("/serialization/contacts.json")) {
            assertEquals(204, send("POST", "/api/import", file.readAllBytes()).statusCode());
        }
        JsonNode contact = get(CONTACTS + "?type=CORPORATE&extension=123").get(0);
        assertEquals("", contact.get("note").asText());
        assertFalse(contact.get("favorite").asBoolean());
    }

    @Test
    void invalidFilterReturnsProblem() throws Exception {
        checkProblem(400, send("GET", CONTACTS + "?extension=abc", new byte[0]));
    }

    @Test
    void brokenImportPreservesDirectory() throws Exception {
        String location = create(ANNA);
        checkProblem(400, send("POST", "/api/import", "{".getBytes(UTF_8)));
        assertEquals("Анна", get(location).get("name").asText());
    }

    @Test
    void repeatedIdIsAConflict() throws Exception {
        String location = create(ANNA);
        checkProblem(409, send("POST", CONTACTS, json.writeValueAsBytes(get(location))));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{", "{\"type\":\"PERSONAL\",\"name\":\" \",\"phone\":\"123\"}"})
    void invalidInputReturnsProblem(String body) throws Exception {
        checkProblem(400, send("POST", CONTACTS, body.getBytes(UTF_8)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"PUT", "DELETE"})
    void emergencyContactIsReadOnly(String method) throws Exception {
        directory.replaceAll(List.of(new EmergencyContact("Дежурный", "112", "", "НГТУ")));
        String location = CONTACTS + "/" + get(CONTACTS).get(0).get("id").asLong();
        checkProblem(422, send(method, location, ANNA.getBytes(UTF_8)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"json", "bin"})
    void exportCanBeImported(String format) throws Exception {
        create(ANNA);
        var archive = send("POST", "/api/export?format=" + format, new byte[0]);
        assertEquals(200, archive.statusCode());
        clearDirectory();
        assertEquals(204, send("POST", "/api/import?format=" + format, archive.body()).statusCode());
        assertEquals("Анна", get(CONTACTS).get(0).get("name").asText());
    }

    @ParameterizedTest
    @ValueSource(strings = {"json", "bin"})
    void futureVersionPreservesData(String format) throws Exception {
        String location = create(ANNA);
        try (var file = getClass().getResourceAsStream("/serialization/future." + format)) {
            var response = send("POST", "/api/import?format=" + format, file.readAllBytes());
            assertEquals("VERSION_TOO_NEW", checkProblem(400, response).get("code").asText());
        }
        assertEquals("Анна", get(location).get("name").asText());
    }
}
