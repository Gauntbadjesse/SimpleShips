package simpleships;
/*
 * SimpleShips
 * Copyright (c) 2026, Jere McDevitt
 *
 * Licensed under the MIT License.
 * See LICENSE file in the project root for full license information.
 */

import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

/**
 * Custom recipes only show up in the vanilla recipe book once a
 * player has "discovered" them.  This unlocks every SimpleShips
 * recipe for each player as they join, so the helm, seat, entity
 * pad and parrot perch appear in the crafting menu.
 */
public class RecipeUnlocker implements Listener {
	static final List<NamespacedKey> RECIPE_KEYS = List.of(
		Constants.SHIP_HELM_RECIPE_KEY,
		Constants.PASSENGER_SEAT_RECIPE_KEY,
		Constants.ENTITY_PAD_RECIPE_KEY,
		Constants.PARROT_PERCH_RECIPE_KEY
	);

	@EventHandler
	public void onJoin(PlayerJoinEvent event) {
		unlockFor(event.getPlayer());
	}

	/** Unlock for players already online (e.g. after /reload). */
	public void unlockForOnlinePlayers() {
		for(Player player : Bukkit.getOnlinePlayers())
			unlockFor(player);
	}

	static void unlockFor(Player player) {
		player.discoverRecipes(RECIPE_KEYS);
	}
}
