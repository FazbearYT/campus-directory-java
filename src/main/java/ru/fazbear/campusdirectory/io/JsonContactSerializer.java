package ru.fazbear.campusdirectory.io;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.cfg.CoercionAction;
import com.fasterxml.jackson.databind.cfg.CoercionInputShape;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.type.LogicalType;

public final class JsonContactSerializer implements Serializer<ContactArchive> {
    private final JsonMapper mapper = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES,
                    DeserializationFeature.FAIL_ON_NUMBERS_FOR_ENUMS,
                    DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS)
            .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
            .withCoercionConfig(LogicalType.Textual, config -> config
                    .setCoercion(CoercionInputShape.Integer, CoercionAction.Fail)
                    .setCoercion(CoercionInputShape.Float, CoercionAction.Fail)
                    .setCoercion(CoercionInputShape.Boolean, CoercionAction.Fail))
            .build();

    @Override
    public String format() {
        return "json";
    }

    @Override
    public void save(ContactArchive data, Path file) throws IOException {
        JsonArchive archive = data.version() == 1
                ? new JsonArchive(1, null, data.contacts())
                : new JsonArchive(null, data.version(), data.contacts());
        AtomicFile.write(file, temporary -> mapper.writerWithDefaultPrettyPrinter()
                .writeValue(temporary.toFile(), archive));
    }

    @Override
    public ContactArchive load(Path file) throws IOException {
        JsonArchive archive = mapper.readValue(file.toFile(), JsonArchive.class);
        if (archive == null) {
            throw new IOException("Вместо архива указан null");
        }
        Integer version = archive.schemaVersion() == null ? archive.version() : archive.schemaVersion();
        if (version == null || archive.version() != null && archive.schemaVersion() != null) {
            throw new IOException("В JSON должен быть один заголовок версии");
        }
        if (archive.contacts() == null || archive.contacts().contains(null)) {
            throw new IOException("Некорректный список контактов");
        }
        try {
            ContactArchive result = new ContactArchive(version, archive.contacts());
            if (archive.version() != null && version != 1) {
                throw new IOException("Для версии " + version + " требуется заголовок schema_version");
            }
            return result;
        } catch (IllegalArgumentException error) {
            throw new IOException(error.getMessage(), error);
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private record JsonArchive(Integer version, @JsonProperty("schema_version") Integer schemaVersion,
                               List<ContactData> contacts) {
    }
}
