package ru.fazbear.campusdirectory.api;

import ru.fazbear.campusdirectory.model.ContactType;

public record ContactFilter(ContactType type, String name, String phone, String email, String organization,
                            String position, Integer extension, String note, Boolean favorite) {
    boolean matches(ContactDto contact) {
        return (type == null || type == contact.type())
                && (favorite == null || favorite == contact.favorite())
                && (extension == null || extension == contact.extension())
                && matchesText(name, contact.name())
                && matchesText(phone, contact.phone())
                && matchesText(email, contact.email())
                && matchesText(organization, contact.organization())
                && matchesText(position, contact.position())
                && matchesText(note, contact.note());
    }

    private boolean matchesText(String filter, String value) {
        return filter == null || filter.strip().equalsIgnoreCase(value);
    }
}
