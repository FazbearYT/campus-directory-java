package ru.fazbear.campusdirectory.api;

import java.io.IOException;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import ru.fazbear.campusdirectory.io.BinaryContactSerializer;
import ru.fazbear.campusdirectory.io.ContactArchive;
import ru.fazbear.campusdirectory.io.JsonContactSerializer;
import ru.fazbear.campusdirectory.io.Serializer;
import ru.fazbear.campusdirectory.service.ContactDirectory;

@RestController
@RequestMapping("/api")
public class ArchiveController {
    private final ContactDirectory directory;
    private final JsonContactSerializer json = new JsonContactSerializer();
    private final BinaryContactSerializer binary = new BinaryContactSerializer();

    public ArchiveController(ContactDirectory directory) {
        this.directory = directory;
    }

    @PostMapping("/export")
    public ResponseEntity<byte[]> exportContacts(
            @RequestParam String format, @RequestParam(required = false) Integer version
    ) throws IOException {
        var serializer = serializerFor(format);
        var archive = ContactArchive.from(directory.getAll());
        if (version != null) {
            archive = archive.downgradeTo(version);
        }
        byte[] responseBody = serializer.serialize(archive);
        MediaType contentType = serializer == json ? MediaType.APPLICATION_JSON : MediaType.APPLICATION_OCTET_STREAM;
        return ResponseEntity.ok()
                .contentType(contentType)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=contacts." + format)
                .body(responseBody);
    }

    @PostMapping("/import")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void importContacts(
            @RequestBody byte[] bytes,
            @RequestParam(required = false) String format,
            @RequestHeader(value = HttpHeaders.CONTENT_TYPE, defaultValue = "application/json") MediaType contentType
    ) throws IOException {
        if (format == null) {
            format = MediaType.APPLICATION_OCTET_STREAM.isCompatibleWith(contentType) ? "bin" : "json";
        }
        Serializer<ContactArchive> serializer = serializerFor(format);
        ContactArchive archive = serializer.deserialize(bytes);
        directory.importArchive(archive);
    }

    private Serializer<ContactArchive> serializerFor(String format) {
        return switch (format) {
            case "json" -> json;
            case "bin" -> binary;
            default -> throw new IllegalArgumentException("Выберите формат json или bin");
        };
    }
}
