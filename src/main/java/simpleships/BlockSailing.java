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
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.TileState;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.structure.StructureRotation;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Hanging;
import org.bukkit.entity.Player;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.BoundingBox;
import org.joml.Vector3i;

/**
 * Sailing with real blocks.
 *
 * The ship stays made of ordinary blocks the whole time, so everything on
 * it has its normal hitbox: players walk on it like land, open chests,
 * place and break blocks while it sails.  It moves one block at a time:
 * the heading can point any way (diagonal courses are a staircase of
 * steps), and the hull itself turns in quarter turns when the heading
 * swings past 45 degrees from where the bow points.
 *
 * Each step the ship is scanned again from the helm, so blocks built onto
 * it come along and blocks broken off stay behind.  Air inside the hull
 * below the waterline (the hold) moves with it so it stays dry, and the
 * water it leaves is refilled with source blocks.
 *
 * Damage: hull blocks at or below the waterline are remembered when she
 * sets sail.  Any of them missing (broken by a crash or by a player) is a
 * hole that lets water in; filling the hole with any block stops it.  She
 * also takes on water if she gets much more top-heavy or lopsided than she
 * was when she set sail.  Full of water, she sinks to the bottom.
 */
final class BlockSailing {
	private final Ship ship;
	boolean active;
	World world;
	int waterline;

	/** quarter turns clockwise since setting sail (for the hull memory) */
	private int quarter;
	/** hull blocks at or below the waterline, in the frame the ship had when she set sail */
	private final Set<Long> shell = new HashSet<>();
	private final List<int[]> shellList = new ArrayList<>();

	float heading;
	private double accX, accZ;
	private int ticks;

	float flooding;
	boolean sinking;
	private int sinkTimer;
	int holes;
	boolean overloaded;
	boolean listing;
	private double baseLoad, baseLean;
	private final List<Block> holeBlocks = new ArrayList<>();
	private final Map<String, Integer> lastNotice = new HashMap<>();

	// the last scan
	private final List<Block> hull = new ArrayList<>();
	private final Set<Long> hullKeys = new HashSet<>();
	private final List<Block> hold = new ArrayList<>();

	private final Set<Long> tickets = new HashSet<>();
	private World ticketWorld;

	BlockSailing(Ship ship) {
		this.ship = ship;
	}

	static long key(int x, int y, int z) {
		return ((long)(x & 0x3FFFFFF) << 38) | ((long)(z & 0x3FFFFFF) << 12) | (y & 0xFFF);
	}

	static long key(Block b) {
		return key(b.getX(), b.getY(), b.getZ());
	}

	private Block pivot() {
		return ship.helmAnchor.getLocation().getBlock();
	}

	boolean isUnderway() {
		return ship.gear != Ship.GEAR_STOP || Math.abs(ship.currentSpeed) > 0.001f;
	}

	boolean hasTrouble() {
		return sinking || holes > 0 || overloaded || listing || flooding > 0.001f;
	}

	// ------------------------------------------------------------------
	// Scanning
	// ------------------------------------------------------------------

	/** Find every ship block connected to the helm, and the hold. */
	private boolean scan(int maxBlocks) {
		hull.clear();
		hullKeys.clear();
		hold.clear();
		Block start = pivot();
		if( !BlockSupport.isBlockAllowed(start.getType()) )
			return false;
		ArrayDeque<Block> queue = new ArrayDeque<>();
		queue.add(start);
		hullKeys.add(key(start));
		while( !queue.isEmpty() ) {
			Block b = queue.removeFirst();
			hull.add(b);
			if( hull.size() > maxBlocks )
				return false;
			for(int dx = -1; dx <= 1; dx++)
				for(int dy = -1; dy <= 1; dy++)
					for(int dz = -1; dz <= 1; dz++) {
						if( dx == 0 && dy == 0 && dz == 0 )
							continue;
						Block n = b.getRelative(dx, dy, dz);
						long k = key(n);
						if( hullKeys.contains(k) || !BlockSupport.isBlockAllowed(n.getType()) )
							continue;
						hullKeys.add(k);
						queue.addLast(n);
					}
		}
		if( sinking )
			return true;
		// the hold: air (or water) inside each hull column, up to the waterline
		Map<Long, Integer> bottom = new HashMap<>();
		for(Block b : hull)
			bottom.merge(((long)b.getX() << 32) ^ (b.getZ() & 0xffffffffL), b.getY(), Math::min);
		for(var e : bottom.entrySet()) {
			int x = (int)(e.getKey() >> 32), z = e.getKey().intValue();
			for(int y = e.getValue() + 1; y <= waterline; y++) {
				if( hullKeys.contains(key(x, y, z)) )
					continue;
				Block c = world.getBlockAt(x, y, z);
				Material t = c.getType();
				if( t.isAir() || t == Material.WATER )
					hold.add(c);
			}
		}
		return true;
	}

