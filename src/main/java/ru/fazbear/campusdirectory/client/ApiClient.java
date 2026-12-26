package ru.fazbear.campusdirectory.client;

import java.io.IOException;
import java.util.List;

import ru.fazbear.campusdirectory.api.ContactDto;
import ru.fazbear.campusdirectory.trie.TrieNodeSnapshot;

public interface ApiClient extends AutoCloseable {
    List<ContactDto> findAll() throws IOException;
    ContactDto findById(long id) throws IOException;
    List<ContactDto> findByName(String name) throws IOException;
    List<ContactDto> autocomplete(String prefix) throws IOException;
    int countByPrefix(String prefix) throws IOException;
    ContactDto createContact(ContactDto contact) throws IOException;
    ContactDto updateContact(ContactDto contact) throws IOException;
    void deleteContact(long id) throws IOException;
    TrieNodeSnapshot getTree() throws IOException;
    long getRevision() throws IOException;
    byte[] exportContacts(String format, int version) throws IOException;
    void importContacts(String format, byte[] bytes) throws IOException;

    @Override
    void close();
}
