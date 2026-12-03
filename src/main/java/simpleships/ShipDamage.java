package simpleships;
/*
 * SimpleShips
 * Copyright (c) 2026, Jere McDevitt
 *
 * Licensed under the MIT License.
 * See LICENSE file in the project root for full license information.
 */

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.Tag;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.joml.Vector3f;

/**
 * Hull damage.  Ramming something at speed breaches the hull: each leak
 * lets water in, and once the ship is full of water she sinks to the
 * bottom as a wreck.  The crew patch a leak by right-clicking the spray
 * of water on the deck with planks; once every leak is patched the water
 * is slowly bailed out again.
 */
final class ShipDamage {
	static final String LEAK_TAG = "LEAK";
	private static final Random RANDOM = new Random();

	final class Leak {
		final Vector3f spot;      // ship offset of the deck cell the water sprays from
		Interaction hitbox;
		Leak(Vector3f spot) { this.spot = spot; }
	}

	private final Ship ship;
	final List<Leak> leaks = new ArrayList<>();
	/** 0 = dry, 1 = full of water (she sinks) */
	float flooding;
	boolean sinking;
	private int ticks;
	private int warned;

	ShipDamage(Ship ship) {
		this.ship = ship;
	}

	boolean isDamaged() {
		return sinking || !leaks.isEmpty() || flooding > 0.001f;
	}

	/** Speed left with this much water aboard. */
	float speedMultiplier() {
		return 1f - 0.6f * flooding;
	}

	/** How far below her normal waterline the hull rides (stays under half a block). */
	float riding() {
		return 0.4f * flooding;
	}

	/** Called when the ship runs into something.  @param impact 0..1 of full speed */
	void onCrash(float impact) {
		Configuration cfg = SimpleShipsPlugin.configuration;
		Location at = ship.helmAnchor.getLocation();
		if( !cfg.damageEnabled || impact * 100f < cfg.minImpactPercent ) {
			at.getWorld().playSound(at, Sound.BLOCK_WOOD_HIT, 1f, 0.6f);
			ship.crewActionBar(Component.text("Blocked ahead - all stop", NamedTextColor.RED));
			return;
		}
		int newLeaks = 1 + (impact >= 0.65f ? 1 : 0) + (impact >= 0.9f ? 1 : 0);
		newLeaks = Math.min(newLeaks, cfg.maxLeaks - leaks.size());
		for(int i = 0; i < newLeaks; i++) {
			Vector3f spot = pickLeakSpot();
			if( spot == null )
				break;
			Leak leak = new Leak(spot);
			leak.hitbox = spawnHitbox(spot);
			leaks.add(leak);
		}
		at.getWorld().playSound(at, Sound.ENTITY_ZOMBIE_BREAK_WOODEN_DOOR, 2f, 0.6f);
		at.getWorld().playSound(at, Sound.BLOCK_WOOD_BREAK, 2f, 0.5f);
		at.getWorld().playSound(at, Sound.ENTITY_GENERIC_SPLASH, 1.5f, 0.8f);
		ship.crewMessage("§c§lCRASH! §cThe hull is breached (" + leaks.size() + (leaks.size() == 1 ? " leak" : " leaks")
										 + "). Right-click the spraying water with planks to patch it before she sinks!");
	}

	/** A deck spot above the bottom of the hull, away from the ones already leaking. */
	private Vector3f pickLeakSpot() {
		Map<Long, List<Float>> columns = new HashMap<>();
		Set<Long> cells = new HashSet<>();
		float minY = Float.MAX_VALUE;
		for(MaterializedBlock mb : ship.shipBlocks) {
			if( mb.data() == null )
				continue;
			Vector3f o = mb.offset();
			long col = ((long)Math.round(o.x) << 32) ^ (Math.round(o.z) & 0xffffffffL);
			columns.computeIfAbsent(col, k -> new ArrayList<>()).add(o.y);
			cells.add(ShipDeck.key(Math.round(o.x), Math.round(o.y), Math.round(o.z)));
			minY = Math.min(minY, o.y);
		}
		Set<Long> taken = new HashSet<>();
		for(Leak l : leaks)
			taken.add(((long)Math.round(l.spot.x) << 32) ^ (Math.round(l.spot.z) & 0xffffffffL));

		List<Vector3f> choices = new ArrayList<>();
		for(var e : columns.entrySet()) {
			if( taken.contains(e.getKey()) )
				continue;
			float bottom = Float.MAX_VALUE;
			for(float y : e.getValue())
				bottom = Math.min(bottom, y);
			if( bottom > minY + 1 )
				continue; // not part of the bottom of the hull
			int x = (int)(e.getKey() >> 32), z = (int)(long)e.getKey().intValue();
			// walk up to the first open space: that is where the crew stands
			int y = Math.round(bottom);
			while( cells.contains(ShipDeck.key(x, y + 1, z)) )
				y++;
			if( y - bottom > 4 )
				continue; // under a mast or cabin, out of reach
			choices.add(new Vector3f(x, y + 1, z));
		}
		if( choices.isEmpty() )
			return null;
		return choices.get(RANDOM.nextInt(choices.size()));
	}

