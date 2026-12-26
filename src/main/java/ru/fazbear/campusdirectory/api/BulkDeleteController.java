package ru.fazbear.campusdirectory.api;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import ru.fazbear.campusdirectory.service.ContactDirectory;

@RestController
public class BulkDeleteController {
    private final ContactDirectory directory;

    public BulkDeleteController(ContactDirectory directory) {
        this.directory = directory;
    }

    @DeleteMapping("/delete")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteContacts(@RequestParam int count) {
        directory.removeContacts(count);
    }
}
