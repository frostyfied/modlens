package com.modlens.desktop.discovery;

import com.modlens.core.protocol.JsonCodec;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Optional;

/**
 * Discovers active Minecraft game instances by searching for session discovery files.
 */
public final class InstanceDiscovery {

    public record DiscoveredSession(
            String sessionId,
            String authToken,
            int port,
            String minecraftVersion,
            String loader,
            long pid,
            long startedAtEpochMs
    ) {}

    private static final List<Path> SEARCH_PATHS = List.of(
            Paths.get("modlens-session.json"),
            Paths.get("run/modlens-session.json"),
            Paths.get("neoforge/run/modlens-session.json"),
            Paths.get("../neoforge/run/modlens-session.json")
    );

    private InstanceDiscovery() {}

    /**
     * Attempts to find an active session discovery file in standard locations.
     */
    public static Optional<DiscoveredSession> findActiveSession() {
        for (Path path : SEARCH_PATHS) {
            Optional<DiscoveredSession> session = readSessionFile(path);
            if (session.isPresent()) {
                return session;
            }
        }
        return Optional.empty();
    }

    /**
     * Reads and parses a session discovery file from an explicit path.
     */
    public static Optional<DiscoveredSession> readSessionFile(Path path) {
        if (!Files.exists(path) || !Files.isRegularFile(path)) {
            return Optional.empty();
        }
        try {
            String json = Files.readString(path);
            DiscoveredSession session = JsonCodec.fromJson(json, DiscoveredSession.class);
            return Optional.ofNullable(session);
        } catch (IOException | IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}
