package org.mvel.intellij;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class LspServerLaunchTest {

    private static Path resolveServerJar() {
        String prop = System.getProperty("mvel3.test.serverJar");
        if (prop != null) {
            Path jar = Path.of(prop);
            assertTrue(Files.exists(jar),
                "Server JAR not found at system property path: " + jar);
            return jar;
        }
        Path jar = Path.of(
            "../mvel3-lsp-server/target/mvel3-lsp-server-jar-with-dependencies.jar");
        assertTrue(Files.exists(jar),
            "Server JAR not found — run './mvn clean install' first");
        return jar;
    }

    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    void server_starts_and_responds_to_initialize() throws Exception {
        Path serverJar = resolveServerJar();
        String javaExe = JavaResolver.resolve("", System.getenv("JAVA_HOME"));

        Process process = new ProcessBuilder(javaExe, "-jar",
                serverJar.toString())
            .redirectErrorStream(false)
            .start();

        try (OutputStream out = process.getOutputStream();
             InputStream in = process.getInputStream()) {

            String initRequest =
                "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\","
                + "\"params\":{\"processId\":null,\"rootUri\":null,"
                + "\"capabilities\":{}}}";
            sendLspMessage(out, initRequest);

            String response = readLspMessage(in);
            assertNotNull(response, "Server should respond to initialize");
            assertTrue(response.contains("\"result\""),
                "Response should contain result: " + response);
            assertTrue(response.contains("capabilities"),
                "Result should contain capabilities: " + response);
        } finally {
            process.destroyForcibly();
            process.waitFor(5, TimeUnit.SECONDS);
        }
    }

    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    void server_shuts_down_cleanly() throws Exception {
        Path serverJar = resolveServerJar();
        String javaExe = JavaResolver.resolve("", System.getenv("JAVA_HOME"));

        Process process = new ProcessBuilder(javaExe, "-jar",
                serverJar.toString())
            .redirectErrorStream(false)
            .start();

        try (OutputStream out = process.getOutputStream();
             InputStream in = process.getInputStream()) {

            String initRequest =
                "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\","
                + "\"params\":{\"processId\":null,\"rootUri\":null,"
                + "\"capabilities\":{}}}";
            sendLspMessage(out, initRequest);
            readLspMessage(in);

            String initialized =
                "{\"jsonrpc\":\"2.0\",\"method\":\"initialized\","
                + "\"params\":{}}";
            sendLspMessage(out, initialized);

            String shutdown =
                "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"shutdown\","
                + "\"params\":null}";
            sendLspMessage(out, shutdown);
            readLspMessage(in);

            String exit =
                "{\"jsonrpc\":\"2.0\",\"method\":\"exit\","
                + "\"params\":null}";
            sendLspMessage(out, exit);

            assertTrue(process.waitFor(10, TimeUnit.SECONDS),
                "Server should exit within 10 seconds");
            assertEquals(0, process.exitValue(),
                "Server should exit with code 0");
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
                process.waitFor(5, TimeUnit.SECONDS);
            }
        }
    }

    private void sendLspMessage(OutputStream out, String content)
            throws IOException {
        byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
        String header = "Content-Length: " + bytes.length + "\r\n\r\n";
        out.write(header.getBytes(StandardCharsets.UTF_8));
        out.write(bytes);
        out.flush();
    }

    private String readLspMessage(InputStream in) throws IOException {
        ByteArrayOutputStream headerBuf = new ByteArrayOutputStream();
        int consecutive = 0;
        while (consecutive < 4) {
            int b = in.read();
            if (b == -1) return null;
            headerBuf.write(b);
            if ((b == '\r' && (consecutive == 0 || consecutive == 2))
                    || (b == '\n' && (consecutive == 1 || consecutive == 3))) {
                consecutive++;
            } else {
                consecutive = 0;
            }
        }

        String headers = headerBuf.toString(StandardCharsets.UTF_8);
        int contentLength = -1;
        for (String line : headers.split("\r\n")) {
            if (line.toLowerCase().startsWith("content-length:")) {
                contentLength = Integer.parseInt(
                    line.substring("content-length:".length()).trim());
            }
        }
        assertTrue(contentLength > 0, "Content-Length header required");
        byte[] body = in.readNBytes(contentLength);
        return new String(body, StandardCharsets.UTF_8);
    }
}
