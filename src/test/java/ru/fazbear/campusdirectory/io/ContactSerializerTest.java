package ru.fazbear.campusdirectory.io;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import ru.fazbear.campusdirectory.model.Contact;
import ru.fazbear.campusdirectory.model.CorporateContact;
import ru.fazbear.campusdirectory.model.EmergencyContact;
import ru.fazbear.campusdirectory.model.PersonalContact;
import ru.fazbear.campusdirectory.service.ContactFileService;
import ru.fazbear.campusdirectory.service.ContactGenerator;
import ru.fazbear.campusdirectory.service.ContactValidationException;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ContactSerializerTest {
    @TempDir
    Path temporary;

    static Stream<Serializer<ContactArchive>> serializers() {
        return Stream.of(new JsonContactSerializer(), new BinaryContactSerializer());
    }

    @ParameterizedTest
    @MethodSource("serializers")
    void exportsGeneratedDataForEachSchema(Serializer<ContactArchive> serializer) throws IOException {
        var generator = new ContactGenerator();
        for (int version = 1; version <= ContactArchive.CURRENT_VERSION; version++) {
            var generated = generator.generate(2, version, () -> false, completed -> { });
            var archive = ContactArchive.from(List.of(generated)).downgradeTo(version);
            Path file = temporary.resolve("generated-v" + version + "." + serializer.format());
            serializer.save(archive, file);
            var loaded = serializer.load(file);
            assertEquals(version, loaded.version());
            assertEquals(version == 1 ? null : "Позвонить утром", loaded.contacts().getFirst().note());
            assertEquals(version == 3 ? Boolean.TRUE : null, loaded.contacts().getFirst().favorite());
            assertEquals(version == 3 ? Boolean.FALSE : null, loaded.contacts().getLast().favorite());
            assertEquals(version >= 2 ? "Позвонить утром" : "", generated[0].getNote());
            assertEquals(version >= 3, generated[0].isFavorite());
        }
    }

    private List<Contact> referenceContacts() {
        return List.of(
                new PersonalContact("Анна Ёлкина", "+7 900 100-20-30", "anna@example.org", ""),
                new CorporateContact("Борис Иванов", "+7 383 100-20-30", "boris@example.org",
                        "НГТУ \"НЭТИ\"; корпус 1", "Инженер", 123),
                new EmergencyContact("Диспетчерская", "112", "", "Университет"),
                new PersonalContact("Анна Ёлкина", "456", "", ""));
    }

    private Path copyTestFile(String name) throws Exception {
        Path copy = temporary.resolve(name);
        try (var input = getClass().getResourceAsStream("/serialization/" + name)) {
            Files.copy(input, copy);
        }
        return copy;
    }

    @ParameterizedTest
    @MethodSource("serializers")
    void loadsIndependentReferenceFileWithEverySubtype(Serializer<ContactArchive> serializer) throws Exception {
        ContactArchive legacy = serializer.load(copyTestFile("contacts." + serializer.format()));
        assertEquals(ContactArchive.from(referenceContacts()), legacy.migrateToCurrent());
    }

    @ParameterizedTest
    @MethodSource("serializers")
    void migratesV2WithoutLosingNote(Serializer<ContactArchive> serializer) throws Exception {
        ContactArchive versionTwo = serializer.load(copyTestFile("contacts-v2." + serializer.format()));
        var expected = new PersonalContact("Анна", "123", "", "", "Позвонить утром", false);
        assertEquals(ContactArchive.from(List.of(expected)), versionTwo.migrateToCurrent());
    }

    @ParameterizedTest
    @MethodSource("serializers")
    void downgradeToV2KeepsNoteAndDropsFavorite(Serializer<ContactArchive> serializer) throws Exception {
        var contact = new PersonalContact("Анна", "123", "", "", "Позвонить утром", true);
        Path file = temporary.resolve("export." + serializer.format());
        serializer.save(ContactArchive.from(List.of(contact)).downgradeTo(2), file);
        if ("json".equals(serializer.format())) {
            var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
            assertEquals(mapper.readTree(copyTestFile("contacts-v2.json").toFile()), mapper.readTree(file.toFile()));
        } else {
            assertArrayEquals(Files.readAllBytes(copyTestFile("contacts-v2.bin")), Files.readAllBytes(file));
        }
    }

    @ParameterizedTest
    @MethodSource("serializers")
    void downgradeToV1WritesLab3Schema(Serializer<ContactArchive> serializer) throws Exception {
        var contacts = new java.util.ArrayList<>(referenceContacts());
        contacts.set(0, new PersonalContact("Анна Ёлкина", "+7 900 100-20-30", "anna@example.org",
                "", "Позвонить утром", true));
        Path file = temporary.resolve("export." + serializer.format());
        serializer.save(ContactArchive.from(contacts).downgradeTo(1), file);
        if ("json".equals(serializer.format())) {
            var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
            assertEquals(mapper.readTree(copyTestFile("contacts.json").toFile()), mapper.readTree(file.toFile()));
        } else {
            assertArrayEquals(Files.readAllBytes(copyTestFile("contacts.bin")), Files.readAllBytes(file));
        }
    }

    @ParameterizedTest
    @MethodSource("serializers")
    void invalidNoteIsReportedDuringV2Import(Serializer<ContactArchive> serializer) throws Exception {
        var contact = new PersonalContact("Анна", "123", "", "", "Первая\nВторая", false);
        Path file = temporary.resolve("invalid-note." + serializer.format());
        serializer.save(ContactArchive.from(List.of(contact)).downgradeTo(2), file);
        var error = assertThrows(ContactValidationException.class, () -> new ContactFileService().load(
                serializer, file, () -> false, completed -> { }));
        assertTrue(error.getMessage().contains("Заметка"));
    }

    @ParameterizedTest
    @MethodSource("serializers")
    void roundtripPreservesEveryFieldOrderAndDuplicate(Serializer<ContactArchive> serializer) throws Exception {
        var contacts = new java.util.ArrayList<>(referenceContacts());
        contacts.add(new EmergencyContact("Пожарная охрана", "101", "", "МЧС", "Круглосуточно", true));
        contacts.add(contacts.getFirst());
        ContactArchive archive = ContactArchive.from(contacts);
        Path file = temporary.resolve("roundtrip." + serializer.format());
        serializer.save(archive, file);
        assertEquals(archive, serializer.load(file));
    }

    @ParameterizedTest
    @MethodSource("serializers")
    void emptyArchiveReplacesAnExistingFile(Serializer<ContactArchive> serializer) throws Exception {
        Path file = copyTestFile("contacts." + serializer.format());
        var empty = ContactArchive.from(List.of());
        serializer.save(empty, file);
        assertEquals(empty, serializer.load(file));
    }

    @ParameterizedTest
    @MethodSource("serializers")
    void preservesStringsLongerThanWriteUtfLimit(Serializer<ContactArchive> serializer) throws Exception {
        var archive = ContactArchive.from(List.of(new PersonalContact("Анна", "123", "", "я".repeat(40_000))));
        Path file = temporary.resolve("large." + serializer.format());
        serializer.save(archive, file);
        assertEquals(archive, serializer.load(file));
    }

    @ParameterizedTest
    @MethodSource("serializers")
    void rebuildsSearchableTrieAndKeepsEmergencyReadOnly(Serializer<ContactArchive> serializer) throws Exception {
        var directory = new ContactFileService().load(serializer, copyTestFile("contacts." + serializer.format()),
                () -> false, completed -> { });
        assertEquals(4, directory.size());
        assertEquals(2, directory.countByPrefix("АННА"));
        assertEquals(2, directory.findByName("анна ёлкина").size());
        assertThrows(IllegalArgumentException.class, () -> directory.remove(directory.findFirstByName("Диспетчерская")));
    }

    @ParameterizedTest
    @MethodSource("serializers")
    void reportsMissingFile(Serializer<ContactArchive> serializer) {
        assertThrows(IOException.class, () -> serializer.load(temporary.resolve("missing")));
    }

    @ParameterizedTest
    @MethodSource("serializers")
    void rejectsEmptyFile(Serializer<ContactArchive> serializer) throws Exception {
        Path file = Files.createFile(temporary.resolve("empty"));
        assertThrows(IOException.class, () -> serializer.load(file));
    }

    @ParameterizedTest
    @MethodSource("serializers")
    void rejectsTruncatedReferenceFile(Serializer<ContactArchive> serializer) throws Exception {
        Path file = copyTestFile("contacts." + serializer.format());
        byte[] bytes = Files.readAllBytes(file);
        Files.write(file, java.util.Arrays.copyOf(bytes, bytes.length / 2));
        assertThrows(IOException.class, () -> serializer.load(file));
    }

    @ParameterizedTest
    @MethodSource("serializers")
    void rejectsFutureVersion(Serializer<ContactArchive> serializer) throws Exception {
        assertThrows(IOException.class, () -> serializer.load(copyTestFile("future." + serializer.format())));
    }

    @ParameterizedTest
    @MethodSource("serializers")
    void invalidContactFailsBeforePublishingNewDirectory(Serializer<ContactArchive> serializer) throws Exception {
        assertThrows(ContactValidationException.class, () -> new ContactFileService().load(serializer,
                copyTestFile("invalid-contact." + serializer.format()), () -> false, completed -> { }));
    }

    @ParameterizedTest
    @MethodSource("serializers")
    void cancellationAtFinalProgressDoesNotReturnReplacement(Serializer<ContactArchive> serializer) throws Exception {
        var cancelled = new AtomicBoolean();
        assertThrows(CancellationException.class, () -> new ContactFileService().load(serializer,
                copyTestFile("contacts." + serializer.format()), cancelled::get, completed -> cancelled.set(true)));
    }

    @ParameterizedTest
    @MethodSource("serializers")
    void alreadyCancelledImportDoesNotReadTheFile(Serializer<ContactArchive> serializer) {
        assertThrows(CancellationException.class, () -> new ContactFileService().load(serializer,
                temporary.resolve("missing"), () -> true, completed -> { }));
    }

    @Test
    void reportsBrokenJsonFixture() throws Exception {
        assertThrows(IOException.class, () -> new JsonContactSerializer().load(copyTestFile("broken.json")));
    }

    @ParameterizedTest
    @MethodSource("serializers")
    void appendingDataIsRejected(Serializer<ContactArchive> serializer) throws Exception {
        Path file = copyTestFile("contacts." + serializer.format());
        Files.writeString(file, "{}", java.nio.file.StandardOpenOption.APPEND);
        assertThrows(IOException.class, () -> serializer.load(file));
    }

    @ParameterizedTest
    @MethodSource("serializers")
    void failedSaveDoesNotLeaveTemporaryFiles(Serializer<ContactArchive> serializer) throws Exception {
        Path target = Files.createDirectory(temporary.resolve("occupied"));
        Files.writeString(target.resolve("keep"), "keep");
        assertThrows(IOException.class, () -> serializer.save(ContactArchive.from(referenceContacts()), target));
        try (var paths = Files.list(temporary)) {
            assertEquals(List.of(target), paths.toList());
        }
        assertEquals("keep", Files.readString(target.resolve("keep")));
    }

    @Test
    void failedAtomicWritePreservesPreviousFile() throws Exception {
        Path file = copyTestFile("contacts.json");
        byte[] previous = Files.readAllBytes(file);
        assertThrows(IOException.class, () -> AtomicFile.write(file, temporaryFile -> {
            Files.writeString(temporaryFile, "partial");
            throw new IOException("Запись прервана");
        }));
        assertArrayEquals(previous, Files.readAllBytes(file));
        try (var paths = Files.list(temporary)) {
            assertEquals(List.of(file), paths.toList());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "null", "{}", "{\"contacts\":[]}", "{\"version\":1,\"contacts\":[]}", "{\"schema_version\":1}", "{\"schema_version\":1,\"contacts\":null}",
            "{\"schema_version\":1,\"contacts\":[null]}", "{\"schema_version\":1,\"contacts\":[],\"extra\":0}",
            "{\"schema_version\":1,\"schema_version\":1,\"contacts\":[]}", "{\"schema_version\":\"1\",\"contacts\":[]}",
            "{\"schema_version\":1.5,\"contacts\":[]}", "{\"schema_version\":null,\"contacts\":[]}"
    })
    void rejectsInvalidJsonEnvelope(String contents) throws Exception {
        Path file = temporary.resolve("invalid.json");
        Files.writeString(file, contents);
        assertThrows(IOException.class, () -> new JsonContactSerializer().load(file));
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing-name", "null-name", "unknown-type", "missing-extension", "fractional-extension"})
    void rejectsMalformedJsonContact(String mutation) throws Exception {
        String json = Files.readString(copyTestFile("contacts.json"));
        json = switch (mutation) {
            case "missing-name" -> json.replace("\"name\":\"Анна Ёлкина\",", "");
            case "null-name" -> json.replace("\"name\":\"Анна Ёлкина\"", "\"name\":null");
            case "unknown-type" -> json.replace("PERSONAL", "UNKNOWN");
            case "missing-extension" -> json.replace(",\"extension\":123", "");
            case "fractional-extension" -> json.replace("\"extension\":123", "\"extension\":1.5");
            default -> throw new AssertionError(mutation);
        };
        Path file = temporary.resolve("invalid.json");
        Files.writeString(file, json);
        assertThrows(IOException.class, () -> new JsonContactSerializer().load(file));
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"note\":123", "\"note\":\"\"", "\"note\":\"\",\"favorite\":\"true\""})
    void rejectsMalformedFieldsInV3Json(String fields) throws Exception {
        Path file = temporary.resolve("invalid-v3.json");
        Files.writeString(file, """
                {"schema_version":3,"contacts":[{"type":"PERSONAL","name":"Анна","phone":"123",
                "email":"","organization":"","position":"","extension":0,%s}]}
                """.formatted(fields));
        assertThrows(IOException.class, () -> new JsonContactSerializer().load(file));
    }

    @Test
    void rejectsInvalidFavoriteByteInV3Binary() throws Exception {
        Path file = temporary.resolve("invalid-v3.bin");
        var serializer = new BinaryContactSerializer();
        serializer.save(ContactArchive.from(List.of(new PersonalContact("Анна", "123", "", ""))), file);
        byte[] bytes = Files.readAllBytes(file);
        bytes[bytes.length - 1] = 2;
        Files.write(file, bytes);
        assertThrows(IOException.class, () -> serializer.load(file));
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 4, 8, 12})
    void rejectsInvalidBinaryHeaderOrLength(int offset) throws Exception {
        Path file = copyTestFile("contacts.bin");
        byte[] bytes = Files.readAllBytes(file);
        ByteBuffer.wrap(bytes).putInt(offset, -1);
        Files.write(file, bytes);
        assertThrows(IOException.class, () -> new BinaryContactSerializer().load(file));
    }

    @Test
    void rejectsMalformedUtf8InBinaryFile() throws Exception {
        Path file = copyTestFile("contacts.bin");
        byte[] bytes = Files.readAllBytes(file);
        bytes[16] = (byte) 0xff;
        Files.write(file, bytes);
        assertThrows(IOException.class, () -> new BinaryContactSerializer().load(file));
    }

    @Test
    void archiveIsAnImmutableSnapshot() {
        var source = new java.util.ArrayList<>(ContactArchive.from(referenceContacts()).contacts());
        var archive = new ContactArchive(ContactArchive.CURRENT_VERSION, source);
        source.clear();
        assertEquals(4, archive.contacts().size());
        assertThrows(UnsupportedOperationException.class, () -> archive.contacts().clear());
        assertTrue(archive.contacts().stream().anyMatch(data -> data.type().name().equals("EMERGENCY")));
    }
}
