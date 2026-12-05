package dev.leviathan;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import dev.leviathan.Settings.PackMode;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * The resource pack lives inside the plugin jar. This class zips it (deterministically), optionally serves it over
 * a tiny built-in web server, sends it to players and remembers who actually has it loaded, so everyone else
 * transparently gets the vanilla look instead of missing-texture cubes.
 */
public final class PackManager implements Listener {

    public static final UUID PACK_ID = UUID.fromString("7d2f5b6e-1c3a-4e8f-9a44-1e5a1a7a0b01");
    private static final String EXPORT_NAME = "LeviathanTrident-ResourcePack.zip";

    private final LeviathanPlugin plugin;
    private final MiniMessage mm = MiniMessage.miniMessage();
    private final Set<UUID> loaded = new HashSet<>();

    private byte[] zip = new byte[0];
    private String sha1 = "";
    private byte[] sha1Bytes = new byte[0];
    private String url;
    private boolean assumeAll;
    private HttpServer http;
    private ExecutorService httpPool;

    public PackManager(LeviathanPlugin plugin) {
        this.plugin = plugin;
    }

    // ───────────────────────── lifecycle ─────────────────────────

    public void enable() {
        try {
            buildZip();
            exportZip();
        } catch (IOException | java.security.NoSuchAlgorithmException ex) {
            plugin.getLogger().severe("Could not build the built-in resource pack: " + ex);
            return;
        }
        startMode();
    }

    public void restart() {
        stopHttp();
        loaded.clear();
        startMode();
        for (Player p : Bukkit.getOnlinePlayers()) send(p);
    }

    public void disable() {
        stopHttp();
        loaded.clear();
    }

    private void buildZip() throws IOException, java.security.NoSuchAlgorithmException {
        List<String> names = new ArrayList<>();
        try (InputStream in = plugin.getResource("pack-index.txt")) {
            if (in == null) throw new IOException("pack-index.txt is missing from the jar");
            for (String line : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\\R")) {
                if (!line.isBlank()) names.add(line.trim());
            }
        }
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(bos)) {
            zos.setLevel(9);
            for (String name : names) {
                try (InputStream in = plugin.getResource("pack/" + name)) {
                    if (in == null) throw new IOException("Missing pack file in jar: " + name);
                    ZipEntry entry = new ZipEntry(name);
                    entry.setTimeLocal(LocalDateTime.of(2024, 1, 1, 0, 0)); // fixed => stable SHA-1
                    zos.putNextEntry(entry);
                    zos.write(in.readAllBytes());
                    zos.closeEntry();
                }
            }
        }
        zip = bos.toByteArray();
        sha1Bytes = MessageDigest.getInstance("SHA-1").digest(zip);
        sha1 = HexFormat.of().formatHex(sha1Bytes);
    }

    private void exportZip() throws IOException {
        Path dir = plugin.getDataFolder().toPath();
        Files.createDirectories(dir);
        Files.write(dir.resolve(EXPORT_NAME), zip);
    }

    private void startMode() {
        Settings s = plugin.settings();
        assumeAll = s.packMode == PackMode.NONE;
        url = null;
        switch (s.packMode) {
            case BUILTIN -> startHttp(s);
            case URL -> {
                if (s.packUrl.isBlank()) {
                    plugin.getLogger().warning("resource-pack.mode is URL but resource-pack.url is empty; the pack will not be sent.");
                } else {
                    url = s.packUrl;
                }
            }
            case NONE -> plugin.getLogger().info("Resource pack mode NONE: assuming every player has the pack installed.");
        }
    }

    private void startHttp(Settings s) {
        try {
            String host = resolveHost(s);
            String fileName = "LeviathanTrident-" + sha1.substring(0, 8) + ".zip";
            http = HttpServer.create(new InetSocketAddress(s.packBind, s.packPort), 0);
            http.createContext("/" + fileName, this::serve);
            httpPool = Executors.newFixedThreadPool(2, r -> {
                Thread t = new Thread(r, "LeviathanTrident-PackServer");
                t.setDaemon(true);
                return t;
            });
            http.setExecutor(httpPool);
            http.start();
            url = "http://" + host + ":" + s.packPort + "/" + fileName;
            plugin.getLogger().info("Serving the built-in resource pack at " + url + " (sha1 " + sha1 + ")");
        } catch (IOException | RuntimeException | LinkageError ex) {
            plugin.getLogger().warning("Could not start the built-in pack server on port " + s.packPort + ": " + ex
                    + ". Open/choose another port, or use resource-pack.mode URL with the exported zip.");
            stopHttp();
        }
    }

    private String resolveHost(Settings s) {
        if (!s.packHost.isBlank()) return s.packHost;
        String ip = Bukkit.getIp();
        if (ip != null && !ip.isBlank()) return ip;
        String fallback = "localhost";
        try {
            fallback = InetAddress.getLocalHost().getHostAddress();
        } catch (IOException ignored) {
            // keep localhost
        }
        plugin.getLogger().warning("resource-pack.host is empty. Using " + fallback
                + " which players outside your network can't reach; set resource-pack.host to your public IP/domain.");
        return fallback;
    }

    private void serve(HttpExchange ex) {
        try (ex) {
            byte[] body = zip;
            ex.getResponseHeaders().set("Content-Type", "application/zip");
            if ("HEAD".equalsIgnoreCase(ex.getRequestMethod())) {
                ex.getResponseHeaders().set("Content-Length", String.valueOf(body.length));
                ex.sendResponseHeaders(200, -1);
            } else {
                ex.sendResponseHeaders(200, body.length);
                ex.getResponseBody().write(body);
            }
        } catch (IOException ignored) {
            // client went away mid-download
        }
    }

    private void stopHttp() {
        if (http != null) {
            http.stop(0);
            http = null;
        }
        if (httpPool != null) {
            httpPool.shutdownNow();
            httpPool = null;
        }
    }

    // ───────────────────────── sending / tracking ─────────────────────────

    public void send(Player player) {
        if (url == null) return;
        Settings s = plugin.settings();
        byte[] hash = null;
        if (s.packMode == PackMode.BUILTIN) {
            hash = sha1Bytes;
        } else if (s.packUrlSha1.length() == 40) {
            try {
                hash = HexFormat.of().parseHex(s.packUrlSha1);
            } catch (IllegalArgumentException ignored) {
                // invalid hex: send without a hash
            }
        }
        player.setResourcePack(PACK_ID, url, hash, mm.deserialize(s.packPrompt), s.packForce);
    }

    public boolean hasPack(Player player) {
        return assumeAll || loaded.contains(player.getUniqueId());
    }

    /** Makes an effect entity (hidden by default) visible to everyone who has the pack. */
    public void reveal(Entity entity) {
        for (Player p : entity.getWorld().getPlayers()) {
            if (hasPack(p)) p.showEntity(plugin, entity);
        }
    }

    public String url() { return url; }

    public String sha1() { return sha1; }

    public Path exportedFile() { return plugin.getDataFolder().toPath().resolve(EXPORT_NAME); }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        send(event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        loaded.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onStatus(PlayerResourcePackStatusEvent event) {
        if (!PACK_ID.equals(event.getID())) return;
        UUID id = event.getPlayer().getUniqueId();
        switch (event.getStatus()) {
            case SUCCESSFULLY_LOADED -> loaded.add(id);
            case DECLINED, FAILED_DOWNLOAD, FAILED_RELOAD, INVALID_URL, DISCARDED -> loaded.remove(id);
            default -> { /* ACCEPTED / DOWNLOADED: still in progress */ }
        }
    }
}
