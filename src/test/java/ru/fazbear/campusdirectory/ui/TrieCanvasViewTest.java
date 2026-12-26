package ru.fazbear.campusdirectory.ui;

import java.net.URI;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DialogPane;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TableView;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TextField;
import javafx.scene.layout.Pane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;

import ru.fazbear.campusdirectory.DirectoryServer;
import ru.fazbear.campusdirectory.api.ContactDto;
import ru.fazbear.campusdirectory.client.HttpApiClient;
import ru.fazbear.campusdirectory.model.Contact;
import ru.fazbear.campusdirectory.model.PersonalContact;
import ru.fazbear.campusdirectory.ContactDirectoryApp;
import ru.fazbear.campusdirectory.service.ContactDirectory;
import ru.fazbear.campusdirectory.service.ContactGenerator;
import ru.fazbear.campusdirectory.io.BinaryContactSerializer;
import ru.fazbear.campusdirectory.io.ContactArchive;
import ru.fazbear.campusdirectory.io.JsonContactSerializer;
import ru.fazbear.campusdirectory.io.Serializer;
import ru.fazbear.campusdirectory.trie.SynchronizedTrie;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

@EnabledIfEnvironmentVariable(named = "CAMPUS_GUI_TESTS", matches = "true")
class TrieCanvasViewTest {
    private static Stage stage;
    private static ServletWebServerApplicationContext server;
    private static URI address;
    private static HttpApiClient api;
    private static ContactDirectory directory;

    @TempDir
    java.nio.file.Path temporary;

    @ParameterizedTest
    @ValueSource(ints = {2, 3})
    void generationDialogUsesSelectedSchema(int version) throws Exception {
        var app = runOnFxThreadAndWait(() -> {
            var result = new ContactDirectoryApp();
            result.start(stage, api);
            return result;
        });
        var generation = new FutureTask<Void>(() -> {
            callPrivateMethod(app, "generateContacts");
            return null;
        });
        Platform.runLater(generation);
        answerDialog("Генерация набора данных", ButtonType.OK, pane -> {
            var form = (VBox) pane.getContent();
            ((TextField) form.getChildren().get(1)).setText("1");
            var choices = (ComboBox<?>) form.getChildren().get(3);
            assertEquals(ContactArchive.CURRENT_VERSION, choices.getValue());
            choices.getSelectionModel().select(choices.getItems().indexOf(version));
        });
        answerDialog("Замена набора контактов", ButtonType.OK);
        generation.get(10, TimeUnit.SECONDS);
        assertTrue(waitForMessageDialog("Готово").contains("Создано контактов: 1"));
        waitForOperation(app);
        Contact generated = directory.getAll().getFirst();
        assertEquals("Позвонить утром", generated.getNote());
        assertEquals(version == 3, generated.isFavorite());
    }