	private int maxBlocks(Player pilot) {
		Configuration lim = ShipRules.sizeLimitsFor(pilot);
		return lim.maxBlocks == -1 ? 20000 : lim.maxBlocks;
	}

	// ------------------------------------------------------------------
	// Setting sail / stopping
	// ------------------------------------------------------------------

	/** Check the ship and get ready to sail.  @return false (with messages) if she can't */
	boolean start(Player pilot) {
		world = pivot().getWorld();
		waterline = Integer.MIN_VALUE;
		if( !scan(maxBlocks(pilot)) ) {
			pilot.sendMessage("§cThis ship is too big for you to sail (or the helm isn't on the deck).");
			return false;
		}
		for(Block b : hull) {
			if( b.getY() <= waterline )
				continue;
			for(BlockFace f : new BlockFace[]{ BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST }) {
				Block n = b.getRelative(f);
				if( n.getType() == Material.WATER && !hullKeys.contains(key(n)) ) {
					waterline = b.getY();
					break;
				}
			}
		}
		if( waterline == Integer.MIN_VALUE ) {
			pilot.sendMessage("§cShips must be in the water.");
			return false;
		}

		Configuration lim = ShipRules.sizeLimitsFor(pilot);
		BoundingBox box = bounds();
		if( (lim.maxXWidth != -1 && box.getWidthX() > lim.maxXWidth) || (lim.maxZWidth != -1 && box.getWidthZ() > lim.maxZWidth)
				|| (lim.maxHeight != -1 && box.getHeight() > lim.maxHeight) ) {
			pilot.sendMessage("§cThis ship is bigger than you are allowed to sail.");
			return false;
		}
		Set<Vector3i> blocks = new HashSet<>();
		for(Block b : hull)
			blocks.add(new Vector3i(b.getX(), b.getY(), b.getZ()));
		ShipRules.Result rules = ShipRules.check(world, blocks, pilot);
		if( !rules.ok() ) {
			pilot.sendMessage("§cThis can't sail yet:");
			for(String problem : rules.problems())
				pilot.sendMessage("§e - " + problem);
			return false;
		}
		ship.speedFactor = rules.speedFactor();

		// rescan now the waterline is known (for the hold)
		scan(maxBlocks(pilot));
		ship.radius = (float)(Math.max(box.getWidthX(), box.getWidthZ()) / 2 + 3);
		quarter = 0;
		shell.clear();
		shellList.clear();
		Block pv = pivot();
		for(Block b : hull)
			if( b.getY() <= waterline )
				remember(b, pv);
		double[] m = measure();
		baseLoad = m[0];
		baseLean = m[1];
		heading = ship.shipYaw;
		accX = accZ = 0;
		flooding = 0;
		sinking = false;
		holes = 0;
		overloaded = listing = false;
		lastNotice.clear();
		active = true;
		ticks = 0;
		updateTickets();
		pilot.sendMessage("§aShip ready: " + rules.summary());
		return true;
	}

	/** Stop sailing; the ship simply stays where she is. */
	void stop() {
		active = false;
		sinking = false;
		ship.stopMoving();
		clearTickets();
	}

	private void remember(Block b, Block pv) {
		int[] l = toLocal(b.getX() - pv.getX(), b.getZ() - pv.getZ());
		long k = key(l[0], b.getY(), l[1]);
		if( shell.add(k) )
			shellList.add(new int[]{ l[0], b.getY(), l[1] });
	}

