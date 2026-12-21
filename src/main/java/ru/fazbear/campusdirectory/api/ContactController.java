package ru.fazbear.campusdirectory.api;

import java.net.URI;
import java.util.Arrays;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import ru.fazbear.campusdirectory.service.ContactDirectory;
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

    private ContactDto toDto(ContactDirectory.Entry entry) {
        return ContactDto.from(entry.id(), entry.contact());
    }

    @GetMapping
    public List<ContactDto> list(@ModelAttribute ContactFilter filter) {
        var entries = filter.name() == null ? directory.entries() : directory.findEntriesByName(filter.name());
        return Arrays.stream(entries).map(this::toDto).filter(filter::matches).toList();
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
    public ResponseEntity<ContactDto> create(@RequestBody ContactDto request) {
        if (request.id() != null) {
            throw new ContactConflictException("При создании контакта номер назначает сервер");
        }
        ContactDto created = toDto(directory.add(request.toContact()));
        return ResponseEntity.created(URI.create("/api/contacts/" + created.id())).body(created);
    }

    @PutMapping("/{id}")
    public ContactDto update(@PathVariable long id, @RequestBody ContactDto request) {
        if (request.id() != null && request.id() != id) {
            throw new ContactConflictException("Номера контакта в адресе и теле запроса различаются");
        }
        return toDto(directory.updateById(id, request.toContact()));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable long id) {
        directory.removeById(id);
    }

    @GetMapping("/search")
    public List<ContactDto> search(@RequestParam String prefix) {
        return Arrays.stream(directory.findByPrefix(prefix)).map(this::toDto).toList();
    }

    @GetMapping("/count")
    public int countByPrefix(@RequestParam String prefix) {
        return directory.countByPrefix(prefix);
    }
}
