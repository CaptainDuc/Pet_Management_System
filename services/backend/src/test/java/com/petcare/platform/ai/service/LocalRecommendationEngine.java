package com.petcare.platform.ai.service;

import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.nio.file.Files;
import java.nio.file.Path;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.awaitility.Awaitility.await;

final class LocalRecommendationEngine implements AutoCloseable {
    private final Process python;
    final String url;
    final String key;

    LocalRecommendationEngine() throws IOException {
        this("recommendation", "", java.util.UUID.randomUUID().toString());
    }

    LocalRecommendationEngine(String service, String setup, String key) throws IOException {
        this.key = key;
        // Bind in Python so the ephemeral port isn't released between discovery and startup.
        var root = Path.of("../..").toAbsolutePath().normalize();
        var interpreter = root.resolve(System.getProperty("os.name").startsWith("Windows")
                ? ".venv/Scripts/python.exe" : ".venv/bin/python");
        var builder = new ProcessBuilder(Files.exists(interpreter) ? interpreter.toString() : "python", "-B", "-c", setup + "\n" + """
                import socket, sys, threading, uvicorn
                sock = socket.socket()
                sock.bind(('127.0.0.1', 0))
                server = uvicorn.Server(uvicorn.Config('main:app', log_level='error'))
                def shutdown():
                    sys.stdin.read()
                    server.should_exit = True
                threading.Thread(target=shutdown, daemon=True).start()
                print(sock.getsockname()[1], flush=True)
                server.run(sockets=[sock])
                """).directory(root.resolve("ai").resolve(service).toFile()).redirectError(ProcessBuilder.Redirect.INHERIT);
        for (String name : java.util.List.of("GROQ_API_KEY", "GEMINI_API_KEY", "OPENROUTER_API_KEY"))
            builder.environment().remove(name);
        builder.environment().put("INTERNAL_API_KEY", key);
        python = builder.start();
        url = "http://127.0.0.1:" + Integer.parseInt(python.inputReader().readLine());
        try (var client = HttpClient.newHttpClient()) {
            var health = HttpRequest.newBuilder(URI.create(url + "/health")).build();
            await().atMost(30, SECONDS).ignoreExceptions().until(() ->
                    client.send(health, HttpResponse.BodyHandlers.discarding()).statusCode() == 200);
        } catch (RuntimeException error) {
            python.getOutputStream().close();
            throw error;
        }
    }

    @Override public void close() throws IOException {
        python.getOutputStream().close();
        try {
            if (!python.waitFor(10, SECONDS)) python.destroyForcibly();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            python.destroyForcibly();
        }
    }
}
