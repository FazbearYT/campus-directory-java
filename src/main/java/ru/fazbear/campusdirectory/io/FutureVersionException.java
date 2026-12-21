package ru.fazbear.campusdirectory.io;

public final class FutureVersionException extends IllegalArgumentException {
    private static final long serialVersionUID = 1L;

    public FutureVersionException(int version) {
        super("Версия файла " + version + " новее поддерживаемой версии " + ContactArchive.CURRENT_VERSION);
    }
}
