package ru.fazbear.campusdirectory.io;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public interface Serializer<T> {
    String format();

    byte[] serialize(T data) throws IOException;

    T deserialize(byte[] bytes) throws IOException;

    default void save(T data, Path file) throws IOException {
        AtomicFile.write(file, temporary -> Files.write(temporary, serialize(data)));
    }

    default T load(Path file) throws IOException {
        return deserialize(Files.readAllBytes(file));
    }
}