	/** world offset from the pivot -> frame at setting sail */
	private int[] toLocal(int rx, int rz) {
		for(int i = 0; i < ((quarter % 4) + 4) % 4; i++) {
			int t = rx;
			rx = rz;
			rz = -t;
		}
		return new int[]{ rx, rz };
	}

	private int[] toWorld(int lx, int lz) {
		for(int i = 0; i < ((quarter % 4) + 4) % 4; i++) {
			int t = lx;
			lx = -lz;
			lz = t;
		}
		return new int[]{ lx, lz };
	}

	private BoundingBox bounds() {
		BoundingBox box = null;
		for(Block b : hull)
			box = box == null ? BoundingBox.of(b) : box.union(BoundingBox.of(b));
		return box == null ? new BoundingBox() : box;
	}

	// ------------------------------------------------------------------
	// Every tick
	// ------------------------------------------------------------------

	void tick() {
		if( !active )
			return;
		ticks++;
		Configuration cfg = SimpleShipsPlugin.configuration;
		if( sinking ) {
			if( ++sinkTimer % 8 == 0 )
				sinkStep();
			return;
		}

		if( ship.pilot == null ) {
			ship.turningLeft = false;
			ship.turningRight = false;
			if( ship.gear != Ship.GEAR_STOP && world.getNearbyPlayers(ship.helmAnchor.getLocation(), 96).isEmpty() )
				ship.gear = Ship.GEAR_STOP;
		}

		// throttle and rudder ease in and out
		float power = Ship.GEAR_POWER[ship.gear];
		float target = (power >= 0 ? power * cfg.shipSpeed : power * cfg.shipReverseSpeed)
			* ship.speedFactor * (1f - 0.6f * flooding);
		float accel = Math.max(0.002f, cfg.shipSpeed / 40f);
		if( ship.currentSpeed < target )
			ship.currentSpeed = Math.min(target, ship.currentSpeed + accel);
		else if( ship.currentSpeed > target )
			ship.currentSpeed = Math.max(target, ship.currentSpeed - accel * 1.5f);
		float maxTurn = 2.5f;
		float turnTarget = (ship.turningRight ? maxTurn : 0f) - (ship.turningLeft ? maxTurn : 0f);
		if( ship.turnRate < turnTarget )
			ship.turnRate = Math.min(turnTarget, ship.turnRate + 0.25f);
		else if( ship.turnRate > turnTarget )
			ship.turnRate = Math.max(turnTarget, ship.turnRate - 0.25f);
		heading = UtilFuncs.wrapDegrees(heading + ship.turnRate);

		boolean moved = false;
		// the hull swings round once the heading is more than 45 degrees off the bow
		float off = UtilFuncs.wrapDegrees(heading - ship.shipYaw);
		if( Math.abs(off) > 45f ) {
			int dir = off > 0 ? 1 : -1;
			Block blocked = move(0, 0, 0, dir);
			if( blocked == null ) {
				moved = true;
			} else {
				heading = UtilFuncs.wrapDegrees(ship.shipYaw + 44f * dir);
				ship.turnRate = 0;
				crash(blocked, 0f);
			}
		}

		// one block at a time along the heading (diagonals are a staircase)
		if( Math.abs(ship.currentSpeed) > 0.0001f ) {
			double h = Math.toRadians(heading);
			accX += -Math.sin(h) * ship.currentSpeed;
			accZ += Math.cos(h) * ship.currentSpeed;
			int dx = accX >= 1 ? 1 : accX <= -1 ? -1 : 0;
			int dz = accZ >= 1 ? 1 : accZ <= -1 ? -1 : 0;
			if( dx != 0 || dz != 0 ) {
				Block blocked = move(dx, 0, dz, 0);
				if( blocked == null ) {
					accX -= dx;
					accZ -= dz;
					moved = true;
				} else {
					float impact = Math.abs(ship.currentSpeed) / Math.max(0.0001f, cfg.shipSpeed);
					accX = accZ = 0;
					crash(blocked, impact);
				}
			}
		} else {
			accX *= 0.9;
			accZ *= 0.9;
		}

		if( moved || ticks % 10 == 0 )
			inspect(moved);
		flood(cfg);
		if( sinking )
			return;

		if( ticks % 20 == 0 && hasTrouble() )
			ship.crewActionBar(status(), true);
		if( ticks % 10 == 0 )
			for(Block h : holeBlocks)
				world.spawnParticle(Particle.SPLASH, h.getLocation().add(0.5, 1.0, 0.5), 10, 0.3, 0.1, 0.3, 0.2);

		updateTickets();
		// nobody at the helm, stopped and sound: nothing left to do
		if( ship.pilot == null && !isUnderway() && !hasTrouble() )
			stop();
	}

