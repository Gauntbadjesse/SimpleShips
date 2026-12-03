package simpleships;
/*
 * SimpleShips
 * Copyright (c) 2026, Jere McDevitt
 *
 * Licensed under the MIT License.
 * See LICENSE file in the project root for full license information.
 */

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Remembers who owns which ship (by helm id) in plugins/SimpleShipsPlugin/ships.yml,
 * so the per-player ship limit also counts ships in unloaded chunks.
 */
public final class ShipRegistry {
	public static final NamespacedKey OWNER_KEY = new NamespacedKey(Constants.NAME_SPACE, "ship_owner");
	public static final String UNLIMITED_PERMISSION = "simpleships.ships.unlimited";

	private static File file;
	private static final Map<UUID, List<String>> owned = new HashMap<>();
	static int defaultMaxShips = 3;

	private ShipRegistry() {}

	static void load(JavaPlugin plugin) {
		defaultMaxShips = plugin.getConfig().getInt("max-ships-per-player", 3);
		file = new File(plugin.getDataFolder(), "ships.yml");
		owned.clear();
		if( !file.exists() )
			return;
		YamlConfiguration yml = YamlConfiguration.loadConfiguration(file);
		ConfigurationSection sec = yml.getConfigurationSection("owners");
		if( sec == null )
			return;
		for(String key : sec.getKeys(false)) {
			try {
				owned.put(UUID.fromString(key), new ArrayList<>(sec.getStringList(key)));
			} catch(IllegalArgumentException ignored) {
			}
		}
	}

	private static void save() {
		if( file == null )
			return;
		YamlConfiguration yml = new YamlConfiguration();
		for(Map.Entry<UUID, List<String>> e : owned.entrySet())
			if( !e.getValue().isEmpty() )
				yml.set("owners." + e.getKey(), e.getValue());
		try {
			yml.save(file);
		} catch(IOException ex) {
			SimpleShipsPlugin.LOG(1, "Could not save ships.yml: %s", ex.getMessage());
		}
	}

	static int count(UUID owner) {
		List<String> ids = owned.get(owner);
		return ids == null ? 0 : ids.size();
	}

	/** -1 = unlimited */
	static int maxShips(Player player) {
		if( player.hasPermission(UNLIMITED_PERMISSION) )
			return -1;
		int fromPerms = ShipRules.shipCapFromPermissions(player);
		return fromPerms == -2 ? defaultMaxShips : fromPerms;
	}

	static void add(UUID owner, String shipId) {
		owned.computeIfAbsent(owner, k -> new ArrayList<>()).add(shipId);
		save();
	}

	static void remove(String shipId) {
		boolean changed = false;
		for(List<String> ids : owned.values())
			changed |= ids.remove(shipId);
		if( changed )
			save();
	}
}
