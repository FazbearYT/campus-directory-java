package ru.fazbear.campusdirectory.service;

public final class ReadOnlyContactException extends IllegalArgumentException {
    private static final long serialVersionUID = 1L;

    public ReadOnlyContactException() {
        super("Контакт доступен только для чтения");
    }
}