	/** Holes, load and balance, from the latest scan. */
	private void inspect(boolean scanned) {
		if( !scanned && !scan(maxBlocks(ship.pilot)) )
			return;
		Block pv = pivot();
		holeBlocks.clear();
		for(int[] l : shellList) {
			int[] w = toWorld(l[0], l[2]);
			if( !hullKeys.contains(key(pv.getX() + w[0], l[1], pv.getZ() + w[1])) )
				holeBlocks.add(world.getBlockAt(pv.getX() + w[0], l[1], pv.getZ() + w[1]));
		}
		holes = holeBlocks.size();
		// new hull below the waterline counts as hull from now on
		for(Block b : hull)
			if( b.getY() <= waterline )
				remember(b, pv);

		Configuration cfg = SimpleShipsPlugin.configuration;
		double[] m = measure();
		boolean wasOver = overloaded, wasListing = listing;
		overloaded = m[0] > Math.max(cfg.maxLoadRatio, baseLoad + 1.0);
		listing = m[1] > Math.max(cfg.maxLean, baseLean + 0.15);
		if( overloaded && !wasOver )
			notice("load", "§6She's too top-heavy and is taking on water - remove some weight above the deck.");
		if( listing && !wasListing )
			notice("lean", "§6She's listing badly and is taking on water - balance the load.");
	}

	/**
	 * [0] blocks above the waterline per block at or below it,
	 * [1] how far the centre of weight is off the centre of the hull below
	 *     the waterline, as a fraction of the hull's half length/width.
	 */
	private double[] measure() {
		int below = 0, above = 0;
		double cx = 0, cz = 0, bx = 0, bz = 0;
		int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
		for(Block b : hull) {
			cx += b.getX() + 0.5;
			cz += b.getZ() + 0.5;
			if( b.getY() <= waterline ) {
				below++;
				bx += b.getX() + 0.5;
				bz += b.getZ() + 0.5;
				minX = Math.min(minX, b.getX());
				maxX = Math.max(maxX, b.getX());
				minZ = Math.min(minZ, b.getZ());
				maxZ = Math.max(maxZ, b.getZ());
			} else {
				above++;
			}
		}
		if( below == 0 || hull.isEmpty() )
			return new double[]{ 999, 999 };
		cx /= hull.size();
		cz /= hull.size();
		bx /= below;
		bz /= below;
		double halfX = Math.max(1, (maxX - minX + 1) / 2.0), halfZ = Math.max(1, (maxZ - minZ + 1) / 2.0);
		double lean = Math.max(Math.abs(cx - bx) / halfX, Math.abs(cz - bz) / halfZ);
		return new double[]{ above / (double)below, lean };
	}

	private void flood(Configuration cfg) {
		float perLeak = 1f / (cfg.floodSecondsPerLeak * 20f);
		float in = holes * perLeak + (overloaded ? perLeak : 0) + (listing ? perLeak : 0);
		if( in > 0 ) {
			flooding += in;
			if( flooding >= 1f ) {
				flooding = 1f;
				startSinking();
			}
		} else if( flooding > 0 ) {
			flooding = Math.max(0f, flooding - 1f / (cfg.bailSeconds * 20f));
		}
	}

	Component status() {
		if( sinking )
			return Component.text("She's sinking!", NamedTextColor.DARK_RED);
		List<String> parts = new ArrayList<>();
		if( holes > 0 )
			parts.add(holes + (holes == 1 ? " hole - fill it with a block" : " holes - fill them with blocks"));
		if( overloaded )
			parts.add("too top-heavy");
		if( listing )
			parts.add("listing - balance the load");
		String what = parts.isEmpty() ? "bailing out" : String.join(" • ", parts);
		return Component.text("⚠ " + what + " • " + Math.round(flooding * 100) + "% flooded",
													parts.isEmpty() ? NamedTextColor.AQUA : NamedTextColor.RED);
	}

