package simpleships;
/*
 * SimpleShips
 * Copyright (c) 2026, Jere McDevitt
 *
 * Licensed under the MIT License.
 * See LICENSE file in the project root for full license information.
 */

import io.papermc.paper.entity.TeleportFlag;
import java.util.ArrayDeque;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.bukkit.GameMode;
import org.bukkit.Input;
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
 * barrier blocks wherever the hull is drawn (the floor under them and any
 * wall, rail or mast beside them) and takes them away again once the
 * player or the ship has moved on.  Players on the ship are carried with
 * it every tick by a relative nudge (see {@link SmoothCarry}), so they
 * keep walking normally while the deck moves under them.
 *
 * Everything here follows the hull as the client draws it: display
 * entities glide toward each new position over teleport-duration ticks,
 * so the drawn hull trails the true one a little.  Carrying players and
 * placing barriers by that same trailing pose keeps them glued to what
 * they see.
 */
final class ShipDeck {
	/** A ship pose: anchor x/y/z and yaw. */
	record Pose(double x, double y, double z, float yaw) {}

	private final Ship ship;
	/** barrier blocks we placed, and what was there before */
	private final Map<Block, BlockData> barriers = new HashMap<>();
	/** players standing on the ship */
	private final Set<UUID> onboard = new HashSet<>();
	/** fallback (absolute teleport) bookkeeping, only used if SmoothCarry is unavailable */
	private final Map<UUID, Pose> fallbackPose = new HashMap<>();
	private final Map<UUID, Integer> fallbackTick = new HashMap<>();
	private int tick;
	/** per rider: carried momentum their client has (after friction), and where they stand on the deck */
	private static final class Rider {
		double mx, mz;
		double[] spot;
	}
	private final Map<UUID, Rider> riders = new HashMap<>();
	/** drawn poses of the last ticks, newest first */
	private final ArrayDeque<Pose> history = new ArrayDeque<>();
	private Set<Long> cachedCells;
	private Pose cachedPose;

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
	private Set<Long> occupancy(Pose pose) {
		Set<Long> cells = new HashSet<>();
		double th = Math.toRadians(ship.shipYawAtAssemble - pose.yaw());
		double c = Math.cos(th), s = Math.sin(th);
		for(MaterializedBlock mb : ship.shipBlocks) {
			if( mb.data() == null || !mb.data().getMaterial().isSolid() )
				continue;
			var o = mb.offset();
			double x = pose.x() + o.x * c + o.z * s;
			double z = pose.z() - o.x * s + o.z * c;
			double y = pose.y() + 0.05 + o.y;
			cells.add(key((int)Math.floor(x), (int)Math.floor(y), (int)Math.floor(z)));
		}
		return cells;
	}

	/** Where a point riding the ship ends up when the ship goes from one pose to the next. */
	private static double[] follow(double px, double pz, Pose from, Pose to) {
		double th = Math.toRadians(from.yaw() - to.yaw());
		double c = Math.cos(th), s = Math.sin(th);
		double vx = px - from.x(), vz = pz - from.z();
		return new double[]{ to.x() + vx * c + vz * s, to.z() - vx * s + vz * c };
	}

