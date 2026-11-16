package com.modlens.core.protocol;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonSyntaxException;

import java.lang.reflect.Type;
import java.util.Objects;

/**
 * Thread-safe JSON serializer and deserializer for Modlens IPC protocols.
 */
public final class JsonCodec {

    private static final Gson GSON = new GsonBuilder()
            .disableHtmlEscaping()
            .create();

    private JsonCodec() {}

    public static String toJson(Object object) {
        return GSON.toJson(object);
    }

    public static <T> T fromJson(String json, Class<T> clazz) {
        Objects.requireNonNull(json, "json cannot be null");
        Objects.requireNonNull(clazz, "clazz cannot be null");
        try {
            return GSON.fromJson(json, clazz);
        } catch (JsonSyntaxException e) {
            throw new IllegalArgumentException("Failed to parse JSON into " + clazz.getSimpleName() + ": " + e.getMessage(), e);
        }
    }

    public static <T> T fromJson(String json, Type type) {
        Objects.requireNonNull(json, "json cannot be null");
        Objects.requireNonNull(type, "type cannot be null");
        try {
            return GSON.fromJson(json, type);
        } catch (JsonSyntaxException e) {
            throw new IllegalArgumentException("Failed to parse JSON into " + type.getTypeName() + ": " + e.getMessage(), e);
        }
    }

    public static Gson getGson() {
        return GSON;
    }
}