    @ParameterizedTest
    @ValueSource(strings = {"json", "bin"})
    void archiveImportRefreshesTableSearchAndVisualization(String format) throws Exception {
        Serializer<ContactArchive> serializer = format.equals("json")
                ? new JsonContactSerializer() : new BinaryContactSerializer();
        var file = temporary.resolve("contacts." + format);
        try (var input = getClass().getResourceAsStream("/serialization/contacts." + format)) {
            java.nio.file.Files.copy(input, file);
        }
        var app = runOnFxThreadAndWait(() -> {
            var result = new ContactDirectoryApp();
            result.start(stage, api);
            directory.add(new PersonalContact("Keep", "123", "", ""));
            ((TextField) field(result, "prefixField")).setText("Keep");
            invokeArchiveOperation(result, "startArchiveImport", serializer, file);
            assertTrue(((javafx.scene.Node) field(result, "dataActions")).isDisabled());
            return result;
        });
        assertTrue(answerDialog("Миграция контактов", ButtonType.OK).contains("Файл версии 1. Мигрировать до 3?"));
        waitForOperation(app);
        runOnFxThreadAndWait(() -> {
            assertEquals(4, ((TableView<?>) field(app, "table")).getItems().size());
            assertEquals("", ((TextField) field(app, "prefixField")).getText());
            assertEquals(2, directory.findByName("Анна Ёлкина").size());
            var view = (TrieCanvasView) field(app, "trieView");
            var root = (ru.fazbear.campusdirectory.trie.TrieNodeSnapshot) field(view, "displayedRoot");
            assertEquals(4, root.subtreeContactCount());
            assertFalse(((javafx.scene.Node) field(app, "dataActions")).isDisabled());
            return null;
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"json", "bin"})
    void failedArchiveImportKeepsCurrentDirectoryAndTable(String format) throws Exception {
        Serializer<ContactArchive> serializer = format.equals("json")
                ? new JsonContactSerializer() : new BinaryContactSerializer();
        var file = temporary.resolve("invalid." + format);
        try (var input = getClass().getResourceAsStream("/serialization/invalid-contact." + format)) {
            java.nio.file.Files.copy(input, file);
        }
        directory.add(new PersonalContact("Keep", "123", "", ""));
        var app = openWindow();
        search(app, "", "refreshAll");
        runOnFxThreadAndWait(() -> {
            var result = app;
            invokeArchiveOperation(result, "startArchiveImport", serializer, file);
            return null;
        });
        answerDialog("Миграция контактов", ButtonType.OK);
        String message = waitForMessageDialog("Ошибка");
        assertTrue(message.contains("Телефон"));
        runOnFxThreadAndWait(() -> {
            assertEquals("Keep", directory.getAll().getFirst().getName());
            assertEquals(1, ((TableView<?>) field(app, "table")).getItems().size());
            assertNull(field(app, "activeTask"));
            return null;
        });
    }

    @Test
    void decliningMigrationKeepsCurrentDirectory() throws Exception {
        var file = temporary.resolve("contacts-v2.json");
        try (var input = getClass().getResourceAsStream("/serialization/contacts-v2.json")) {
            java.nio.file.Files.copy(input, file);
        }
        directory.add(new PersonalContact("Keep", "123", "", ""));
        var app = openWindow();
        search(app, "", "refreshAll");
        runOnFxThreadAndWait(() -> {
            var result = app;
            invokeArchiveOperation(result, "startArchiveImport", new JsonContactSerializer(), file);
            return null;
        });
        assertTrue(answerDialog("Миграция контактов", ButtonType.CANCEL).contains("Файл версии 2"));
        waitForOperation(app);
        assertEquals("Keep", runOnFxThreadAndWait(() -> directory.getAll().getFirst().getName()));
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2})
    void exportWarnsAboutFieldsLostInTheSelectedVersion(int version) throws Exception {
        var app = runOnFxThreadAndWait(() -> {
            var result = new ContactDirectoryApp();
            result.start(stage, api);
            return result;
        });
        var export = new FutureTask<Void>(() -> {
            var action = ContactDirectoryApp.class.getDeclaredMethod("exportArchiveVersion", int.class);
            action.setAccessible(true);
            action.invoke(app, version);
            return null;
        });
        Platform.runLater(export);
        String confirmation = answerDialog("Экспорт с потерей полей", ButtonType.CANCEL);
        export.get(10, TimeUnit.SECONDS);
        assertTrue(confirmation.contains("v" + version));
        assertTrue(confirmation.contains("«Избранное»"));
        assertEquals(version == 1, confirmation.contains("«Заметка»"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"json", "bin"})
    void archiveExportSavesEntireDirectoryWhenTableIsFiltered(String format) throws Exception {
        Serializer<ContactArchive> serializer = format.equals("json")
                ? new JsonContactSerializer() : new BinaryContactSerializer();
        var file = temporary.resolve("export." + format);
        directory.add(new PersonalContact("Анна", "123", "", ""));
        directory.add(new PersonalContact("Борис", "456", "", ""));
        var app = openWindow();
        search(app, "Анна", "findContact");
        assertEquals(List.of("Анна"), names(app));
        runOnFxThreadAndWait(() -> {
            var result = app;
            var export = ContactDirectoryApp.class.getDeclaredMethod("startArchiveExport",
                    Serializer.class, java.nio.file.Path.class, int.class);
            export.setAccessible(true);
            export.invoke(result, serializer, file, ContactArchive.CURRENT_VERSION);
            assertFalse(((javafx.scene.Node) field(result, "cancelOperationButton")).isVisible());
            return result;
        });
        assertTrue(waitForMessageDialog("Готово").contains("2"));
        assertEquals(2, serializer.load(file).contacts().size());
        assertNull(runOnFxThreadAndWait(() -> field(app, "activeTask")));
    }

    @Test
    void formatComparisonRunsInBackgroundAndKeepsWorkingData() throws Exception {
        var app = runOnFxThreadAndWait(() -> {
            var result = new ContactDirectoryApp();
            result.start(stage, api);
            directory.add(new PersonalContact("Keep", "123", "", ""));
            callPrivateMethod(result, "runSerializationBenchmarks");
            assertTrue(field(result, "activeTask") != null);
            return result;
        });
        String text = waitForResultDialog("Сравнение форматов");
        assertTrue(text.contains("JSON"));
        assertTrue(text.contains("BIN"));
        assertTrue(text.contains("среднее по 5"));
        assertEquals(1, runOnFxThreadAndWait(() -> directory.size()));
    }

    private static void invokeArchiveOperation(ContactDirectoryApp app, String name,
            Serializer<ContactArchive> serializer, java.nio.file.Path file) throws Exception {
        var method = ContactDirectoryApp.class.getDeclaredMethod(name, Serializer.class, java.nio.file.Path.class);
        method.setAccessible(true);
        method.invoke(app, serializer, file);
    }

    @Test
    void cancelledArchiveImportDoesNotPublishLateResult() throws Exception {
        var reading = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var finished = new CountDownLatch(1);
        java.nio.file.Files.createFile(temporary.resolve("cancel.json"));
        var serializer = new Serializer<ContactArchive>() {
            @Override
            public String format() { return "json"; }

            @Override
            public byte[] serialize(ContactArchive data) {
                throw new UnsupportedOperationException();
            }

            @Override
            public ContactArchive deserialize(byte[] bytes) throws java.io.IOException {
                reading.countDown();
                try {
                    if (!release.await(10, TimeUnit.SECONDS)) {
                        throw new java.io.IOException("Ожидание отмены истекло");
                    }
                    return ContactArchive.from(List.of(new PersonalContact("Late", "456", "", "")));
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                    throw new java.io.IOException(error);
                } finally {
                    finished.countDown();
                }
            }
        };
        var app = runOnFxThreadAndWait(() -> {
            var result = new ContactDirectoryApp();
            result.start(stage, api);
            directory.add(new PersonalContact("Keep", "123", "", ""));
            invokeArchiveOperation(result, "startArchiveImport", serializer, temporary.resolve("cancel.json"));
            return result;
        });
        try {
            assertTrue(reading.await(10, TimeUnit.SECONDS));
            runOnFxThreadAndWait(() -> { ((javafx.concurrent.Task<?>) field(app, "activeTask")).cancel(false); return null; });
        } finally {
            release.countDown();
        }
        assertTrue(finished.await(10, TimeUnit.SECONDS));
        waitForOperation(app);
        runOnFxThreadAndWait(() -> {
            assertEquals("Keep", directory.getAll().getFirst().getName());
            assertFalse(((javafx.scene.Node) field(app, "dataActions")).isDisabled());
            return null;
        });
    }

    private static void waitForOperation(ContactDirectoryApp app) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        while (System.nanoTime() < deadline) {
            if (runOnFxThreadAndWait(() -> field(app, "activeTask") == null)) {
                return;
            }
            Thread.sleep(10);
        }
        throw new AssertionError("Фоновая операция не завершилась");
    }

