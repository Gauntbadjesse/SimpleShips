package simpleships;
/*
 * SimpleShips
 * Copyright (c) 2026, Jere McDevitt
 *
 * Licensed under the MIT License.
 * See LICENSE file in the project root for full license information.
 */

import io.papermc.paper.entity.TeleportFlag;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.util.BoundingBox;

/**
 * Makes a sailing ship's deck walkable.
 *
 * The hull of a sailing ship is made of display entities, which have no
 * collision.  Around every player near the ship this places invisible
 * barrier blocks wherever the hull currently is (the floor under them and
 * any wall, rail or mast beside them) and takes them away again once the
 * player or the ship has moved on.  Players standing on the ship are
 * carried along with it as it sails and turns.
 */
final class ShipDeck {
	private final Ship ship;
	/** barrier blocks we placed, and what was there before */
	private final Map<Block, BlockData> barriers = new HashMap<>();
	/** pose (anchor x, anchor z, yaw) of the ship when each rider was last carried */
	private final Map<UUID, double[]> lastPose = new HashMap<>();
	private final Map<UUID, Integer> lastCarry = new HashMap<>();
	/** players standing on the ship this tick */
	private final Set<UUID> onboard = new HashSet<>();
	private int tick;

	ShipDeck(Ship ship) {
		this.ship = ship;
	}

	boolean isBarrier(Block block) {
		return barriers.containsKey(block);
	}

	Set<UUID> onboard() {
		return onboard;
	}

	static long key(int x, int y, int z) {
		return ((long)(x & 0x3FFFFFF) << 38) | ((long)(z & 0x3FFFFFF) << 12) | (y & 0xFFF);
	}

	/** World blocks the solid parts of the hull are in, for a ship pose. */
	private Set<Long> occupancy(Location anchor, float yaw) {
		Set<Long> cells = new HashSet<>();
		double th = Math.toRadians(ship.shipYawAtAssemble - yaw);
		double c = Math.cos(th), s = Math.sin(th);
		for(MaterializedBlock mb : ship.shipBlocks) {
			if( mb.data() == null || !mb.data().getMaterial().isSolid() )
				continue;
			var o = mb.offset();
			double x = anchor.getX() + o.x * c + o.z * s;
			double z = anchor.getZ() - o.x * s + o.z * c;
			double y = anchor.getY() + 0.05 + o.y;
			cells.add(key((int)Math.floor(x), (int)Math.floor(y), (int)Math.floor(z)));
		}
		return cells;
	}

	/**
	 * Called every ship update after the ship moved from (oldAnchor, oldYaw)
	 * to (newAnchor, newYaw).  Carries riders and refreshes the barriers.
	 */
	void update(Location oldAnchor, float oldYaw, Location newAnchor, float newYaw) {
		tick++;
		if( !SimpleShipsPlugin.configuration.walkableDecks ) {
			clear();
			return;
		}
		World world = newAnchor.getWorld();
		Collection<Player> near = world.getNearbyPlayers(newAnchor, ship.radius + 5);
		if( near.isEmpty() ) {
			clearBarriers(new HashSet<>());
			onboard.clear();
			lastPose.clear();
			lastCarry.clear();
			return;
		}

		boolean posed = oldAnchor.getX() != newAnchor.getX() || oldAnchor.getZ() != newAnchor.getZ() || oldYaw != newYaw;
		Set<Long> before = occupancy(oldAnchor, oldYaw);
		Set<Long> after = posed ? occupancy(newAnchor, newYaw) : before;

		Set<UUID> nowOnboard = new HashSet<>();
		Set<Block> needed = new HashSet<>();
		for(Player p : near) {
			if( p.getGameMode() == GameMode.SPECTATOR || p.isDead() || p.getVehicle() != null || p.isFlying() )
				continue;
			Location loc = p.getLocation();
			if( isStandingOnShip(world, loc, before) ) {
				UUID id = p.getUniqueId();
				nowOnboard.add(id);
				lastPose.putIfAbsent(id, new double[]{ oldAnchor.getX(), oldAnchor.getZ(), oldYaw });
				loc = carry(p, loc, newAnchor, newYaw);
			}
			collectBarriers(world, p, loc, after, needed);
		}
		lastPose.keySet().retainAll(nowOnboard);
		lastCarry.keySet().retainAll(nowOnboard);
		onboard.clear();
		onboard.addAll(nowOnboard);

		for(Block b : needed) {
			if( barriers.containsKey(b) )
				continue;
			Material t = b.getType();
			if( t == Material.AIR || t == Material.CAVE_AIR || t == Material.WATER ) {
				barriers.put(b, b.getBlockData().clone());
				b.setType(Material.BARRIER, false);
			}
		}
		clearBarriers(needed);
	}