	/** Called every ship update with the drawn pose of the hull last tick and now. */
	void update(World world, Pose from, Pose to) {
		tick++;
		if( !SimpleShipsPlugin.configuration.walkableDecks ) {
			clear();
			return;
		}
		Location centre = new Location(world, to.x(), to.y(), to.z());
		Collection<Player> near = world.getNearbyPlayers(centre, ship.radius + 6);
		if( near.isEmpty() ) {
			clear();
			return;
		}

		boolean posed = from.x() != to.x() || from.z() != to.z() || from.yaw() != to.yaw();
		history.addFirst(to);
		while( history.size() > 40 )
			history.removeLast();
		if( cachedCells == null || !to.equals(cachedPose) ) {
			cachedCells = occupancy(to);
			cachedPose = to;
		}
		Set<Long> cells = cachedCells;
		float dYaw = UtilFuncs.wrapDegrees(to.yaw() - from.yaw());

		Set<UUID> nowOnboard = new HashSet<>();
		Set<Block> needed = new HashSet<>();
		for(Player p : near) {
			if( p.getGameMode() == GameMode.SPECTATOR || p.isDead() || p.getVehicle() != null || p.isFlying() )
				continue;
			Location loc = p.getLocation();
			// the server hears where a player is about one ping late, when the deck
			// they stand on was where it was one ping ago: move that to the deck now
			Pose seen = poseAgo((int)Math.round(p.getPing() / 50.0));
			double[] now = follow(loc.getX(), loc.getZ(), seen, to);
			boolean wasOnboard = onboard.contains(p.getUniqueId());
			if( isOnShip(world, now[0], loc.getY(), now[1], cells, wasOnboard) ) {
				nowOnboard.add(p.getUniqueId());
				carry(p, loc, seen, from, to, now, dYaw, posed);
			}
			collectBarriers(world, now[0], loc.getY(), now[1], cells, needed);
		}
		onboard.clear();
		onboard.addAll(nowOnboard);
		fallbackPose.keySet().retainAll(nowOnboard);
		riders.keySet().retainAll(nowOnboard);
		fallbackTick.keySet().retainAll(nowOnboard);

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

	/**
	 * On board: part of the ship or one of our barriers within three blocks
	 * below.  Someone already on board stays on board while anything of the
	 * ship is under the blocks around them (the server sees players a few
	 * ticks late, so near the rail they can look like they stepped off).
	 */
	private boolean isOnShip(World world, double x, double y, double z, Set<Long> cells, boolean wasOnboard) {
		int bx = (int)Math.floor(x), bz = (int)Math.floor(z);
		int fy = (int)Math.floor(y + 0.001);
		int reach = wasOnboard ? 1 : 0;
		for(int dx = -reach; dx <= reach; dx++) {
			for(int dz = -reach; dz <= reach; dz++) {
				for(int by = fy - 1; by >= fy - 3; by--) {
					if( cells.contains(key(bx + dx, by, bz + dz)) || barriers.containsKey(world.getBlockAt(bx + dx, by, bz + dz)) )
						return true;
				}
			}
		}
		// standing on the edge of a barrier beside the column they are in
		if( !wasOnboard && world.getBlockAt(bx, fy - 1, bz).getType().isAir() ) {
			for(int dx = -1; dx <= 1; dx++)
				for(int dz = -1; dz <= 1; dz++)
					if( barriers.containsKey(world.getBlockAt(bx + dx, fy - 1, bz + dz)) )
						return true;
		}
		return false;
	}

	/**
	 * Give the rider the deck's motion as momentum.  Their client moves
	 * itself with it every frame (like standing on land that happens to be
	 * moving); we only top up what friction took away since last tick.
	 * A rider who isn't pressing anything is gently held on their spot.
	 */
	private void carry(Player p, Location loc, Pose seen, Pose from, Pose to, double[] now, float dYaw, boolean posed) {
		Rider r = riders.computeIfAbsent(p.getUniqueId(), k -> new Rider());
		double[] was = follow(loc.getX(), loc.getZ(), seen, from);
		double dispX = now[0] - was[0], dispZ = now[1] - was[1];
		boolean ground = p.isOnGround();
		double keep = ground ? friction(loc) * 0.91 : 0.91;

		// what the client still carries from last tick vs what it needs now
		double ix = dispX - r.mx, iz = dispZ - r.mz;

		Input in = p.getCurrentInput();
		boolean busy = !ground || in.isForward() || in.isBackward() || in.isLeft() || in.isRight() || in.isJump();
		double[] local = toLocal(now, to);
		if( busy || r.spot == null || !posed ) {
			r.spot = local;
		} else {
			double[] want = toWorld(r.spot, to);
			double ex = want[0] - now[0], ez = want[1] - now[1];
			if( ex * ex + ez * ez > 2.25 ) {
				r.spot = local;
			} else {
				ix += Math.max(-0.05, Math.min(0.05, ex * 0.08));
				iz += Math.max(-0.05, Math.min(0.05, ez * 0.08));
			}
		}
		r.mx = dispX * keep;
		r.mz = dispZ * keep;

		if( Math.abs(ix) < 1e-5 && Math.abs(iz) < 1e-5 && Math.abs(dYaw) < 1e-4 )
			return;
		if( !SmoothCarry.push(p, ix, iz, dYaw) && posed )
			fallbackCarry(p, loc, from, to);
	}

	/** How much momentum a player keeps per tick on the block they stand on (vanilla slipperiness). */
	private static double friction(Location loc) {
		Material m = loc.clone().add(0, -0.5, 0).getBlock().getType();
		return switch( m ) {
			case ICE, PACKED_ICE, FROSTED_ICE -> 0.98;
			case BLUE_ICE -> 0.989;
			case SLIME_BLOCK -> 0.8;
			default -> 0.6;
		};
	}

	/** World x/z to the ship's own (assembly) frame, relative to the anchor. */
	private double[] toLocal(double[] w, Pose pose) {
		double th = Math.toRadians(pose.yaw() - ship.shipYawAtAssemble);
		double c = Math.cos(th), s = Math.sin(th);
		double vx = w[0] - pose.x(), vz = w[1] - pose.z();
		return new double[]{ vx * c + vz * s, -vx * s + vz * c };
	}

	private double[] toWorld(double[] o, Pose pose) {
		double th = Math.toRadians(ship.shipYawAtAssemble - pose.yaw());
		double c = Math.cos(th), s = Math.sin(th);
		return new double[]{ pose.x() + o[0] * c + o[1] * s, pose.z() - o[0] * s + o[1] * c };
	}

	private Pose poseAgo(int ticks) {
		Pose last = null;
		int i = 0;
		for(Pose p : history) {
			last = p;
			if( i++ >= ticks )
				break;
		}
		return last;
	}

	/** Old way, only if the smooth nudge is not available: an absolute teleport spaced by ping. */
	private void fallbackCarry(Player p, Location loc, Pose from, Pose to) {
		UUID id = p.getUniqueId();
		Pose last = fallbackPose.computeIfAbsent(id, k -> from);
		int interval = Math.max(1, Math.min(6, 1 + p.getPing() / 50));
		Integer t = fallbackTick.get(id);
		if( t != null && tick - t < interval )
			return;
		double[] next = follow(loc.getX(), loc.getZ(), last, to);
		Location target = loc.clone();
		target.setX(next[0]);
		target.setZ(next[1]);
		target.setYaw(loc.getYaw() + UtilFuncs.wrapDegrees(to.yaw() - last.yaw()));
		p.teleport(target, TeleportFlag.Relative.VELOCITY_X, TeleportFlag.Relative.VELOCITY_Y,
							 TeleportFlag.Relative.VELOCITY_Z, TeleportFlag.Relative.VELOCITY_ROTATION);
		fallbackPose.put(id, to);
		fallbackTick.put(id, tick);
	}

	/**
	 * Floor under the player (wide, because the server sees them a little
	 * late) and walls right beside them.  Never inside the space they might
	 * be standing in.
	 */
	private void collectBarriers(World world, double x, double y, double z, Set<Long> cells, Set<Block> needed) {
		int px = (int)Math.floor(x), pz = (int)Math.floor(z);
		int fy = (int)Math.floor(y + 0.001);
		BoundingBox body = new BoundingBox(x - 0.32, y + 0.01, z - 0.32, x + 0.32, y + 1.8, z + 0.32);
		for(int dx = -2; dx <= 2; dx++) {
			for(int dz = -2; dz <= 2; dz++) {
				int bx = px + dx, bz = pz + dz;
				for(int by = fy - 1; by >= fy - 3; by--) {
					if( cells.contains(key(bx, by, bz)) ) {
						Block b = world.getBlockAt(bx, by, bz);
						if( !BoundingBox.of(b).overlaps(body) )
							needed.add(b);
						break;
					}
				}
				if( Math.abs(dx) > 1 || Math.abs(dz) > 1 )
					continue;
				for(int by = fy; by <= fy + 1; by++) {
					if( cells.contains(key(bx, by, bz)) ) {
						Block b = world.getBlockAt(bx, by, bz);
						if( !BoundingBox.of(b).overlaps(body) )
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
		fallbackPose.clear();
		fallbackTick.clear();
		history.clear();
		riders.clear();
		cachedCells = null;
	}
}