	private Interaction spawnHitbox(Vector3f spot) {
		Location loc = ship.cellBase(spot);
		Interaction hit = loc.getWorld().spawn(loc, Interaction.class, i -> {
				i.setInteractionWidth(0.9f);
				i.setInteractionHeight(0.6f);
				i.setResponsive(true);
				i.setPersistent(false);
				i.getPersistentDataContainer().set(Ship.CONTROL_KEY, PersistentDataType.STRING, LEAK_TAG);
				i.getPersistentDataContainer().set(Constants.SHIP_HELM_ID_KEY, PersistentDataType.STRING, ship.getUniqueIdStr());
			});
		Constants.markShipComponent(hit);
		return hit;
	}

	/** Keep the leak hitboxes on the moving deck. */
	void moveMarkers() {
		for(Leak l : leaks)
			if( l.hitbox != null && l.hitbox.isValid() )
				l.hitbox.teleport(ship.cellBase(l.spot));
	}

	/** Every ship update: water comes in, or is bailed out. */
	void tick() {
		if( sinking )
			return;
		Configuration cfg = SimpleShipsPlugin.configuration;
		ticks++;
		int updateTicks = Math.max(1, cfg.updateTicks);
		if( !leaks.isEmpty() ) {
			flooding += leaks.size() * updateTicks / (cfg.floodSecondsPerLeak * 20f);
			if( ticks % 3 == 0 ) {
				for(Leak l : leaks) {
					Location at = ship.cellBase(l.spot).add(0, 0.1, 0);
					at.getWorld().spawnParticle(Particle.SPLASH, at, 12, 0.25, 0.1, 0.25, 0.2);
					at.getWorld().spawnParticle(Particle.FALLING_WATER, at.clone().add(0, 0.6, 0), 4, 0.2, 0.2, 0.2, 0);
				}
			}
			if( ticks % 30 == 0 ) {
				Location at = ship.cellBase(leaks.get(0).spot);
				at.getWorld().playSound(at, Sound.BLOCK_BUBBLE_COLUMN_UPWARDS_AMBIENT, 1f, 0.8f);
			}
			if( flooding >= 0.5f && warned < 1 ) {
				warned = 1;
				ship.crewMessage("§6She's half full of water! Patch the leaks!");
			}
			if( flooding >= 0.8f && warned < 2 ) {
				warned = 2;
				ship.crewMessage("§c§lShe's going under! Patch the leaks NOW!");
				Location at = ship.helmAnchor.getLocation();
				at.getWorld().playSound(at, Sound.BLOCK_BELL_USE, 2f, 0.7f);
			}
			if( flooding >= 1f ) {
				flooding = 1f;
				ship.startSinking();
				return;
			}
		} else if( flooding > 0f ) {
			flooding = Math.max(0f, flooding - updateTicks / (cfg.bailSeconds * 20f));
			if( flooding < 0.5f )
				warned = 0;
		}
		if( isDamaged() && ticks % 20 == 0 )
			ship.crewActionBar(status(), true);
	}

	Component status() {
		if( leaks.isEmpty() )
			return Component.text("Bailing out water: " + Math.round(flooding * 100) + "% flooded", NamedTextColor.AQUA);
		return Component.text("⚠ " + leaks.size() + (leaks.size() == 1 ? " leak" : " leaks") + " • "
													+ Math.round(flooding * 100) + "% flooded • patch with planks", NamedTextColor.RED);
	}

	/** Right-clicked a leak. */
	void patch(Player player, Interaction hitbox) {
		Leak leak = null;
		for(Leak l : leaks)
			if( l.hitbox != null && l.hitbox.getUniqueId().equals(hitbox.getUniqueId()) )
				leak = l;
		if( leak == null ) {
			hitbox.remove();
			return;
		}
		ItemStack hand = player.getInventory().getItemInMainHand();
		if( hand.isEmpty() || !Tag.PLANKS.isTagged(hand.getType()) ) {
			player.sendActionBar(Component.text("Hold planks to patch this leak", NamedTextColor.YELLOW));
			return;
		}
		if( player.getGameMode() != GameMode.CREATIVE )
			hand.subtract(1);
		leak.hitbox.remove();
		leaks.remove(leak);
		Location at = hitbox.getLocation();
		at.getWorld().playSound(at, Sound.BLOCK_WOOD_PLACE, 1f, 0.8f);
		at.getWorld().playSound(at, Sound.BLOCK_SMITHING_TABLE_USE, 0.8f, 1.2f);
		at.getWorld().spawnParticle(Particle.BLOCK, at.clone().add(0, 0.3, 0), 20, 0.3, 0.2, 0.3, Material.OAK_PLANKS.createBlockData());
		if( leaks.isEmpty() )
			ship.crewMessage("§aAll leaks patched! The crew starts bailing out the water.");
		else
			ship.crewMessage("§eLeak patched - " + leaks.size() + " to go.");
	}

	/** Remove the hitboxes and forget the damage (ship anchored or sank). */
	void clear() {
		for(Leak l : leaks)
			if( l.hitbox != null )
				l.hitbox.remove();
		leaks.clear();
		flooding = 0f;
		sinking = false;
		warned = 0;
	}

	/** Hitboxes only; the water stays (used when she starts to sink). */
	void removeHitboxes() {
		for(Leak l : leaks)
			if( l.hitbox != null )
				l.hitbox.remove();
		leaks.clear();
	}
}
