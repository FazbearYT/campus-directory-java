package ru.fazbear.campusdirectory.api;

import java.net.URI;
import java.util.Arrays;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import ru.fazbear.campusdirectory.service.ContactDirectory;

@RestController
@RequestMapping("/api/contacts")
public class ContactController {
    private final ContactDirectory directory;

    public ContactController(ContactDirectory directory) {
        this.directory = directory;
    }

    @GetMapping
    public List<ContactDto> list(@ModelAttribute ContactFilter filter) {
        return Arrays.stream(directory.entries()).map(ContactDto::from).filter(filter::matches).toList();
    }

    @GetMapping("/{id}")
    public ContactDto get(@PathVariable long id) {
        return ContactDto.from(directory.findById(id));
    }

    @PostMapping
    public ResponseEntity<ContactDto> create(@RequestBody ContactDto request) {
        if (request.id() != null) {
            throw new ContactConflictException("При создании контакта номер назначает сервер");
        }
        ContactDto created = ContactDto.from(directory.add(request.toContact()));
        return ResponseEntity.created(URI.create("/api/contacts/" + created.id())).body(created);
    }

    @PutMapping("/{id}")
    public ContactDto update(@PathVariable long id, @RequestBody ContactDto request) {
        if (request.id() != null && request.id() != id) {
            throw new ContactConflictException("Номера контакта в адресе и теле запроса различаются");
        }
        return ContactDto.from(directory.updateById(id, request.toContact()));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable long id) {
        directory.removeById(id);
    }

    @GetMapping("/search")
    public List<ContactDto> search(@RequestParam String prefix) {
        return Arrays.stream(directory.findByPrefix(prefix)).map(ContactDto::from).toList();
    }

    @GetMapping("/count")
    public int countByPrefix(@RequestParam String prefix) {
        return directory.countByPrefix(prefix);
    }
}
