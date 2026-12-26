package ar.edu.utn.frc.siga.ingest.service.impl;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

class IngestCache {

    private final Map<String, Object> values = new HashMap<>();

    @SuppressWarnings("unchecked")
    <T> T get(Class<T> type, Object key, Supplier<T> loader) {
        return (T) values.computeIfAbsent(type.getSimpleName() + ":" + key, k -> loader.get());
    }

    /** Guarda también lo que no existe: una planilla repite cientos de veces el mismo dato inválido. */
    @SuppressWarnings("unchecked")
    <T> Optional<T> find(Class<T> type, Object key, Supplier<Optional<T>> loader) {
        return (Optional<T>) values.computeIfAbsent(type.getSimpleName() + "?" + key, k -> loader.get());
    }
}
