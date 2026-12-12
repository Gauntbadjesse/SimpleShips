package simpleships;
/*
 * SimpleShips
 * Copyright (c) 2026, Jere McDevitt
 *
 * Licensed under the MIT License.
 * See LICENSE file in the project root for full license information.
 */

import com.sun.net.httpserver.HttpServer;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.UUID;
import java.util.concurrent.Executors;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

/**
 * Ships the helm wheel / seat textures to players.
 *
 * The pack (built into the jar) is copied to
 * plugins/SimpleShipsPlugin/SimpleShips-resourcepack.zip.  If
 * resource-pack.serve is on, a tiny HTTP server hands it out and every
 * joining player is sent it.  Server owners who already run a pack can
 * turn serving off and merge the zip into theirs instead.
 */
public class ResourcePackServer implements Listener {
	static final String PACK_FILE = "SimpleShips-resourcepack.zip";
	/** The pack as committed to the repo (resourcepack-dist/), served by GitHub. */
	static final String DEFAULT_URL = "https://raw.githubusercontent.com/Gauntbadjesse/SimpleShips/main/resourcepack-dist/" + PACK_FILE;
	private static final UUID PACK_ID = UUID.fromString("5a1b5e5f-0c1d-4e1a-9b51-51e5e5e5a1b5");

	private final SimpleShipsPlugin plugin;
	private HttpServer http;
	private byte[] packBytes;
	private byte[] sha1;
	private String url;
	private boolean required;
	private Component prompt;

	public ResourcePackServer(SimpleShipsPlugin plugin) {
		this.plugin = plugin;
	}

	public void start() {
		File out = new File(plugin.getDataFolder(), PACK_FILE);
		try (InputStream in = plugin.getResource(PACK_FILE)) {
			if( in == null ) {
				plugin.getLogger().severe("Resource pack missing from the jar");
				return;
			}
			plugin.getDataFolder().mkdirs();
			Files.copy(in, out.toPath(), StandardCopyOption.REPLACE_EXISTING);
			packBytes = Files.readAllBytes(out.toPath());
			sha1 = MessageDigest.getInstance("SHA-1").digest(packBytes);
		} catch(Exception ex) {
			plugin.getLogger().severe("Could not prepare the resource pack: " + ex.getMessage());
			return;
		}

		ConfigurationSection cfg = plugin.getConfig().getConfigurationSection("resource-pack");
		boolean serve = cfg == null || cfg.getBoolean("serve", true);
		int port = cfg == null ? 8163 : cfg.getInt("port", 8163);
		String host = cfg == null ? "" : cfg.getString("public-host", "");
		required = cfg != null && cfg.getBoolean("required", false);
		prompt = Component.text("NewLifeSMP needs this pack for ship helms, seats and the Diamond Upgrade Template.", NamedTextColor.GOLD);

		plugin.getLogger().info("Resource pack written to " + out.getPath() + " (sha1 " + HexFormat.of().formatHex(sha1) + ")");

		// Preferred: a public download link (works on hosted servers with no extra port)
		String external = cfg == null ? DEFAULT_URL : cfg.getString("url", DEFAULT_URL);
		if( external != null && !external.isBlank() ) {
			url = external.trim();
			plugin.getLogger().info("Sending players the resource pack from " + url);
			for(Player player : Bukkit.getOnlinePlayers())
				send(player);
			return;
		}

		if( !serve )
			return;

		if( host == null || host.isBlank() )
			host = Bukkit.getIp();
		if( host == null || host.isBlank() ) {
			host = "localhost";
			plugin.getLogger().warning("resource-pack.public-host is not set; using localhost. Set it to your server's public address so other players can download the pack.");
		}
		url = "http://" + host + ":" + port + "/" + PACK_FILE + "?v=" + HexFormat.of().formatHex(sha1, 0, 4);

		try {
			http = HttpServer.create(new InetSocketAddress(port), 0);
			http.createContext("/" + PACK_FILE, exchange -> {
					exchange.getResponseHeaders().add("Content-Type", "application/zip");
					exchange.sendResponseHeaders(200, packBytes.length);
					try (OutputStream os = exchange.getResponseBody()) {
						os.write(packBytes);
					}
				});
			http.setExecutor(Executors.newSingleThreadExecutor(r -> {
						Thread t = new Thread(r, "SimpleShips-ResourcePack");
						t.setDaemon(true);
						return t;
					}));
			http.start();
			plugin.getLogger().info("Serving resource pack at " + url);
		} catch(IOException ex) {
			http = null;
			url = null;
			plugin.getLogger().severe("Could not start the resource pack server on port " + port + ": " + ex.getMessage());
			return;
		}

		for(Player player : Bukkit.getOnlinePlayers())
			send(player);
	}

	public void stop() {
		if( http != null ) {
			http.stop(0);
			http = null;
		}
	}

	@EventHandler
	public void onJoin(PlayerJoinEvent event) {
		send(event.getPlayer());
	}

	private void send(Player player) {
		if( url == null || sha1 == null )
			return;
		player.addResourcePack(PACK_ID, url, sha1, null, required);
	}
}
