package com.modlens.desktop;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/**
 * Keeps one desktop app per user. Two copies would share one database and one game connection, saving
 * everything twice and racing on mod files. The first copy holds a lock file and listens on a loopback port;
 * a second launch asks it to show its window and then exits.
 */
public final class SingleInstance implements AutoCloseable {

    private static final String SHOW = "show";

    private final FileChannel channel;
    private final FileLock lock;
    private final ServerSocket server;

    private SingleInstance(FileChannel channel, FileLock lock, ServerSocket server) {
        this.channel = channel;
        this.lock = lock;
        this.server = server;
    }

    /**
     * Becomes the running copy, or hands over to the one already running.
     *
     * @param directory  where the lock and port files live (the app's data folder)
     * @param onShow     run on a background thread when a later launch asks this copy to show itself
     * @return this copy's guard (keep it for the life of the app), or null if another copy is running
     *         and was asked to show itself
     */
    public static SingleInstance acquire(Path directory, Runnable onShow) throws IOException {
        Files.createDirectories(directory);
        Path lockFile = directory.resolve("desktop.lock");
        Path portFile = directory.resolve("desktop.port");

        FileChannel channel = FileChannel.open(lockFile, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        FileLock lock;
        try {
            lock = channel.tryLock();
        } catch (OverlappingFileLockException alreadyHeldHere) {
            lock = null;
        }
        if (lock == null) {
            channel.close();
            signalRunningCopy(portFile);
            return null;
        }

        ServerSocket server = new ServerSocket();
        server.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0));
        // A separate file: Windows file locks are mandatory, so a second copy could not read the lock file itself.
        Files.writeString(portFile, String.valueOf(server.getLocalPort()), StandardCharsets.US_ASCII);
        Thread listener = new Thread(() -> listen(server, onShow), "modlens-single-instance");
        listener.setDaemon(true);
        listener.start();
        return new SingleInstance(channel, lock, server);
    }

    private static void listen(ServerSocket server, Runnable onShow) {
        while (!server.isClosed()) {
            try (Socket socket = server.accept()) {
                socket.setSoTimeout(2000);
                var reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
                if (SHOW.equals(reader.readLine())) onShow.run();
            } catch (IOException ignored) {
                // A closed server ends the loop; a broken or silent client is simply dropped.
            }
        }
    }

    private static void signalRunningCopy(Path portFile) throws IOException {
        int port = Integer.parseInt(Files.readString(portFile, StandardCharsets.US_ASCII).strip());
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 2000);
            OutputStream out = socket.getOutputStream();
            out.write((SHOW + "\n").getBytes(StandardCharsets.US_ASCII));
            out.flush();
        }
    }

    @Override
    public void close() throws IOException {
        server.close();
        lock.release();
        channel.close();
    }
}
