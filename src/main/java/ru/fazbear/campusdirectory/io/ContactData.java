package ru.fazbear.campusdirectory.io;

import java.util.Objects;

import com.fasterxml.jackson.annotation.JsonInclude;

import ru.fazbear.campusdirectory.model.Contact;
import ru.fazbear.campusdirectory.model.ContactType;
import ru.fazbear.campusdirectory.model.CorporateContact;
import ru.fazbear.campusdirectory.model.EmergencyContact;
import ru.fazbear.campusdirectory.model.PersonalContact;

public record ContactData(
        ContactType type, String name, String phone, String email,
        String organization, String position, int extension,
        @JsonInclude(JsonInclude.Include.NON_NULL) String note,
        @JsonInclude(JsonInclude.Include.NON_NULL) Boolean favorite
) {
    public ContactData {
        Objects.requireNonNull(type, "Поле type обязательно");
        Objects.requireNonNull(name, "Поле name обязательно");
        Objects.requireNonNull(phone, "Поле phone обязательно");
        Objects.requireNonNull(email, "Поле email обязательно");
        Objects.requireNonNull(organization, "Поле organization обязательно");
        Objects.requireNonNull(position, "Поле position обязательно");
    }

    public static ContactData from(Contact contact) {
        return new ContactData(contact.getType(), contact.getName(), contact.getPhone(),
                contact.getEmail(), contact.getOrganization(),
                contact instanceof CorporateContact corporate ? corporate.getPosition() : "",
                contact instanceof CorporateContact corporate ? corporate.getExtension() : 0,
                contact.getNote(), contact.isFavorite());
    }

    public Contact toContact() {
        return switch (type) {
            case PERSONAL -> new PersonalContact(name, phone, email, organization, note, favorite);
            case CORPORATE -> new CorporateContact(name, phone, email, organization, position, extension, note, favorite);
            case EMERGENCY -> new EmergencyContact(name, phone, email, organization, note, favorite);
        };
    }

    ContactData addDefaultNote() {
        return new ContactData(type, name, phone, email, organization, position, extension, "", favorite);
    }

    ContactData addDefaultFavorite() {
        return new ContactData(type, name, phone, email, organization, position, extension, note, false);
    }

    ContactData forVersion(int version) {
        return new ContactData(type, name, phone, email, organization, position, extension,
                version >= 2 ? note : null, version >= 3 ? favorite : null);
    }
}