	/** One chat line per kind of trouble, at most once a minute. */
	private void notice(String kind, String msg) {
		Integer last = lastNotice.get(kind);
		if( last != null && ticks - last < 1200 )
			return;
		lastNotice.put(kind, ticks);
		ship.crewMessage(msg);
	}

	// ------------------------------------------------------------------
	// Crashing and sinking
	// ------------------------------------------------------------------

	private void crash(Block at, float impact) {
		Configuration cfg = SimpleShipsPlugin.configuration;
		ship.stopMoving();
		heading = ship.shipYaw;
		Location loc = at.getLocation().add(0.5, 0.5, 0.5);
		if( !cfg.damageEnabled || impact * 100f < cfg.minImpactPercent ) {
			world.playSound(loc, Sound.BLOCK_WOOD_HIT, 1f, 0.6f);
			ship.crewActionBar(Component.text("Blocked - all stop", NamedTextColor.RED));
			return;
		}
		int breaches = 1 + (impact >= 0.65f ? 1 : 0) + (impact >= 0.9f ? 1 : 0);
		// break the hull at the waterline nearest the impact
		List<Block> low = new ArrayList<>();
		for(Block b : hull)
			if( b.getY() <= waterline && !CustomBlocks.isCustom(b) )
				low.add(b);
		low.sort(Comparator.comparingDouble(b -> b.getLocation().distanceSquared(at.getLocation())));
		for(int i = 0; i < breaches && i < low.size(); i++) {
			Block b = low.get(i);
			world.spawnParticle(Particle.BLOCK, b.getLocation().add(0.5, 0.5, 0.5), 30, 0.4, 0.4, 0.4, b.getBlockData());
			if( b.getState() instanceof InventoryHolder h )
				h.getInventory().clear();
			b.setType(Material.WATER, false);
		}
		world.playSound(loc, Sound.ENTITY_ZOMBIE_BREAK_WOODEN_DOOR, 2f, 0.6f);
		world.playSound(loc, Sound.BLOCK_WOOD_BREAK, 2f, 0.5f);
		world.playSound(loc, Sound.ENTITY_GENERIC_SPLASH, 1.5f, 0.8f);
		ship.crewMessage("§c§lCRASH! §cThe hull is holed - fill the holes with blocks before she floods!");
		inspect(false);
	}

	private void startSinking() {
		sinking = true;
		sinkTimer = 0;
		ship.stopMoving();
		ship.abandonHelm();
		Location at = ship.helmAnchor.getLocation();
		for(Player p : world.getNearbyPlayers(at, 64))
			p.sendMessage("§4§lShe's sinking! Abandon ship!");
		world.playSound(at, Sound.ENTITY_GENERIC_SPLASH, 2f, 0.5f);
		world.playSound(at, Sound.BLOCK_WOOD_BREAK, 2f, 0.4f);
		// the sea pours into the hold
		for(Block b : hold)
			if( b.getType().isAir() )
				b.setType(Material.WATER, false);
		hold.clear();
	}

	private void sinkStep() {
		Location at = ship.helmAnchor.getLocation();
		world.spawnParticle(Particle.BUBBLE_COLUMN_UP, at, 40, 3, 1, 3, 0.1);
		Block blocked = move(0, -1, 0, 0);
		if( blocked != null ) {
			for(Player p : world.getNearbyPlayers(at, 64))
				p.sendMessage("§3The ship has gone down. Her wreck lies on the bottom.");
			stop();
		}
	}

	// ------------------------------------------------------------------
	// Moving the blocks
	// ------------------------------------------------------------------

