package com.loadbalancer;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.Random;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

public class LoadBalancer {

    private static final List<String> backends = new ArrayList<>();
    private static final AtomicInteger roundRobinIndex = new AtomicInteger(0);
    private static final Random random = new Random();
    private static String algorithm = "round-robin";

    private static final HttpClient client = HttpClient.newHttpClient();

    public static void main(String[] args) throws Exception {

        loadConfig();

        HttpServer server = HttpServer.create(
                new java.net.InetSocketAddress(7070), 0);

        server.createContext("/", LoadBalancer::handleRequest);

        server.setExecutor(Executors.newFixedThreadPool(20));

        System.out.println("Java Load Balancer Started");
        System.out.println("Algorithm: " + algorithm);
        System.out.println("Backends: " + backends);
        System.out.println("Listening on port 7070");

        server.start();
    }

    private static void loadConfig() throws IOException {

        Properties properties = new Properties();

        Path configPath = Path.of("config.properties");

        try (InputStream input = Files.newInputStream(configPath)) {
            properties.load(input);
        }

        algorithm = properties.getProperty(
                "algorithm", "round-robin").trim().toLowerCase();

        String backendList = properties.getProperty("backends");

        if (backendList == null || backendList.isBlank()) {
            throw new IllegalArgumentException(
                    "No backends configured");
        }

        for (String backend : backendList.split(",")) {
            backends.add(backend.trim());
        }
    }

    private static void handleRequest(HttpExchange exchange) {

        try {

            if (backends.isEmpty()) {
                sendResponse(exchange, 500,
                        "No backend servers configured");
                return;
            }

            String backend = selectBackend();

            String path = exchange.getRequestURI().getPath();

            String query = exchange.getRequestURI().getQuery();

            if (query != null && !query.isEmpty()) {
                path += "?" + query;
            }

            URI target = URI.create(backend + path);

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(target)
                    .method(
                            exchange.getRequestMethod(),
                            HttpRequest.BodyPublishers.noBody())
                    .build();

            HttpResponse<String> response =
                    client.send(
                            request,
                            HttpResponse.BodyHandlers.ofString());

            sendResponse(
                    exchange,
                    response.statusCode(),
                    response.body());

        } catch (Exception e) {

            e.printStackTrace();

            try {
                sendResponse(
                        exchange,
                        502,
                        "Load balancer error: " + e.getMessage());
            } catch (IOException ignored) {
            }
        }
    }

    private static String selectBackend() {

        if (algorithm.equals("random")) {

            int index = random.nextInt(backends.size());

            return backends.get(index);
        }

        int index =
                roundRobinIndex.getAndUpdate(
                        i -> (i + 1) % backends.size());

        return backends.get(index);
    }

    private static void sendResponse(
            HttpExchange exchange,
            int statusCode,
            String response) throws IOException {

        byte[] bytes =
                response.getBytes(StandardCharsets.UTF_8);

        exchange.sendResponseHeaders(
                statusCode,
                bytes.length);

        try (OutputStream output =
                     exchange.getResponseBody()) {

            output.write(bytes);
        }
    }
}