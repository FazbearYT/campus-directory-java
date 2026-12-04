package ru.fazbear.campusdirectory.model;

import java.util.List;

public final class PersonalContact extends Contact implements Editable {
    public PersonalContact(String name, String phone, String email, String organization) {
        this(name, phone, email, organization, "", false);
    }

    public PersonalContact(String name, String phone, String email, String organization, String note, boolean favorite) {
        super(name, phone, email, organization, note, favorite);
    }

    @Override
    public ContactType getType() {
        return ContactType.PERSONAL;
    }

    @Override
    public List<String> validate() {
        return ContactValidator.validate(this);
    }
}