	/**
	 * Move the ship by (dx, dy, dz) and turn it a quarter turn (turn = 1
	 * clockwise, -1 anticlockwise, 0 none) about the helm.
	 * @return null if she moved, else the block in the way
	 */
	private Block move(int dx, int dy, int dz, int turn) {
		if( !scan(maxBlocks(ship.pilot)) )
			return pivot();
		Block pv = pivot();
		int px = pv.getX(), pz = pv.getZ();
		List<Block> cells = new ArrayList<>(hull.size() + hold.size());
		cells.addAll(hull);
		cells.addAll(hold);
		int n = cells.size();
		Set<Long> from = new HashSet<>(n * 2);
		for(Block b : cells)
			from.add(key(b));

		int[][] to = new int[n][3];
		Set<Long> toKeys = new HashSet<>(n * 2);
		for(int i = 0; i < n; i++) {
			Block b = cells.get(i);
			int rx = b.getX() - px, rz = b.getZ() - pz;
			int nx = rx, nz = rz;
			if( turn == 1 ) {
				nx = -rz;
				nz = rx;
			} else if( turn == -1 ) {
				nx = rz;
				nz = -rx;
			}
			to[i][0] = px + nx + dx;
			to[i][1] = b.getY() + dy;
			to[i][2] = pz + nz + dz;
			toKeys.add(key(to[i][0], to[i][1], to[i][2]));
		}
		// everything we move into must be open water or air
		for(int i = 0; i < n; i++) {
			if( from.contains(key(to[i][0], to[i][1], to[i][2])) )
				continue;
			Block t = world.getBlockAt(to[i][0], to[i][1], to[i][2]);
			if( to[i][1] <= world.getMinHeight() || !BlockSupport.canPassThru(t) )
				return t;
		}

		StructureRotation rot = turn == 1 ? StructureRotation.CLOCKWISE_90
			: turn == -1 ? StructureRotation.COUNTERCLOCKWISE_90 : StructureRotation.NONE;
		BlockData[] data = new BlockData[n];
		BlockState[] states = new BlockState[n];
		for(int i = 0; i < n; i++) {
			Block b = cells.get(i);
			data[i] = b.getBlockData().clone();
			if( turn != 0 )
				data[i].rotate(rot);
			BlockState st = b.getState();
			if( st instanceof TileState )
				states[i] = st;
		}
		List<Entity> riders = ridersOn(cells, from);

		// lift everything out (no drops), refill what she leaves with sea or air
		for(int i = 0; i < n; i++) {
			Block b = cells.get(i);
			if( states[i] != null && b.getState() instanceof InventoryHolder h )
				h.getInventory().clear();
		}
		for(int i = 0; i < n; i++) {
			Block b = cells.get(i);
			if( !toKeys.contains(key(b)) )
				b.setType(b.getY() <= waterline && !sinking ? Material.WATER : (b.getY() <= waterline ? Material.WATER : Material.AIR), false);
		}
		for(int i = 0; i < n; i++) {
			Block t = world.getBlockAt(to[i][0], to[i][1], to[i][2]);
			t.setBlockData(data[i], false);
			if( states[i] != null ) {
				BlockState copy = states[i].copy(t.getLocation());
				copy.setBlockData(data[i]);
				copy.update(true, false);
			}
		}

		carry(riders, px, pz, dx, dy, dz, turn);
		if( turn != 0 ) {
			quarter += turn;
			ship.shipYaw = UtilFuncs.wrapDegrees(ship.shipYaw + 90f * turn);
		}
		// keep the scan current for inspect()
		for(int i = 0; i < hull.size(); i++)
			hull.set(i, world.getBlockAt(to[i][0], to[i][1], to[i][2]));
		hullKeys.clear();
		for(Block b : hull)
			hullKeys.add(key(b));
		hold.clear();
		return null;
	}

