package ru.fazbear.campusdirectory.api;

import java.util.Objects;

import ru.fazbear.campusdirectory.io.ContactData;
import ru.fazbear.campusdirectory.model.Contact;
import ru.fazbear.campusdirectory.model.ContactType;

public record ContactDto(Long id, ContactType type, String name, String phone, String email,
                         String organization, String position, int extension, String note, boolean favorite) {
    public static ContactDto from(Long id, Contact contact) {
        ContactData data = ContactData.from(contact);
        return new ContactDto(id, data.type(), data.name(), data.phone(), data.email(),
                data.organization(), data.position(), data.extension(), data.note(), data.favorite());
    }

    public Contact toContact() {
        if (type == null || name == null || phone == null) {
            throw new IllegalArgumentException("Укажите тип, имя и телефон контакта");
        }
        return new ContactData(type, name, phone, Objects.requireNonNullElse(email, ""),
                Objects.requireNonNullElse(organization, ""), Objects.requireNonNullElse(position, ""),
                extension, Objects.requireNonNullElse(note, ""), favorite).toContact();
    }
}
