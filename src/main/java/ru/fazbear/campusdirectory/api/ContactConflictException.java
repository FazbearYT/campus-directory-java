package ru.fazbear.campusdirectory.api;

final class ContactConflictException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    ContactConflictException(String message) {
        super(message);
    }
}
