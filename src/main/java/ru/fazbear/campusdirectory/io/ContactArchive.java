package ru.fazbear.campusdirectory.io;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonProperty;

import ru.fazbear.campusdirectory.model.Contact;

public record ContactArchive(
        @JsonProperty(value = "schema_version", required = true) int version,
        List<ContactData> contacts
) {
    public static final int CURRENT_VERSION = 3;

    public ContactArchive {
        requireSupportedVersion(version);
        contacts = List.copyOf(contacts);
        for (ContactData contact : contacts) {
            if ((version >= 2) != (contact.note() != null)) {
                throw new IllegalArgumentException("Поле note не соответствует схеме v" + version);
            }
            if ((version >= 3) != (contact.favorite() != null)) {
                throw new IllegalArgumentException("Поле favorite не соответствует схеме v" + version);
            }
        }
    }

    public static ContactArchive from(List<Contact> contacts) {
        return new ContactArchive(CURRENT_VERSION, contacts.stream().map(ContactData::from).toList());
    }

    static void requireSupportedVersion(int version) {
        if (version > CURRENT_VERSION) {
            throw new FutureVersionException(version);
        }
        if (version < 1) {
            throw new IllegalArgumentException("Неподдерживаемая версия файла: " + version);
        }
    }

    public ContactArchive migrateToCurrent() {
        ContactArchive archive = this;
        if (archive.version == 1) {
            archive = new ContactArchive(2, archive.contacts.stream().map(ContactData::addDefaultNote).toList());
        }
        if (archive.version == 2) {
            archive = new ContactArchive(3, archive.contacts.stream().map(ContactData::addDefaultFavorite).toList());
        }
        return archive;
    }

    public ContactArchive downgradeTo(int targetVersion) {
        requireSupportedVersion(targetVersion);
        if (targetVersion > version) {
            throw new IllegalArgumentException("Целевая версия новее исходной");
        }
        if (targetVersion == version) {
            return this;
        }
        return new ContactArchive(targetVersion, contacts.stream()
                .map(contact -> contact.forVersion(targetVersion)).toList());
    }
}