    private static String waitForMessageDialog(String title) throws Exception {
        return answerDialog(title, ButtonType.OK);
    }

    private static String answerDialog(String title, ButtonType answer) throws Exception {
        return answerDialog(title, answer, pane -> { });
    }

    private static String answerDialog(String title, ButtonType answer, Consumer<DialogPane> prepare) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        while (System.nanoTime() < deadline) {
            String text = runOnFxThreadAndWait(() -> {
                for (var window : java.util.List.copyOf(javafx.stage.Window.getWindows())) {
                    if (window instanceof Stage dialog && title.equals(dialog.getTitle())
                            && dialog.getScene().getRoot() instanceof DialogPane pane) {
                        String message = pane.getHeaderText() + "\n" + pane.getContentText();
                        prepare.accept(pane);
                        ((javafx.scene.control.Button) pane.lookupButton(answer)).fire();
                        return message;
                    }
                }
                return null;
            });
            if (text != null) {
                return text;
            }
            Thread.sleep(10);
        }
        throw new AssertionError("Не появилось окно: " + title);
    }

    @Test
    void contactFormKeepsInvalidInputOpenAndSavesTheReturnedInstanceOnce() throws Exception {
        runOnFxThreadAndWait(() -> {
            var directory = new ContactDirectory();
            var attempts = new java.util.concurrent.atomic.AtomicInteger();
            var form = contactForm(null, contact -> {
                attempts.incrementAndGet();
                directory.add(contact);
            });
            var dialog = (javafx.scene.control.Dialog<?>) field(form, "dialog");
            var saveType = (javafx.scene.control.ButtonType) field(form, "saveButton");
            var save = (javafx.scene.control.Button) dialog.getDialogPane().lookupButton(saveType);
            dialog.show();
            try {
                ((TextField) field(form, "phoneField")).setText("123");
                save.fire();
                assertTrue(dialog.isShowing());
                assertEquals(0, directory.size());
                assertEquals("Имя обязательно", ((javafx.scene.control.Label) field(form, "errorLabel")).getText());

                ((TextField) field(form, "nameField")).setText("  Анна  ");
                save.fire();
                assertFalse(dialog.isShowing());
                assertEquals(2, attempts.get());
                assertEquals(1, directory.size());
                assertSame(dialog.getResult(), directory.getAll().getFirst());
                assertEquals("Анна", directory.getAll().getFirst().getName());
            } finally {
                dialog.close();
            }
            return null;
        });
    }

    @Test
    void editingFormPreservesOriginalOnErrorAndCancel() throws Exception {
        runOnFxThreadAndWait(() -> {
            var directory = new ContactDirectory();
            var original = new PersonalContact("Анна", "123", "", "");
            directory.add(original);
            var form = contactForm(original, replacement -> directory.update(original, replacement));
            var dialog = (javafx.scene.control.Dialog<?>) field(form, "dialog");
            dialog.show();
            try {
                ((TextField) field(form, "phoneField")).setText("---");
                var saveType = (javafx.scene.control.ButtonType) field(form, "saveButton");
                ((javafx.scene.control.Button) dialog.getDialogPane().lookupButton(saveType)).fire();
                assertTrue(dialog.isShowing());
                assertSame(original, directory.getAll().getFirst());

                ((TextField) field(form, "phoneField")).setText("456");
                var cancelType = (javafx.scene.control.ButtonType) field(form, "cancelButton");
                ((javafx.scene.control.Button) dialog.getDialogPane().lookupButton(cancelType)).fire();
                assertFalse(dialog.isShowing());
                assertSame(original, directory.getAll().getFirst());
                assertNull(dialog.getResult());
            } finally {
                dialog.close();
            }
            return null;
        });
    }

    private static ContactDialog contactForm(Contact contact, java.util.function.Consumer<Contact> saveContact)
            throws Exception {
        var constructor = ContactDialog.class.getDeclaredConstructor(
                javafx.stage.Window.class, Contact.class, java.util.function.Consumer.class);
        constructor.setAccessible(true);
        return constructor.newInstance(stage, contact, saveContact);
    }

    @Test
    void exactSearchShowsAllFourNamesakesAndExcludesLongerNames() throws Exception {
        for (int index = 0; index < 4; index++) {
            directory.add(new PersonalContact("Анна Волкова", "123" + index, "", ""));
        }
        directory.add(new PersonalContact("Анна Волкова-Миронова", "456", "", ""));
        var app = openWindow();
        search(app, "  АННА ВОЛКОВА  ", "autocomplete");
        assertEquals(5, names(app).size());
        search(app, "  АННА ВОЛКОВА  ", "findContact");
        assertEquals(java.util.Collections.nCopies(4, "Анна Волкова"), names(app));
        assertEquals(5, directory.size());
    }

    @Test
    void exactSearchReplacesEarlierPrefixResultsAndEnterRunsAutocomplete() throws Exception {
        directory.add(new PersonalContact("Anna", "123", "", ""));
        directory.add(new PersonalContact("Annabel", "456", "", ""));
        directory.add(new PersonalContact("Zoe", "789", "", ""));
        var app = openWindow();
        search(app, "Ann", "enter");
        assertEquals(List.of("Anna", "Annabel"), names(app));
        search(app, "Missing", "findContact");
        assertTrue(names(app).isEmpty());
        search(app, "Zoe", "findContact");
        assertEquals(List.of("Zoe"), names(app));
        search(app, "Anna", "enter");
        assertEquals(List.of("Anna", "Annabel"), names(app));
        search(app, "Anna", "findContact");
        assertEquals(List.of("Anna"), names(app));
        search(app, "", "refreshAll");
        assertEquals(3, names(app).size());
    }

    @Test
    void csvChooserStartsInSamplesAndRemembersAnExistingDirectory() throws Exception {
        runOnFxThreadAndWait(() -> {
            var app = new ContactDirectoryApp();
            var method = ContactDirectoryApp.class.getDeclaredMethod("csvChooser", String.class);
            method.setAccessible(true);
            var chooser = (javafx.stage.FileChooser) method.invoke(app, "CSV");
            assertEquals(new java.io.File("samples").getCanonicalFile(),
                    chooser.getInitialDirectory().getCanonicalFile());
            var remembered = ContactDirectoryApp.class.getDeclaredField("csvDirectory");
            remembered.setAccessible(true);
            remembered.set(app, new java.io.File("src").getAbsoluteFile());
            chooser = (javafx.stage.FileChooser) method.invoke(app, "CSV");
            assertEquals(new java.io.File("src").getCanonicalFile(),
                    chooser.getInitialDirectory().getCanonicalFile());
            remembered.set(app, new java.io.File("missing-directory-for-test"));
            chooser = (javafx.stage.FileChooser) method.invoke(app, "CSV");
            assertTrue(chooser.getInitialDirectory().isDirectory());
            return null;
        });
    }

    @Test
    void comparisonRunsInBackgroundAndShowsBothStoresAndBothSizes() throws Exception {
        var app = runOnFxThreadAndWait(() -> {
            var result = new ContactDirectoryApp();
            result.start(stage, api);
            callPrivateMethod(result, "runBenchmarks");
            assertTrue(field(result, "activeTask") != null);
            assertTrue(((javafx.scene.Node) field(result, "dataActions")).isDisabled());
            return result;
        });
        String text = waitForResultDialog("Замеры Trie");
        assertTrue(text.contains("Trie"));
        assertTrue(text.contains("TreeMap"));
        assertTrue(text.replaceAll("[^0-9\\n]", "").contains("100000"));
        assertTrue(runOnFxThreadAndWait(() -> field(app, "activeTask") == null));
    }

    @Test
    void concurrentExperimentShowsResultsAndKeepsDirectoryUntouched() throws Exception {
        var app = runOnFxThreadAndWait(() -> {
            var result = new ContactDirectoryApp();
            result.start(stage, api);
            directory.add(new PersonalContact("Keep", "123", "", ""));
            callPrivateMethod(result, "runConcurrencyExperiment");
            return result;
        });
        String text = waitForResultDialog("Конкурентная запись");
        assertTrue(text.contains("Без синхронизации"));
        assertTrue(text.contains("С synchronized"));
        assertTrue(text.contains("16000"));
        assertEquals(1, runOnFxThreadAndWait(() -> directory.size()));
    }

    private static String waitForResultDialog(String title) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (System.nanoTime() < deadline) {
            String text = runOnFxThreadAndWait(() -> {
                for (var window : java.util.List.copyOf(javafx.stage.Window.getWindows())) {
                    if (window instanceof Stage dialog && title.equals(dialog.getTitle())
                            && dialog.getScene().getRoot() instanceof javafx.scene.control.DialogPane pane) {
                        try {
                            return ((javafx.scene.control.TextArea) pane.getContent()).getText();
                        } finally {
                            ((javafx.scene.control.Button) pane.lookupButton(javafx.scene.control.ButtonType.OK)).fire();
                        }
                    }
                }
                return null;
            });
            if (text != null) { return text; }
            Thread.sleep(10);
        }
        throw new AssertionError("Не появилось окно результата: " + title);
    }

    @Test
    void wideViewportIsFullyCoveredWithoutOversizedTexture() throws Exception {
        runOnFxThreadAndWait(() -> {
            var trie = new SynchronizedTrie<Contact>(Contact::getName, Contact[]::new);
            for (var contact : new ContactGenerator().generate(1000)) {
                trie.add(contact);
            }
            var view = new TrieCanvasView();
            new Scene(view);
            view.setSnapshot(trie.snapshot(500));
            view.resize(3200, 900);
            view.applyCss();
            view.layout();
            var scroll = (ScrollPane) view.getChildren().get(1);
            var canvas = (Canvas) ((Pane) scroll.getContent()).getChildren().getFirst();
            assertTrue(scroll.getViewportBounds().getWidth() > 3000);
            assertTrue(canvas.getWidth() <= 2048);
            assertEquals(scroll.getViewportBounds().getWidth(), canvas.getBoundsInParent().getWidth(), 0.1);
            assertCanvasNotEmpty(canvas);
            return null;
        });
    }

    @Test
    void windowCannotCloseWhileBackgroundOperationIsActive() throws Exception {
        runOnFxThreadAndWait(() -> {
            var app = new ContactDirectoryApp();
            app.start(stage, api);
            var active = ContactDirectoryApp.class.getDeclaredField("activeTask");
            active.setAccessible(true);
            active.set(app, new javafx.concurrent.Task<Void>() {
                @Override protected Void call() { return null; }
            });
            var event = new javafx.stage.WindowEvent(stage, javafx.stage.WindowEvent.WINDOW_CLOSE_REQUEST);
            stage.getOnCloseRequest().handle(event);
            assertTrue(event.isConsumed());
            assertTrue(stage.isShowing());
            active.set(app, null);
            var idleEvent = new javafx.stage.WindowEvent(stage, javafx.stage.WindowEvent.WINDOW_CLOSE_REQUEST);
            stage.getOnCloseRequest().handle(idleEvent);
            assertTrue(!idleEvent.isConsumed());
            return null;
        });
    }

    @Test
    void refreshAndSearchKeepTheSelectedTableSortOrder() throws Exception {
        directory.add(new PersonalContact("Anna", "123", "", ""));
        directory.add(new PersonalContact("Zoe", "456", "", ""));
        var app = openWindow();
        search(app, "", "refreshAll");
        runOnFxThreadAndWait(() -> {
            sortByNameDescending((TableView<?>) field(app, "table"));
            return null;
        });
        search(app, "", "autocomplete");
        assertEquals(List.of("Zoe", "Anna"), names(app));
        search(app, "Anna", "findContact");
        assertEquals(List.of("Anna"), names(app));
        search(app, "", "refreshAll");
        assertEquals(List.of("Zoe", "Anna"), names(app));
    }

    @Test
    void selectingEqualContactKeepsItsIdentity() throws Exception {
        directory.add(new PersonalContact("Anna", "123", "", ""));
        var second = directory.add(new PersonalContact("Anna", "123", "", ""));
        var app = openWindow();
        search(app, "", "refreshAll");
        runOnFxThreadAndWait(() -> {
            var method = ContactDirectoryApp.class.getDeclaredMethod("selectContact", long.class);
            method.setAccessible(true);
            method.invoke(app, second.id());
            var selected = ((TableView<?>) field(app, "table")).getSelectionModel().getSelectedItem();
            assertEquals(second.id(), ((ContactDto) selected).id());
            return null;
        });
    }

    private static <T> void sortByNameDescending(TableView<T> table) {
        TableColumn<T, ?> name = table.getColumns().get(1);
        name.setSortType(TableColumn.SortType.DESCENDING);
        table.getSortOrder().add(name);
        table.sort();
    }

    private static Object field(Object app, String name) throws Exception {
        var field = app.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(app);
    }

    private static void callPrivateMethod(ContactDirectoryApp app, String name) throws Exception {
        var method = ContactDirectoryApp.class.getDeclaredMethod(name);
        method.setAccessible(true);
        method.invoke(app);
    }

    @Test
    void failedRefreshKeepsTableAndAllowsReconnection() throws Exception {
        var temporaryServer = (ServletWebServerApplicationContext) new SpringApplicationBuilder(DirectoryServer.class)
                .headless(false).run("--server.port=0");
        int port = temporaryServer.getWebServer().getPort();
        try (var remote = new HttpApiClient(URI.create("http://127.0.0.1:" + port))) {
            var app = runOnFxThreadAndWait(() -> {
                var window = new ContactDirectoryApp();
                window.start(stage, remote);
                return window;
            });
            try (temporaryServer) {
                remote.create(ContactDto.from(null, new PersonalContact("Анна", "123", "", "")));
                search(app, "", "refreshAll");
                assertEquals(List.of("Анна"), names(app));
            }
            search(app, "", "refreshAll");
            assertTrue(waitForMessageDialog("Ошибка").contains("Нет соединения"));
            assertEquals(List.of("Анна"), names(app));
            try (var restarted = new SpringApplicationBuilder(DirectoryServer.class)
                    .headless(false).run("--server.port=" + port)) {
                restarted.getBean(ContactDirectory.class).add(new PersonalContact("Вера", "456", "", ""));
                search(app, "", "refreshAll");
                assertEquals(List.of("Вера"), names(app));
            }
        }
    }

    @Test
    void deleteButtonSendsCountAndRefreshesTable() throws Exception {
        directory.add(new PersonalContact("Анна", "123", "", ""));
        directory.add(new PersonalContact("Вера", "456", "", ""));
        directory.add(new PersonalContact("Яна", "789", "", ""));
        var app = openWindow();
        search(app, "", "refreshAll");
        var click = new FutureTask<Void>(() -> {
            var buttons = (Pane) field(app, "dataActions");
            buttons.getChildren().stream()
                    .filter(node -> node instanceof javafx.scene.control.Button)
                    .map(node -> (javafx.scene.control.Button) node)
                    .filter(button -> button.getText().equals("Удалить"))
                    .findFirst().orElseThrow().fire();
            return null;
        });
        Platform.runLater(click);
        answerDialog("Удаление контактов", ButtonType.OK, pane ->
                ((TextField) pane.getContent().lookup(".text-field")).setText("2"));
        click.get(10, TimeUnit.SECONDS);
        waitForOperation(app);
        assertEquals(List.of("Яна"), names(app));
    }

    @Test
    void refreshButtonReadsNewContactsFromServer() throws Exception {
        var app = openWindow();
        directory.add(new PersonalContact("Анна", "123", "", ""));
        runOnFxThreadAndWait(() -> {
            var buttons = (Pane) field(app, "dataActions");
            buttons.getChildren().stream()
                    .filter(node -> node instanceof javafx.scene.control.Button)
                    .map(node -> (javafx.scene.control.Button) node)
                    .filter(button -> button.getText().equals("Обновить"))
                    .findFirst().orElseThrow().fire();
            return null;
        });
        waitForOperation(app);
        assertEquals(List.of("Анна"), names(app));
    }

    @Test
    void apiCreationRefreshesTableAndTreeWithoutButtonClick() throws Exception {
        try (var observer = new HttpApiClient(address)) {
            var app = runOnFxThreadAndWait(() -> {
                var window = new ContactDirectoryApp();
                window.start(stage, observer);
                callPrivateMethod(window, "refreshAll");
                callPrivateMethod(window, "watchServerChanges");
                return window;
            });
            try {
                waitForOperation(app);
                api.create(ContactDto.from(null, new PersonalContact("Анна", "123", "", "")));
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
                while (names(app).isEmpty() && System.nanoTime() < deadline) {
                    Thread.sleep(50);
                }
                assertEquals(List.of("Анна"), names(app));
                runOnFxThreadAndWait(() -> {
                    var view = (TrieCanvasView) field(app, "trieView");
                    var root = (ru.fazbear.campusdirectory.trie.TrieNodeSnapshot) field(view, "displayedRoot");
                    assertEquals(1, root.subtreeContactCount());
                    return null;
                });
            } finally {
                runOnFxThreadAndWait(() -> { app.stop(); return null; });
            }
        }
    }

    @BeforeEach
    void clearServer() {
        directory.replaceAll(List.of());
    }

    private static ContactDirectoryApp openWindow() throws Exception {
        return runOnFxThreadAndWait(() -> {
            var app = new ContactDirectoryApp();
            app.start(stage, api);
            return app;
        });
    }

    private static List<String> names(ContactDirectoryApp app) throws Exception {
        return runOnFxThreadAndWait(() -> ((TableView<?>) field(app, "table")).getItems().stream()
                .map(item -> ((ContactDto) item).name()).toList());
    }

    private static void search(ContactDirectoryApp app, String text, String action) throws Exception {
        runOnFxThreadAndWait(() -> {
            var input = (TextField) field(app, "prefixField");
            input.setText(text);
            if (action.equals("enter")) {
                input.fireEvent(new javafx.event.ActionEvent());
            } else {
                callPrivateMethod(app, action);
            }
            return null;
        });
        waitForOperation(app);
    }

    @BeforeAll
    static void startJavaFx() throws Exception {
        server = (ServletWebServerApplicationContext) new SpringApplicationBuilder(DirectoryServer.class)
                .headless(false).run("--server.port=0");
        address = URI.create("http://127.0.0.1:" + server.getWebServer().getPort());
        api = new HttpApiClient(address);
        directory = server.getBean(ContactDirectory.class);
        var ready = new CountDownLatch(1);
        Platform.startup(ready::countDown);
        assertTrue(ready.await(10, TimeUnit.SECONDS));
        runOnFxThreadAndWait(() -> { stage = new Stage(); return null; });
    }

    @AfterAll
    static void stopJavaFx() throws Exception {
        runOnFxThreadAndWait(() -> { stage.hide(); return null; });
        Platform.exit();
        api.close();
        server.close();
    }

    @Test
    void rendersBroadTreeUsingOnlyViewportSizedTexture() throws Exception {
        var trie = new SynchronizedTrie<Contact>(Contact::getName, Contact[]::new);
        for (var contact : new ContactGenerator().generate(10_000)) {
            trie.add(contact);
        }
        TrieCanvasView view = runOnFxThreadAndWait(() -> {
            var result = new TrieCanvasView();
            stage.setScene(new Scene(result, 800, 600));
            stage.show();
            result.setSnapshot(trie.snapshot(500));
            return result;
        });
        runOnFxThreadAndWait(() -> {
            view.applyCss();
            view.layout();
            ScrollPane scroll = (ScrollPane) view.getChildren().get(1);
            Pane area = (Pane) scroll.getContent();
            Canvas canvas = (Canvas) area.getChildren().getFirst();
            assertTrue(area.getPrefWidth() > 12_000);
            assertTrue(canvas.getWidth() <= 2048);
            assertTrue(canvas.getHeight() <= 2048);
            assertTrue(canvas.getWidth() < area.getPrefWidth());
            assertCanvasNotEmpty(canvas);
            scroll.setHvalue(1);
            assertTrue(canvas.getLayoutX() > 10_000);
            assertCanvasNotEmpty(canvas);
            return null;
        });
    }

    @Test
    void scrollsToBottomOfLongKeyWithoutAllocatingFullHeightCanvas() throws Exception {
        var trie = new SynchronizedTrie<Contact>(Contact::getName, Contact[]::new);
        trie.add(new PersonalContact("a".repeat(256), "123", "", ""));
        TrieCanvasView view = runOnFxThreadAndWait(() -> {
            var result = new TrieCanvasView();
            stage.setScene(new Scene(result, 800, 600));
            stage.show();
            result.setSnapshot(trie.snapshot(500, 128));
            return result;
        });
        runOnFxThreadAndWait(() -> {
            view.applyCss();
            view.layout();
            ScrollPane scroll = (ScrollPane) view.getChildren().get(1);
            Pane area = (Pane) scroll.getContent();
            Canvas canvas = (Canvas) area.getChildren().getFirst();
            scroll.setVvalue(1);
            assertTrue(area.getPrefHeight() > 10_000);
            assertTrue(canvas.getLayoutY() > 9000);
            assertTrue(canvas.getHeight() <= 2048);
            assertCanvasNotEmpty(canvas);
            return null;
        });
    }

    private static void assertCanvasNotEmpty(Canvas canvas) {
        var image = canvas.snapshot(null, null);
        int colouredPixels = 0;
        for (int y = 0; y < (int) image.getHeight(); y += 3) {
            for (int x = 0; x < (int) image.getWidth(); x += 3) {
                int rgb = image.getPixelReader().getArgb(x, y) & 0xffffff;
                if (rgb != 0xffffff) {
                    colouredPixels++;
                }
            }
        }
        assertTrue(colouredPixels > 100, "Canvas must contain rendered nodes or edges");
    }

    private static <T> T runOnFxThreadAndWait(Callable<T> action) throws Exception {
        var task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(15, TimeUnit.SECONDS);
    }
}
