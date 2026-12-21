package ru.fazbear.campusdirectory.service;

public record TrieBenchmarkResult(
        int contactCount,
        long insertionNanos,
        long searchNanos,
        long removalNanos,
        long autocompleteNanos,
        long subtreeCountNanos,
        int additionalOperationCount,
        int measurementRuns
) {
    public double insertionMicrosPerOperation() {
        return insertionNanos / (contactCount * 1_000.0);
    }

    public double searchMicrosPerOperation() {
        return searchNanos / (contactCount * 1_000.0);
    }

    public double removalMicrosPerOperation() {
        return removalNanos / (contactCount * 1_000.0);
    }

    public double autocompleteMicrosPerOperation() {
        return autocompleteNanos / (additionalOperationCount * 1_000.0);
    }

    public double subtreeCountMicrosPerOperation() {
        return subtreeCountNanos / (additionalOperationCount * 1_000.0);
    }
}
