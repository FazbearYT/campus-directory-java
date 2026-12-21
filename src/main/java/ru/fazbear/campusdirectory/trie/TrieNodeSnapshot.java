package ru.fazbear.campusdirectory.trie;

public record TrieNodeSnapshot(
        char symbol,
        String path,
        int contactCount,
        int subtreeContactCount,
        boolean visited,
        int omittedChildCount,
        TrieNodeSnapshot[] children
) {
    public TrieNodeSnapshot {
        children = children.clone();
    }

    @Override
    public TrieNodeSnapshot[] children() {
        return children.clone();
    }

    @com.fasterxml.jackson.annotation.JsonIgnore
    public boolean isRoot() {
        return path.isEmpty();
    }
}
