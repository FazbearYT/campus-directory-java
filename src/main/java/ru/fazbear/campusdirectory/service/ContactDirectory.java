package ru.fazbear.campusdirectory.service;

import java.util.Arrays;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;

import org.springframework.stereotype.Service;

import ru.fazbear.campusdirectory.io.ContactArchive;
import ru.fazbear.campusdirectory.model.Contact;
import ru.fazbear.campusdirectory.model.ContactValidator;
import ru.fazbear.campusdirectory.model.Editable;
import ru.fazbear.campusdirectory.trie.SynchronizedTrie;
import ru.fazbear.campusdirectory.trie.TrieNodeSnapshot;

@Service
public final class ContactDirectory {
    public record Entry(long id, Contact contact) {
        private static final AtomicLong lastId = new AtomicLong();

        Entry(Contact contact) {
            this(lastId.incrementAndGet(), contact);
        }
    }

    private SynchronizedTrie<Entry> contacts = newTrie();
    private Runnable onChange = () -> { };

    private static SynchronizedTrie<Entry> newTrie() {
        return new SynchronizedTrie<>(entry -> entry.contact().getName(), Entry[]::new);
    }

    public synchronized void setOnChange(Runnable onChange) {
        this.onChange = onChange;
    }

    public synchronized void replaceWith(ContactDirectory prepared) {
        contacts = prepared.contacts;
        onChange.run();
    }

    public synchronized Entry[] entries() {
        return contacts.getAll();
    }

    public List<Contact> getAll() {
        return Arrays.stream(entries()).map(Entry::contact).toList();
    }

    public Entry findById(long id) {
        for (Entry entry : entries()) {
            if (entry.id() == id) {
                return entry;
            }
        }
        throw new NoSuchElementException("Контакт с номером " + id + " не найден");
    }

    private Entry findSelected(Contact selected) {
        for (Entry entry : contacts.findExact(selected.getName())) {
            if (entry.contact() == selected) {
                return entry;
            }
        }
        throw new IllegalArgumentException("Контакт уже изменён или удалён. Выберите его заново.");
    }

    public synchronized Entry add(Contact contact) {
        requireEditable(contact);
        requireValid(contact);
        var entry = new Entry(contact);
        contacts.add(entry);
        onChange.run();
        return entry;
    }

    public synchronized void update(int index, Contact replacement) {
        update(entries()[index], replacement);
    }

    public synchronized void update(Contact selected, Contact replacement) {
        update(findSelected(selected), replacement);
    }

    public synchronized Entry updateById(long id, Contact replacement) {
        return update(findById(id), replacement);
    }

    private Entry update(Entry current, Contact replacement) {
        requireEditable(current.contact());
        requireEditable(replacement);
        requireValid(replacement);
        var updated = new Entry(current.id(), replacement);
        contacts.remove(current);
        contacts.add(updated);
        onChange.run();
        return updated;
    }

    public synchronized boolean remove(Contact contact) {
        return remove(findSelected(contact));
    }

    public synchronized void removeById(long id) {
        remove(findById(id));
    }

    public synchronized void removeContacts(int count) {
        if (count < 1) {
            throw new IllegalArgumentException("Число удаляемых контактов должно быть положительным");
        }

        List<Entry> selected = Arrays.stream(contacts.getAll())
                .filter(entry -> entry.contact() instanceof Editable)
                .limit(count)
                .toList();
        if (selected.size() < count) {
            throw new IllegalArgumentException("Запрошено контактов: " + count
                    + ". Доступно для удаления: " + selected.size());
        }

        for (Entry entry : selected) {
            contacts.remove(entry);
        }
        onChange.run();
    }

    private boolean remove(Entry entry) {
        requireEditable(entry.contact());
        boolean removed = contacts.remove(entry);
        onChange.run();
        return removed;
    }

    public synchronized Contact findFirstByName(String name) {
        Entry first = contacts.findFirst(name);
        return first == null ? null : first.contact();
    }

    public synchronized List<Contact> findByName(String name) {
        return Arrays.stream(contacts.findExact(name)).map(Entry::contact).toList();
    }

    public synchronized Entry[] findByPrefix(String prefix) {
        return contacts.autocomplete(prefix);
    }

    public List<Contact> autocomplete(String prefix) {
        return Arrays.stream(findByPrefix(prefix)).map(Entry::contact).toList();
    }

    public synchronized int countByPrefix(String prefix) {
        return contacts.countByPrefix(prefix);
    }

    public synchronized TrieNodeSnapshot getTrieSnapshot() {
        return contacts.snapshot();
    }

    public synchronized TrieNodeSnapshot getTrieSnapshot(int maximumNodes) {
        return contacts.snapshot(maximumNodes);
    }

    public synchronized TrieNodeSnapshot getTrieSnapshot(int maximumNodes, int maximumDepth) {
        return contacts.snapshot(maximumNodes, maximumDepth);
    }

    public void importArchive(ContactArchive archive, BooleanSupplier cancelled, IntConsumer progress) {
        replaceAll(archive.migrateToCurrent().contacts().stream().map(data -> data.toContact()).toList(),
                cancelled, progress);
    }

    public void replaceAll(List<Contact> loadedContacts) {
        replaceAll(loadedContacts, () -> false, completed -> { });
    }

    public void replaceAll(
            List<Contact> loadedContacts,
            BooleanSupplier cancelled,
            IntConsumer progress
    ) {
        var replacement = newTrie();
        for (int index = 0; index < loadedContacts.size(); index++) {
            if (cancelled.getAsBoolean()) {
                throw new CancellationException("Построение Trie отменено");
            }
            Contact contact = loadedContacts.get(index);
            requireValid(contact);
            replacement.add(new Entry(contact));
            if ((index + 1) % 100 == 0 || index + 1 == loadedContacts.size()) {
                progress.accept(index + 1);
            }
        }
        if (cancelled.getAsBoolean()) {
            throw new CancellationException("Построение Trie отменено");
        }
        synchronized (this) {
            contacts = replacement;
            onChange.run();
        }
    }

    public synchronized int size() {
        return contacts.size();
    }

    private void requireEditable(Contact contact) {
        if (!(contact instanceof Editable)) {
            throw new ReadOnlyContactException();
        }
    }

    private void requireValid(Contact contact) {
        List<String> errors = ContactValidator.validate(contact);
        if (!errors.isEmpty()) {
            throw new ContactValidationException(errors);
        }
    }
}