	/** Something of the ship within three blocks below the player's feet, or one of our barriers. */
	private boolean isStandingOnShip(World world, Location loc, Set<Long> cells) {
		int bx = loc.getBlockX(), bz = loc.getBlockZ();
		int fy = (int)Math.floor(loc.getY() + 0.001);
		for(int y = fy - 1; y >= fy - 3; y--) {
			if( cells.contains(key(bx, y, bz)) || barriers.containsKey(world.getBlockAt(bx, y, bz)) )
				return true;
		}
		// standing on the edge of a barrier next to the column they are in
		Block under = world.getBlockAt(bx, fy - 1, bz);
		if( under.getType().isAir() ) {
			for(int dx = -1; dx <= 1; dx++)
				for(int dz = -1; dz <= 1; dz++)
					if( barriers.containsKey(world.getBlockAt(bx + dx, fy - 1, bz + dz)) )
						return true;
		}
		return false;
	}

	/**
	 * Move a rider with the ship.  Teleports are spaced by the player's ping
	 * so the client has confirmed the last one before the next is sent.
	 */
	private Location carry(Player p, Location loc, Location newAnchor, float newYaw) {
		UUID id = p.getUniqueId();
		double[] pose = lastPose.get(id);
		if( pose[0] == newAnchor.getX() && pose[1] == newAnchor.getZ() && pose[2] == newYaw )
			return loc;
		int interval = Math.max(1, Math.min(6, 1 + p.getPing() / 50));
		Integer last = lastCarry.get(id);
		if( last != null && tick - last < interval )
			return loc;

		double th = Math.toRadians(pose[2] - newYaw);
		double c = Math.cos(th), s = Math.sin(th);
		double vx = loc.getX() - pose[0], vz = loc.getZ() - pose[1];
		Location target = loc.clone();
		target.setX(newAnchor.getX() + vx * c + vz * s);
		target.setZ(newAnchor.getZ() - vx * s + vz * c);
		target.setYaw(loc.getYaw() + (newYaw - (float)pose[2]));

		p.teleport(target, TeleportFlag.Relative.VELOCITY_X, TeleportFlag.Relative.VELOCITY_Y,
							 TeleportFlag.Relative.VELOCITY_Z, TeleportFlag.Relative.VELOCITY_ROTATION);
		pose[0] = newAnchor.getX();
		pose[1] = newAnchor.getZ();
		pose[2] = newYaw;
		lastCarry.put(id, tick);
		return target;
	}

	/** Floor under the player and walls beside them, wherever the hull is. */
	private void collectBarriers(World world, Player p, Location loc, Set<Long> cells, Set<Block> needed) {
		int px = loc.getBlockX(), pz = loc.getBlockZ();
		int fy = (int)Math.floor(loc.getY() + 0.001);
		BoundingBox body = p.getBoundingBox().clone().shift(loc.getX() - p.getX(), loc.getY() - p.getY(), loc.getZ() - p.getZ());
		for(int dx = -1; dx <= 1; dx++) {
			for(int dz = -1; dz <= 1; dz++) {
				int x = px + dx, z = pz + dz;
				for(int y = fy - 1; y >= fy - 3; y--) {
					if( cells.contains(key(x, y, z)) ) {
						Block b = world.getBlockAt(x, y, z);
						if( !body.overlaps(BoundingBox.of(b)) )
							needed.add(b);
						break;
					}
				}
				for(int y = fy; y <= fy + 1; y++) {
					if( cells.contains(key(x, y, z)) ) {
						Block b = world.getBlockAt(x, y, z);
						if( !body.overlaps(BoundingBox.of(b)) )
							needed.add(b);
					}
				}
			}
		}
	}

	private void clearBarriers(Set<Block> keep) {
		Iterator<Map.Entry<Block, BlockData>> it = barriers.entrySet().iterator();
		while( it.hasNext() ) {
			Map.Entry<Block, BlockData> e = it.next();
			if( keep.contains(e.getKey()) )
				continue;
			if( e.getKey().getType() == Material.BARRIER )
				e.getKey().setBlockData(e.getValue(), false);
			it.remove();
		}
	}

	/** Take every barrier away (ship stopped sailing, sank or the server is stopping). */
	void clear() {
		clearBarriers(new HashSet<>());
		onboard.clear();
		lastPose.clear();
		lastCarry.clear();
	}
}
