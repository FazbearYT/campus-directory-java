package ru.fazbear.campusdirectory;

import javafx.application.Application;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class DirectoryServer {
    public static void main(String[] args) {
        Application.launch(ContactDirectoryApp.class, args);
    }
}