	/** Entities in or standing on the ship (not passengers: they ride along with their vehicle). */
	private List<Entity> ridersOn(List<Block> cells, Set<Long> cellKeys) {
		BoundingBox box = null;
		for(Block b : cells)
			box = box == null ? BoundingBox.of(b) : box.union(BoundingBox.of(b));
		List<Entity> out = new ArrayList<>();
		if( box == null )
			return out;
		box.expand(0.5, 0, 0.5).expand(0, 0, 0, 0, 3, 0);
		for(Entity e : world.getNearbyEntities(box)) {
			if( e.getVehicle() != null )
				continue;
			if( e instanceof Player p && (p.getGameMode() == org.bukkit.GameMode.SPECTATOR || (p.isFlying() && !p.isOnGround())) )
				continue;
			if( sinking && e instanceof Player )
				continue;
			Location l = e.getLocation();
			int x = l.getBlockX(), y = l.getBlockY(), z = l.getBlockZ();
			boolean on = cellKeys.contains(key(x, y, z));
			for(int d = 1; !on && d <= 3; d++)
				on = hullKeys.contains(key(x, y - d, z));
			if( e instanceof Hanging hanging )
				on = hullKeys.contains(key(l.getBlock().getRelative(hanging.getAttachedFace())));
			if( on )
				out.add(e);
		}
		return out;
	}

	private void carry(List<Entity> riders, int px, int pz, int dx, int dy, int dz, int turn) {
		double cx = px + 0.5, cz = pz + 0.5;
		for(Entity e : riders) {
			Location l = e.getLocation();
			double vx = l.getX() - cx, vz = l.getZ() - cz;
			double nx = vx, nz = vz;
			if( turn == 1 ) {
				nx = -vz;
				nz = vx;
			} else if( turn == -1 ) {
				nx = vz;
				nz = -vx;
			}
			Location to = l.clone();
			to.setX(cx + nx + dx);
			to.setY(l.getY() + dy);
			to.setZ(cz + nz + dz);
			if( !(e instanceof Player) )
				to.setYaw(l.getYaw() + 90f * turn);
			if( e instanceof Player p ) {
				if( !SmoothCarry.carry(p, to.getX() - l.getX(), dy, to.getZ() - l.getZ(), 0f) )
					p.teleport(to, TeleportFlag.Relative.VELOCITY_X, TeleportFlag.Relative.VELOCITY_Y,
										 TeleportFlag.Relative.VELOCITY_Z, TeleportFlag.Relative.VELOCITY_ROTATION);
			} else if( e instanceof Hanging hanging ) {
				BlockFace face = hanging.getFacing();
				e.teleport(to);
				if( turn != 0 )
					hanging.setFacingDirection(rotateFace(face, turn), true);
			} else {
				e.teleport(to, TeleportFlag.EntityState.RETAIN_PASSENGERS);
			}
		}
	}

	private static BlockFace rotateFace(BlockFace f, int turn) {
		BlockFace[] ring = { BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST };
		for(int i = 0; i < 4; i++)
			if( ring[i] == f )
				return ring[((i + turn) % 4 + 4) % 4];
		return f;
	}

	// ------------------------------------------------------------------
	// Keep the chunks she is in loaded while she sails
	// ------------------------------------------------------------------

	private void updateTickets() {
		Location a = ship.helmAnchor.getLocation();
		World w = a.getWorld();
		int r = 2;
		int cx = a.getBlockX() >> 4, cz = a.getBlockZ() >> 4;
		Set<Long> want = new HashSet<>();
		for(int dx = -r; dx <= r; dx++)
			for(int dz = -r; dz <= r; dz++)
				want.add(((long)(cx + dx) << 32) | ((cz + dz) & 0xffffffffL));
		if( want.equals(tickets) && w.equals(ticketWorld) )
			return;
		Plugin plugin = JavaPlugin.getPlugin(SimpleShipsPlugin.class);
		if( ticketWorld != null && !ticketWorld.equals(w) )
			clearTickets();
		for(long k : tickets)
			if( !want.contains(k) )
				w.removePluginChunkTicket((int)(k >> 32), (int)k, plugin);
		for(long k : want)
			if( !tickets.contains(k) )
				w.addPluginChunkTicket((int)(k >> 32), (int)k, plugin);
		tickets.clear();
		tickets.addAll(want);
		ticketWorld = w;
	}

	private void clearTickets() {
		if( ticketWorld != null ) {
			Plugin plugin = JavaPlugin.getPlugin(SimpleShipsPlugin.class);
			for(long k : tickets)
				ticketWorld.removePluginChunkTicket((int)(k >> 32), (int)k, plugin);
		}
		tickets.clear();
		ticketWorld = null;
	}
}
