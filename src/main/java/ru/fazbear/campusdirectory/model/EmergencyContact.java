package ru.fazbear.campusdirectory.model;

public final class EmergencyContact extends Contact {
    public EmergencyContact(String name, String phone, String email, String organization) {
        this(name, phone, email, organization, "", false);
    }

    public EmergencyContact(String name, String phone, String email, String organization, String note, boolean favorite) {
        super(name, phone, email, organization, note, favorite);
    }

    @Override
    public ContactType getType() {
        return ContactType.EMERGENCY;
    }
}
