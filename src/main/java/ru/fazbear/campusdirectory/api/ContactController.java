package ru.fazbear.campusdirectory.api;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import ru.fazbear.campusdirectory.model.Contact;
import ru.fazbear.campusdirectory.service.ContactDirectory;
import ru.fazbear.campusdirectory.service.ContactDirectory.Entry;
import ru.fazbear.campusdirectory.trie.TrieNodeSnapshot;

@RestController
@RequestMapping("/api/contacts")
public class ContactController {
    private static final int VISUALIZATION_NODE_LIMIT = 500;
    private static final int VISUALIZATION_DEPTH_LIMIT = 128;
    private final ContactDirectory directory;

    public ContactController(ContactDirectory directory) {
        this.directory = directory;
    }

    private ContactDto toDto(Entry entry) {
        return ContactDto.from(entry.id(), entry.contact());
    }

    @GetMapping
    public List<ContactDto> list(@ModelAttribute ContactFilter filter) {
        Entry[] entries;
        if (filter.name() == null) {
            entries = directory.entries();
        } else {
            entries = directory.findEntriesByName(filter.name());
        }

        List<ContactDto> result = new ArrayList<>();
        for (Entry entry : entries) {
            ContactDto contact = toDto(entry);
            if (filter.matches(contact)) {
                result.add(contact);
            }
        }
        return result;
    }

    @GetMapping("/tree")
    public TrieNodeSnapshot getTree() {
        return directory.getTrieSnapshot(VISUALIZATION_NODE_LIMIT, VISUALIZATION_DEPTH_LIMIT);
    }

    @GetMapping("/revision")
    public long getRevision() {
        return directory.getRevision();
    }

    @GetMapping("/{id}")
    public ContactDto get(@PathVariable long id) {
        return toDto(directory.findById(id));
    }

    @PostMapping
    public ResponseEntity<ContactDto> createContact(@RequestBody ContactDto request) {
        if (request.id() != null) {
            throw new ContactConflictException("При создании контакта номер назначает сервер");
        }
        Contact contact = request.toContact();
        Entry saved = directory.add(contact);
        ContactDto responseBody = toDto(saved);
        URI location = URI.create("/api/contacts/" + saved.id());
        return ResponseEntity.created(location).body(responseBody);
    }

    @PutMapping("/{id}")
    public ContactDto updateContact(@PathVariable long id, @RequestBody ContactDto request) {
        if (request.id() != null && request.id() != id) {
            throw new ContactConflictException("Номера контакта в адресе и теле запроса различаются");
        }
        Contact contact = request.toContact();
        Entry saved = directory.updateById(id, contact);
        return toDto(saved);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteContact(@PathVariable long id) {
        directory.removeById(id);
    }

    @GetMapping("/search")
    public List<ContactDto> search(@RequestParam String prefix) {
        List<ContactDto> result = new ArrayList<>();
        for (Entry entry : directory.findByPrefix(prefix)) {
            result.add(toDto(entry));
        }
        return result;
    }

    @GetMapping("/count")
    public int countByPrefix(@RequestParam String prefix) {
        return directory.countByPrefix(prefix);
    }
}
