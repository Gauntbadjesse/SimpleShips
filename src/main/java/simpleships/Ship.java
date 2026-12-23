package simpleships;
/*
 * SimpleShips
 * Copyright (c) 2026, Jere McDevitt
 *
 * Licensed under the MIT License.
 * See LICENSE file in the project root for full license information.
 */

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import io.papermc.paper.entity.TeleportFlag;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Interaction;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.Axis;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Rotation;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Banner;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.Container;
import org.bukkit.block.Shelf;
import org.bukkit.block.Sign;
import org.bukkit.block.Skull;
import org.bukkit.block.TileState;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Directional;
import org.bukkit.block.data.Levelled;
import org.bukkit.block.data.MultipleFacing;
import org.bukkit.block.data.Orientable;
import org.bukkit.block.data.Rotatable;
import org.bukkit.block.data.Waterlogged;
import org.bukkit.block.data.type.Bed;
import org.bukkit.block.data.type.Chest;
import org.bukkit.block.data.type.Light;
import org.bukkit.block.sign.Side;
import org.bukkit.block.sign.SignSide;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.GlowItemFrame;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.ItemFrame;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BlockDataMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.BoundingBox;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector3i;

import static simpleships.SimpleShipsPlugin.LOG;

/**
 * The Ship handles all of the details around assembly,
 * creation of the display entities and movement.  The
 * Ship is auto assembled on when the player mounts the seat
 * and aligned and disassembled when the player dismounts.
 */
public class Ship {
	final UUID uniqueId;
	static final float SHIP_VERTICAL_OFFSET = 0.45f;
	static final float HELM_VERTICAL_OFFSET = 0.45f;
	
	float shipYaw;
	float shipYawAtAssemble;
 
	ArmorStand helmAnchor;
	HelmSeat helmSeat;
	Player pilot;


	List<MaterializedBlock> shipBlocks = new ArrayList<>();
	List<MovingBlock> shipLights = new ArrayList<>();
	List<EntityPadHandle> entityPads = new ArrayList<>();
	List<ParrotPerchHandle> parrotPerchs = new ArrayList<>();
	List<PassengerSeatHandle> passengerSeats = new ArrayList<>();
	List<ItemFrameHandle> itemFrames = new ArrayList<>();
	List<ArmorStandHandle> armorStands = new ArrayList<>();
	List<InteractionHandle> interactions = new ArrayList<>();
	List<DisplayEntityHandle> otherDisplayEntities = new ArrayList<>();
	List<RespawnHandle> respawns = new ArrayList<>();

	boolean turningLeft;
	boolean turningRight;

	boolean touchingWater;
	boolean canAssemble;
	/** 0..1, how much of full speed this ship's sails give it (see ShipRules) */
	float speedFactor = 1f;

	/** PDC tag on the clickable hitboxes of a sailing ship (helm, leaks) */
	static final NamespacedKey CONTROL_KEY = new NamespacedKey(Constants.NAME_SPACE, "ship_control");
	static final String HELM_TAG = "HELM";
	static final String MOUNT_TAG = "MOUNT";
	final ShipDeck deck = new ShipDeck(this);
	final ShipDamage damage = new ShipDamage(this);
	/** sailing with real blocks (the current way ships move) */
	final BlockSailing sailing = new BlockSailing(this);
	/** true while the ship is out of its blocks and sailing as display entities */
	boolean assembled;
	double baseAnchorY;
	float radius = 1f;
	Vector3f helmOffset;
	Interaction helmClicker;
	private int idleTicks;
	private int sinkTicks;
	private double sinkTargetY;
	private final Set<Long> tickets = new HashSet<>();
	private World ticketWorld;

	BoundingBox shipBounds;

	public Ship(BlockFace facing, Location blockLocation) {
		this.uniqueId = UUID.randomUUID();
		LOG(0, "creating ship %s at (%f,%f,%f) => (%d,%d,%d)", uniqueId.toString(),
													blockLocation.getX(), blockLocation.getY(), blockLocation.getZ(),
													blockLocation.getBlockX(),blockLocation.getBlockY(),blockLocation.getBlockZ());
		this.shipYaw = UtilFuncs.wrapDegrees(UtilFuncs.getDegreesFromFace(facing));
		
		createHelmAnchor(blockLocation);
		
		//so we can identify armor stands that are helms
		Location helmLocation = helmAnchor.getLocation();
		helmAnchor.getPersistentDataContainer().set(Constants.ITEM_TYPE_KEY, PersistentDataType.STRING, Constants.SHIP_HELM_ITEM_TYPE);
		helmAnchor.getPersistentDataContainer().set(Constants.SHIP_HELM_ID_KEY, PersistentDataType.STRING, getUniqueIdStr());

		// the old stool is hidden; HelmListener spawns the 3D pilot chair
		helmSeat = new HelmSeat(helmLocation.clone(), getUniqueIdStr(), false);

	}

	public Ship(ArmorStand existingHelm) {
		String shipHelmId = existingHelm.getPersistentDataContainer().get(Constants.SHIP_HELM_ID_KEY, PersistentDataType.STRING);
		
		this.uniqueId = UUID.fromString(shipHelmId);
		this.shipYaw = UtilFuncs.getCardinalYaw(existingHelm.getLocation().getYaw());
		this.helmAnchor = existingHelm;
		helmSeat = HelmSeat.findForHelm(existingHelm.getLocation(), shipHelmId);
		if( helmSeat == null ) {
			helmSeat = new HelmSeat(existingHelm.getLocation(), shipHelmId);
		}
	}
																		

	public String getUniqueIdStr() {
		return uniqueId.toString();
	}

	public void setOwner(UUID owner) {
		helmAnchor.getPersistentDataContainer().set(ShipRegistry.OWNER_KEY, PersistentDataType.STRING, owner.toString());
	}

	/**
	 * The helm console block: one block up from the anchor (where the pilot
	 * sits) and one block forward in the direction the ship faces.
	 */
	public Block getHelmBlock() {
		Block spot = getPilotSpot();
		if( spot == null )
			return null;
		Block ahead = spot.getRelative(CustomBlocks.faceFromYaw(shipYaw));
		if( CustomBlocks.kindOf(ahead) == CustomBlocks.Kind.HELM )
			return ahead;
		for(BlockFace f : new BlockFace[]{ BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST }) {
			Block b = spot.getRelative(f);
			if( CustomBlocks.kindOf(b) == CustomBlocks.Kind.HELM )
				return b;
		}
		return ahead;
	}

	/** Where the pilot sits: the block above the anchor's deck block. */
	public Block getPilotSpot() {
		if( helmAnchor == null || !helmAnchor.isValid() )
			return null;
		return helmAnchor.getLocation().getBlock().getRelative(BlockFace.UP);
	}
	
	public void removeHelm() {
		removeHelm(true);
	}

	/** @param clearBlock also remove the helm console block and its wheel */
	public void removeHelm(boolean clearBlock) {
		ShipRegistry.remove(getUniqueIdStr());
		Block pilotSpot = getPilotSpot();
		if( pilotSpot != null )
			CustomBlocks.removePilotSeat(pilotSpot);
		Block console = getHelmBlock();
		if( clearBlock && console != null && CustomBlocks.kindOf(console) == CustomBlocks.Kind.HELM ) {
			CustomBlocks.removeParts(console);
			console.setType(Material.AIR, false);
		}
		if( helmSeat != null )
			helmSeat.remove();
		helmSeat = null;
		if( helmAnchor != null )
			helmAnchor.remove();
	}

	public void forceUnmount() {
		LOG(0,"Force unmount called for %s", getUniqueIdStr());
		if( assembled )
			anchor(false);
		abandonHelm();
	}

	public void unmount(Player player) {
		if( player == null || pilot == null || !player.equals(pilot) )
			return;
		// under way: Shift means all stop; you can get up once she has anchored
		if( assembled ) {
			if( gear != GEAR_STOP ) {
				gear = GEAR_STOP;
				showSpeed();
			}
			player.sendActionBar(Component.text("All stop - you can get up once she has anchored", NamedTextColor.YELLOW));
			return;
		}
		abandonHelm();
	}

	public void mount(Player player) {
		if( pilot != null ) {
			player.sendActionBar(Component.text("Someone is already at the helm", NamedTextColor.YELLOW));
			return;
		}
		if( sailing.sinking )
			return;
		mountPilot(player);
		pilot = player;
		gear = GEAR_STOP;
		showHud();
	}

	/** The pilot gets up (or is thrown off). */
	void abandonHelm() {
		hideHud();
		dismountPilot();
		pilot = null;
		turningLeft = false;
		turningRight = false;
	}

	public boolean isPlayerPilot(Player player) {
		if(pilot == null )
			return false;
		return pilot.equals(player);
	}
	public boolean isPiloted() {
		return pilot != null;
	}

	// ------------------------------------------------------------------
	// Throttle: tap W to go up a gear, tap S to go down a gear.
	// ------------------------------------------------------------------
	static final String[] GEAR_NAMES = { "Astern", "Stop", "Slow ahead", "Half ahead", "Full ahead" };
	static final float[] GEAR_POWER = { -1f, 0f, 1f / 3f, 2f / 3f, 1f };
	static final int GEAR_STOP = 1;
	int gear = GEAR_STOP;
	private boolean forwardHeld;
	private boolean backwardHeld;
	/** current speed in blocks per update; eases toward the throttle setting */
	float currentSpeed;
	/** current turn rate in degrees per update; eases toward the rudder */
	float turnRate;

	public void moveForward(boolean flag) {
		if( isPiloted() && flag && !forwardHeld && gear < GEAR_NAMES.length - 1 ) {
			gear++;
			showSpeed();
		}
		forwardHeld = flag;
	}
	public void moveBackward(boolean flag) {
		if( isPiloted() && flag && !backwardHeld && gear > 0 ) {
			gear--;
			showSpeed();
		}
		backwardHeld = flag;
	}

	/** Space: all stop. */
	public void autoMove() {
		if( isPiloted() && gear != GEAR_STOP ) {
			gear = GEAR_STOP;
			showSpeed();
		}
	}
	public void stopMoving() {
		gear = GEAR_STOP;
		currentSpeed = 0f;
		turnRate = 0f;
	}
	public void turnLeft(boolean flag) {
		if( isPiloted() )
			turningLeft = flag;
	}
	public void turnRight(boolean flag) {
		if( isPiloted() )
			turningRight = flag;
	}
	//align the ship to the nearest cardinal direction
	public void align() {
		Location loc = helmAnchor.getLocation().clone();
		this.shipYaw = UtilFuncs.getCardinalYaw(loc.getYaw());
		loc.setYaw(this.shipYaw);
		moveHelm(loc);
		doMoves();
	}

	public void doUpdate() {
		if( assembled )
			sailStep();
		else if( pilot != null && gear != GEAR_STOP )
			trySetSail();
		sailing.tick();
		tickHud();
	}

	/** The pilot asked for way: check her over and turn her into a smoothly gliding ship. */
	private void trySetSail() {
		int wanted = gear;
		if( sailing.sinking || !sailing.start(pilot) ) {
			gear = GEAR_STOP;
			showSpeed();
			return;
		}
		assemble();
		if( !assembled ) {
			gear = GEAR_STOP;
			showSpeed();
			return;
		}
		gear = wanted;
		attachCrew();
		showSpeed();
	}

	/** Smooth sailing: one small move per tick; stopped, she drops anchor and is blocks again. */
	private void sailStep() {
		Configuration cfg = SimpleShipsPlugin.configuration;
		if( pilot == null || !pilot.isOnline() ) {
			anchor(false);
			return;
		}
		float power = GEAR_POWER[gear];
		float target = (power >= 0 ? power * cfg.shipSpeed : power * cfg.shipReverseSpeed) * speedFactor;
		// ease toward the throttle: about 2 seconds from stop to full
		float accel = Math.max(0.002f, cfg.shipSpeed / 40f) * cfg.updateTicks;
		if( currentSpeed < target )
			currentSpeed = Math.min(target, currentSpeed + accel);
		else if( currentSpeed > target )
			currentSpeed = Math.max(target, currentSpeed - accel * 1.5f);
		// rudder: ramps up to 2.5 degrees per tick, eases back when released
		float maxTurn = 2.5f * cfg.updateTicks;
		float turnTarget = (turningRight ? maxTurn : 0f) - (turningLeft ? maxTurn : 0f);
		float turnStep = 0.25f * cfg.updateTicks;
		if( turnRate < turnTarget )
			turnRate = Math.min(turnTarget, turnRate + turnStep);
		else if( turnRate > turnTarget )
			turnRate = Math.max(turnTarget, turnRate - turnStep);

		boolean moving = Math.abs(currentSpeed) > 0.0001f;
		boolean turning = Math.abs(turnRate) > 0.0001f;
		if( !moving && !turning ) {
			if( gear == GEAR_STOP )
				anchor(true);
			return;
		}

		float nextYaw = turning ? UtilFuncs.wrapDegrees(this.shipYaw + turnRate) : this.shipYaw;
		Location nextLocation = helmAnchor.getLocation().clone();
		if( moving ) {
			Vector3f forward = new Vector3f(0, 0, 1);
			new Quaternionf().rotateY((float)Math.toRadians(nextYaw)).transform(forward);
			forward.mul(currentSpeed);
			//Minecraft space means the X parameter is negated
			nextLocation.add(-forward.x, 0, forward.z);
		}
		nextLocation.setYaw(nextYaw);

		if( wouldShipCollide(nextLocation) ) {
			float impact = Math.abs(currentSpeed) / Math.max(0.0001f, cfg.shipSpeed);
			Block hit = lastCollision;
			anchor(true);
			if( hit != null )
				sailing.breach(hit, impact);
			return;
		}
		this.shipYaw = nextYaw;
		moveHelm(nextLocation);
		doMoves();
		updateChunkTickets();
	}

	/** Stop and turn back into real blocks; the crew let go, the pilot stays at the helm. */
	private void anchor(boolean keepPilot) {
		Player p = pilot;
		align();
		disassemble();
		releaseCrew();
		if( keepPilot && p != null && p.isOnline() && p.equals(pilot) ) {
			mountPilot(p);
			showHud();
		}
	}

	// ------------------------------------------------------------------
	// Crew: players standing on deck hold on where they stand while she sails
	// ------------------------------------------------------------------
	record CrewHold(Player player, ItemDisplay mount, Vector3f offset) {}
	private final List<CrewHold> crewHolds = new ArrayList<>();
	Block lastCollision;
	boolean releasing;

	private void attachCrew() {
		Location a = helmAnchor.getLocation();
		Block ab = a.getBlock();
		Set<Long> cells = new HashSet<>();
		for(MaterializedBlock mb : shipBlocks) {
			if( mb.data() == null )
				continue;
			Vector3f o = mb.offset();
			cells.add(BlockSailing.key(ab.getX() + Math.round(o.x), ab.getY() + Math.round(o.y), ab.getZ() + Math.round(o.z)));
		}
		for(Player p : a.getWorld().getNearbyPlayers(a, radius + 2)) {
			if( p.equals(pilot) || p.getVehicle() != null || p.getGameMode() == org.bukkit.GameMode.SPECTATOR )
				continue;
			Location l = p.getLocation();
			boolean onDeck = false;
			for(int d = 1; d <= 2 && !onDeck; d++)
				onDeck = cells.contains(BlockSailing.key(l.getBlockX(), (int)Math.floor(l.getY() - 0.01) - (d - 1), l.getBlockZ()));
			if( !onDeck )
				continue;
			Location ml = l.clone().add(0, 0.44, 0);
			ItemDisplay m = ml.getWorld().spawn(ml, ItemDisplay.class, d -> {
					d.setPersistent(false);
					d.setGravity(false);
					d.setInterpolationDelay(-1);
					d.setTeleportDuration(SimpleShipsPlugin.configuration.teleportDuration);
					d.getPersistentDataContainer().set(CONTROL_KEY, PersistentDataType.STRING, MOUNT_TAG);
					d.getPersistentDataContainer().set(Constants.SHIP_HELM_ID_KEY, PersistentDataType.STRING, getUniqueIdStr());
				});
			Constants.markShipComponent(m);
			m.addPassenger(p);
			crewHolds.add(new CrewHold(p, m, new Vector3f((float)(ml.getX() - a.getX()), (float)(ml.getY() - a.getY()), (float)(ml.getZ() - a.getZ()))));
			p.sendActionBar(Component.text("Holding on - you can walk about once she anchors", NamedTextColor.AQUA));
		}
	}

	private void moveCrew() {
		if( crewHolds.isEmpty() )
			return;
		Location a = helmAnchor.getLocation();
		double th = Math.toRadians(shipYawAtAssemble - shipYaw);
		double c = Math.cos(th), s = Math.sin(th);
		for(CrewHold h : crewHolds) {
			if( !h.mount().isValid() )
				continue;
			Vector3f o = h.offset();
			Location to = new Location(a.getWorld(), a.getX() + o.x * c + o.z * s, a.getY() + o.y, a.getZ() - o.x * s + o.z * c);
			h.mount().teleport(to, io.papermc.paper.entity.TeleportFlag.EntityState.RETAIN_PASSENGERS);
		}
	}

	private void releaseCrew() {
		releasing = true;
		for(CrewHold h : crewHolds) {
			h.mount().eject();
			h.mount().remove();
		}
		crewHolds.clear();
		releasing = false;
	}

	// ------------------------------------------------------------------
	// Speed readout in the action bar; nothing else on screen.
	// ------------------------------------------------------------------
	private int hudTicks;

	private void showHud() {
		hudTicks = 0;
		showSpeed();
	}

	private void hideHud() {
		if( pilot != null )
			pilot.sendActionBar(Component.empty());
	}

	private void tickHud() {
		if( pilot == null )
			return;
		if( ++hudTicks % 10 == 0 )
			showSpeed();
	}

	private void showSpeed() {
		if( pilot == null )
			return;
		hudTicks = 0;
		int ticks = Math.max(1, SimpleShipsPlugin.configuration.updateTicks);
		double blocksPerSecond = Math.abs(currentSpeed) * 20.0 / ticks;
		NamedTextColor color = gear == GEAR_STOP ? NamedTextColor.GRAY
			: gear == 0 ? NamedTextColor.YELLOW : NamedTextColor.GREEN;
		StringBuilder bars = new StringBuilder();
		for(int g = 2; g < GEAR_NAMES.length; g++)
			bars.append(gear >= g ? "\u25AE" : "\u25AF");
		Component line = Component.text(GEAR_NAMES[gear] + "  ", color)
			.append(Component.text(bars.toString() + "  ", NamedTextColor.GOLD))
			.append(Component.text(String.format("%.1f blocks/s", blocksPerSecond), NamedTextColor.WHITE));
		if( sailing.hasTrouble() )
			line = line.append(Component.text("   ")).append(sailing.status());
		pilot.sendActionBar(line);
	}

	private void doMoves() {
		
		Location loc = helmAnchor.getLocation().clone();
		helmSeat.teleport(loc);

		for(MaterializedBlock block : shipBlocks ) {
			Display display = block.display();
			if(display != null ) {
				display.teleport(loc);
			}
		}
		moveAllComponents(loc);
	 
		World world = loc.getWorld();
		for(MovingBlock ls : shipLights ) {
			Block before = ls.block();
			ls.moveTo(loc, shipYaw);
			if( !ls.block().equals(before) ) {
				ls.removeAt(before);
				ls.render();
			}
		}

		for(ArmorStandHandle ash : armorStands ) {
			ash.move(loc, shipYaw);
		}
		for(DisplayEntityHandle deh : otherDisplayEntities) {
			deh.move(loc, shipYaw);
		}
		for(InteractionHandle ih : interactions ) {
			ih.move(loc, shipYaw);
		}
		if( helmClicker != null && helmClicker.isValid() && helmOffset != null )
			helmClicker.teleport(cellBase(helmOffset).add(0, -0.05, 0));
		damage.moveMarkers();
		moveCrew();
	}

	private void assemble() {
		this.shipYawAtAssemble = this.shipYaw;
		this.touchingWater = false;
		this.canAssemble = true;
		Quaternionf orient = new Quaternionf().rotateY((float)Math.toRadians(this.shipYaw));

		ArrayDeque<Location> queue = new ArrayDeque<>();
		Set<Location> visited = new HashSet<>();
		List<Location> toRemove = new ArrayList<>();
		HashSet<Vector3i> blocksInShip = new HashSet<>();

		Location startLoc = helmAnchor.getLocation().clone();
		shipBounds = BoundingBox.of(startLoc.getBlock());
		
		queue.add(startLoc);
		visited.add(startLoc);
		while(!queue.isEmpty()) {
			Location blockLoc = queue.removeFirst();
			if(!addMaterializedBlock(blockLoc, startLoc, orient)) 
				continue;
			toRemove.add(blockLoc);
			blocksInShip.add(new Vector3i(blockLoc.getBlockX(), blockLoc.getBlockY(), blockLoc.getBlockZ()));
			shipBounds = shipBounds.union(blockLoc);
			
			for( int z = -1; z <= 1; z++) {
				for(int y = -1; y <= 1; y++) {
					for(int x = -1; x <= 1; x++) {
						Location nextBlock = blockLoc.clone().add(x, y, z);
						if( visited.contains(nextBlock))
							continue;
						visited.add(nextBlock);
						queue.addLast(nextBlock);
					}
				}
			}
		}


		// size limits: the pilot's biggest size tier permission, else ship-size
		Configuration cfg = ShipRules.sizeLimitsFor(pilot);
		if( cfg.maxBlocks != -1 && shipBlocks.size() > cfg.maxBlocks) {
			LOG(1,pilot,"Number of blocks %d exceeds max blocks allowed %d", shipBlocks.size(), cfg.maxBlocks);
			canAssemble = false;
		}

		if( cfg.maxXWidth != -1 && shipBounds.getWidthX() > cfg.maxXWidth ) {
			LOG(1,pilot,"X width %d of the ship exceeds max allowed %d", (int)shipBounds.getWidthX(), cfg.maxXWidth);
			canAssemble = false;
		}

		if( cfg.maxZWidth != -1 && shipBounds.getWidthZ() > cfg.maxZWidth ) {
			LOG(1,pilot,"Z width %d of the ship exceeds max allowed %d", (int)shipBounds.getWidthZ(), cfg.maxZWidth);
			canAssemble = false;
		}

		if( cfg.maxHeight != -1 && shipBounds.getHeight() > cfg.maxHeight ) {
			LOG(1,pilot,"Height %d of the ship exceeds max allowed %d", (int)shipBounds.getHeight(), cfg.maxHeight);
			canAssemble = false;
		}

		if(!touchingWater ) {
			LOG(1,pilot,"Ships must have a connection to water");
			canAssemble = false;
		}

		// is this actually a ship? (hull, water, shape, mast, sails)
		String assembledSummary = shipBlocks.size() + " blocks";
		if( canAssemble ) {
			ShipRules.Result rules = ShipRules.check(startLoc.getWorld(), blocksInShip, pilot);
			if( !rules.ok() ) {
				pilot.sendMessage("\u00a7cThis can't sail yet:");
				for(String problem : rules.problems())
					pilot.sendMessage("\u00a7e - " + problem);
				canAssemble = false;
			} else {
				speedFactor = rules.speedFactor();
				assembledSummary = rules.summary();
			}
		}
		
		// a ship must not carry off a chest that another team locked
		if( canAssemble && !TeamLocks.canMoveAll(pilot, toRemove) ) {
			pilot.sendMessage("\u00a7cThis can't sail: a chest on board is locked by another team.");
			canAssemble = false;
		}

		if(!canAssemble ) {
			for(MaterializedBlock mb : shipBlocks ) {
				if(mb.display() != null ) 
					mb.display().remove();
			}
			shipBlocks.clear();
			shipLights.clear();
			itemFrames.clear();
			armorStands.clear();
			respawns.clear();
			otherDisplayEntities.clear();
			interactions.clear();
			return;
		}

		findAllEntitiesInBounds(blocksInShip);

		//for the pilot and each passenger seat, if there is a player attached,
		//check if that player's respawnLocation is on the ship and capture it
		//if it is.
		checkPlayerRespawn(startLoc, pilot, blocksInShip);
		for(PassengerSeatHandle psh : passengerSeats) {
			Player rider = psh.seat.getPassenger();
			if( rider != null )
				checkPlayerRespawn(startLoc, rider, blocksInShip);
		}
													 
		
		LOG(0,"Found %d item frames, %d armor stands, %d interactions, %d entities", itemFrames.size(), armorStands.size(), interactions.size(), otherDisplayEntities.size());
		createItemFrameDisplays();
		
		// waterline: the highest hull block with water beside it.  Everything of
		// the ship at or below it, and any air trapped inside the hull below
		// it, becomes water source blocks, so no holes are left behind.
		int waterline = Integer.MIN_VALUE;
		for(Location r : toRemove)
			if( r.getBlockY() > waterline && isBlockTouchingWater(r) )
				waterline = r.getBlockY();
		Map<Long, Integer> hullBottom = new HashMap<>();
		for(Location r : toRemove)
			hullBottom.merge(((long)r.getBlockX() << 32) ^ (r.getBlockZ() & 0xffffffffL), r.getBlockY(), Math::min);

		// the ship is leaving: its blocks are no longer docked-ship blocks
		List<Block> leaving = new ArrayList<>(toRemove.size());
		for(Location r : toRemove)
			leaving.add(r.getBlock());
		DockedShipBlocks.unmark(leaving);

		for(Location remove : toRemove) {
			Material mat = Material.AIR;
			if( remove.getBlock().getBlockData() instanceof Waterlogged waterlogged) {
				if( waterlogged.isWaterlogged() ) {
					mat = Material.WATER;
				}
			} else if( isBlockTouchingWater(remove) || remove.getBlockY() <= waterline ) {
				mat = Material.WATER;
			}

			if( remove.getBlock().getState() instanceof InventoryHolder inventory) {
				LOG(0,"Clearing inventory from block");
				inventory.getInventory().clear();
			}
			remove.getBlock().setType(mat, false);
		}

		if( waterline != Integer.MIN_VALUE ) {
			World w = startLoc.getWorld();
			for(var e : hullBottom.entrySet()) {
				int x = (int)(e.getKey() >> 32), z = e.getKey().intValue();
				for(int y = e.getValue(); y <= waterline; y++) {
					Block b = w.getBlockAt(x, y, z);
					if( b.getType() == Material.AIR || b.getType() == Material.CAVE_AIR )
						b.setType(Material.WATER, false);
				}
			}
		}
		startSailing();
		showHud();
		LOG(0, pilot, "Ship assembled with %d blocks bounds (%f,%f,%f) => (%f,%f,%f)   (%f,%f,%f)",
													shipBlocks.size(),
													shipBounds.getMinX(), shipBounds.getMinY(), shipBounds.getMinZ(),
													shipBounds.getMaxX(), shipBounds.getMaxY(), shipBounds.getMaxZ(),
													shipBounds.getWidthX(), shipBounds.getHeight(), shipBounds.getWidthZ()
													);
		doMoves();
	}

	private boolean wouldShipCollide(Location nextAnchor) {
		World world = nextAnchor.getWorld();
		if(world == null )
			return true;

		Vector3f rotated = new Vector3f();
		for(MaterializedBlock mb : shipBlocks) {
			if(mb.data() == null) {
				continue;
			}

			rotated = UtilFuncs.rotateOffsetCardinal(mb.offset(), shipYawAtAssemble, shipYaw, rotated);
			int x = nextAnchor.getBlockX() + Math.round(rotated.x);
			int y = nextAnchor.getBlockY() + Math.round(rotated.y);
			int z = nextAnchor.getBlockZ() + Math.round(rotated.z);

			Block block = world.getBlockAt(x,y,z);
			if( deck.isBarrier(block) )
				continue;
			if( !BlockSupport.canPassThru(block) ) {
				lastCollision = block;
				return true;
			}
		}
		return false;
	}

	private void disassemble() {
		hideHud();
		endSailing();
		Location helmLoc = helmAnchor.getLocation().clone();
		World world = helmLoc.getWorld();

		removeShipLights();
		
		//we ensure the final direction is aligned to a cardinal direciton
		//for facing purposes.  that is N/S/E/W only
		float finalYaw = UtilFuncs.getCardinalYaw(helmLoc.getYaw());
		this.shipYaw = finalYaw;

		boolean isRotated = finalYaw != shipYawAtAssemble;
		
		helmLoc.setYaw(this.shipYaw);

		List<BlockAndState> restoredBlocks = new ArrayList<>();
		List<Block> customBlockSpots = new ArrayList<>();
		List<BlockData> customBlockData = new ArrayList<>();
		Vector3f rotated = new Vector3f();
		for(MaterializedBlock mb : shipBlocks ) {
			if(mb.display() != null ) 
				mb.display().remove();

			//some extra blocks provided for display purposes only
			if(mb.data() == null ) {
				continue;
			}

			//this is a support function that calculates the changes in x/y/z offsets that will need to be
			//applied to account for the ship orientation change

			rotated = UtilFuncs.rotateOffsetCardinal(mb.offset(), shipYawAtAssemble, finalYaw, rotated);
			
			Location bl = helmLoc.clone().add(rotated.x, rotated.y, rotated.z);
			Block block = bl.getBlock();
			BlockData data = mb.data().clone();

			BlockState state = mb.state();

			//this should be the block where the seat is sitting.
			//since death chest plugins and datapacks generally put a container
			//in the spot of the players death, if there is a container here
			//we will assume that is the situation and will not restore the block.
			if( UtilFuncs.isZeroOffset(mb.offset())) {
				LOG(0,"The root block is found: (%f,%f,%f) %s", bl.getX(), bl.getY(), bl.getZ(), block.getType().toString());
				if(UtilFuncs.isContainer(block) )
					continue;
			}

			
			boolean isItem = (mb.display() instanceof ItemDisplay);
			
			if( isRotated ) {
				if( data instanceof Directional dir) {
					BlockFace origDir = dir.getFacing();
					BlockFace newDir = UtilFuncs.getRotatedFace(origDir, shipYawAtAssemble, finalYaw);
					dir.setFacing(newDir);
				}
				else if( data instanceof Rotatable rot) {
					BlockFace origDir = rot.getRotation();
					BlockFace newDir = null;
					newDir = UtilFuncs.getRotatedItemFace(origDir, shipYawAtAssemble, finalYaw);
					rot.setRotation(newDir);
				} else if (data instanceof Orientable ot ) {
					Axis originalAxis = ot.getAxis();
					Axis newAxis = UtilFuncs.rotateAxis(originalAxis, shipYawAtAssemble, finalYaw);
					ot.setAxis(newAxis);
				}
					
				if( data instanceof MultipleFacing mf) {
					rotateMultipleFacing(mf, shipYawAtAssemble, finalYaw);
				}
			}
			// helm / seat blocks: turn them with the ship and re-apply after the
			// physics refresh below, which would otherwise reset the note block
			if( CustomBlocks.isCustom(data) ) {
				if( isRotated )
					data = CustomBlocks.rotate(data, shipYawAtAssemble, finalYaw);
				customBlockSpots.add(block);
				customBlockData.add(data);
			}
			block.setBlockData(data, false);
			block.getState().update(true, false);
			restoredBlocks.add(new BlockAndState(block,state,mb.inventoryContents()));
		}

		for(BlockAndState restoredBlock : restoredBlocks) {
			Location rloc = restoredBlock.block().getLocation();
			Block block = rloc.getBlock();
			Material type = block.getType();
			BlockData refresh = block.getBlockData();
			block.setType(Material.AIR,false);
			block.getState().update(true, true);
				
			block.setBlockData(refresh, false);
			block.getState().update(true, false);

			if( restoredBlock.state() != null ) {
				BlockState state = restoredBlock.state();
				if(state instanceof Sign signState ) {
					restoreSignState(signState, block);
				}
				if( state instanceof Skull skull) {
					restoreHeadState(skull, block);
				}
				if( state instanceof Banner banner) {
					restoreBannerState(banner, block);
				}
			}

		}

		for(int i = 0; i < customBlockSpots.size(); i++)
			customBlockSpots.get(i).setBlockData(customBlockData.get(i), false);

		// tag the docked hull so structural plugins (BridgeFalls) leave it alone
		List<Block> docked = new ArrayList<>(restoredBlocks.size());
		for(BlockAndState restoredBlock : restoredBlocks)
			docked.add(restoredBlock.block());
		DockedShipBlocks.mark(docked);

		//rerunning the restore to handle inventory because double chests
		//need to be setup correctly before we do this
		for(BlockAndState restoredBlock : restoredBlocks) {
			BlockState state = restoredBlock.block().getState();
			if( state instanceof InventoryHolder container ) {
				Block block = restoredBlock.block();
				
				ItemStack[] ic = restoredBlock.inventoryContents();
				if( ic != null )
					container.getInventory().setContents(ic);

				// data other plugins keep in the block, such as team chest locks
				if( restoredBlock.state() instanceof TileState before && block.getState(false) instanceof TileState now ) {
					before.getPersistentDataContainer().copyTo(now.getPersistentDataContainer(), true);
					now.update();
				}
			}
		}

		//ok now restoring any item frames we collected previously
		
		for(ItemFrameHandle ifh : itemFrames) {
			Vector3i rotatedOffset = UtilFuncs.rotateOffsetCardinalInt(ifh.attachedBlockOffset, shipYawAtAssemble, finalYaw);
			Block attachedBlock = helmLoc.clone().add(rotatedOffset.x, rotatedOffset.y, rotatedOffset.z).getBlock();
			
			BlockFace restoredFacing = ifh.facing;

			if(isRotated) {
				restoredFacing = UtilFuncs.rotateFrameFace(ifh.facing, shipYawAtAssemble, finalYaw);
			}

			float deltaY = 0;
			if(ifh.facing == BlockFace.UP || ifh.facing == BlockFace.DOWN ) {
				deltaY = 0;
			} else {
				deltaY = 1.0f;
			}

			Location spawnLoc = UtilFuncs.getItemFrameSpawnLocation(attachedBlock, restoredFacing); //attachedBlock.getRelative(restoredFacing).getLocation().clone().add(0.5,deltaY,0.5f);

			ItemFrame frame = null;
			if( ifh.isGlowItemFrame)
				frame = attachedBlock.getWorld().spawn(spawnLoc, GlowItemFrame.class);
			else
				frame = attachedBlock.getWorld().spawn(spawnLoc, ItemFrame.class);
			frame.setFacingDirection(restoredFacing, true);
			frame.setItem(ifh.itemStack == null ? ItemStack.empty() : ifh.itemStack.clone());
			frame.setRotation(UtilFuncs.rotateItemFrameRotation(ifh.rotation, ifh.facing, restoredFacing, shipYawAtAssemble, finalYaw));
			frame.setFixed(ifh.fixed);
			frame.setVisible(ifh.visible);
		}

		for(ArmorStandHandle ash : armorStands) {
			ash.restore(helmLoc, finalYaw);
		}
		for(EntityPadHandle eph : entityPads) {
			eph.restore(helmLoc, finalYaw);
		}
		for(PassengerSeatHandle psh : passengerSeats) {
			psh.restore(helmLoc, finalYaw);
		}
		
		for(DisplayEntityHandle deh : otherDisplayEntities ) {
			deh.restore(helmLoc, finalYaw);
		}
		for(InteractionHandle ih : interactions) {
			ih.restore(helmLoc, finalYaw);
		}
		for(ParrotPerchHandle pph : parrotPerchs) {
			pph.restore(helmLoc, finalYaw);
		}
		
	
		Block block = helmAnchor.getLocation().getBlock();
		
		helmLoc = block.getLocation().clone();
		helmLoc.add(0.5f, HELM_VERTICAL_OFFSET, 0.5f);
		helmLoc.setYaw(this.shipYaw);

		moveHelm(helmLoc);
		if( pilot != null )
			dismountPilot();
		
		stopMoving();
		moveAllComponents(helmLoc);

		//check if the pilot or passengers had a bed spawn point
		//at assembly and move that.
		if( respawns.size() != 0 ) {
			for(RespawnHandle rh : respawns ) {
				rh.updateSpawnPoint(helmLoc, shipYawAtAssemble, finalYaw);
			}
		}

		//remove the captured blocks.  this means that next
		//mount could pick up more blocks, but that is a
		//chosen tradeoff to avoid complexity
		shipBlocks.clear();
		shipLights.clear();
		entityPads.clear();
		parrotPerchs.clear();
		passengerSeats.clear();
		itemFrames.clear();
		respawns.clear();
		armorStands.clear();
		otherDisplayEntities.clear();
		interactions.clear();
	}

	private void moveAllComponents(Location loc) {
		for(EntityPadHandle eph : entityPads) {
			eph.move(loc, this.shipYaw);
		}
		for(PassengerSeatHandle psh : passengerSeats) {
			psh.move(loc, this.shipYaw);
		}
		for(ParrotPerchHandle pph : parrotPerchs) {
			pph.move(loc, this.shipYaw);
		}
	}
	
	private boolean addMaterializedBlock(Location blockLoc, Location startLoc, Quaternionf orient) {
		World world = blockLoc.getWorld();
		Block block = blockLoc.getBlock();
		BlockState state = block.getState();
		Material type = block.getType();
		Vector3f offset = new Vector3f(blockLoc.getBlockX() - startLoc.getBlockX(),
																	 blockLoc.getBlockY() - startLoc.getBlockY(),
																	 blockLoc.getBlockZ() - startLoc.getBlockZ());
		

		if(!BlockSupport.isBlockAllowed(type)) {
			if( type == Material.WATER ) {
				touchingWater = true;
			}
			return false;
		}
		if( Material.ITEM_FRAME.equals(type)) {
			LOG(0,"Found an item frame");
		}

		ItemStack[] inventoryContents = null;
		BlockData displayData = block.getBlockData().clone();

		if( block.getState() instanceof InventoryHolder inventory) {
			inventoryContents = BlockSupport.cloneContents(inventory.getInventory().getContents());
			LOG(0,"Found an inventory holder : %s", type);
		}

		
		/*
		if( Tag.ALL_SIGNS.isTagged(type)) {
			//ALL_HANGING_SIGNS doesn't compile though it is in the docs
			//if(Tag.ALL_HANGING_SIGNS.isTaggedType(type))
			if(Tag.CEILING_HANGING_SIGNS.isTagged(type) || Tag.WALL_HANGING_SIGNS.isTagged(type))
				addHangingSignDisplay(world, block, displayData, startLoc, offset, orient);
			else
				addSignDisplay(world, block, displayData, startLoc, offset);
		 	return true;
		}
		*/
		
		if( Tag.BANNERS.isTagged(type)) {
		 	addBannerDisplay(world, block, displayData, startLoc, offset);
		 	return true;
		}
		
		if( BlockSupport.isHead(type)) {
			addPlayerHeadDisplay(world, block, displayData, startLoc, offset, orient);
			return true;
		}
		

		if( block.getState() instanceof Shelf ) {
		 	LOG(0,"Found a shelf");
			addShelfDisplay(world, block, displayData, startLoc, offset, inventoryContents, orient, shipYawAtAssemble);
			return true;
		}

		BlockDisplay display = null;
		Matrix4f trans = new Matrix4f().identity().rotate(orient).translate(offset.x-0.5f, offset.y - SHIP_VERTICAL_OFFSET, offset.z - 0.5f);
		display = world.spawn(helmAnchor.getLocation().clone(), BlockDisplay.class, bd -> {
				bd.setBlock(displayData);
				bd.setPersistent(false);
				bd.setTransformationMatrix(trans);
				bd.setGravity(false);
				bd.setInterpolationDuration(SimpleShipsPlugin.configuration.lerpDuration);
				bd.setInterpolationDelay(-1);
				bd.setTeleportDuration(SimpleShipsPlugin.configuration.teleportDuration);
			});
		Constants.markShipComponent(display);
		MaterializedBlock mb = new MaterializedBlock(display, block.getBlockData(), state, offset, inventoryContents);
		shipBlocks.add(mb);

		int lightLevel = displayData.getLightEmission();
		if(lightLevel > 0 ) {
			Matrix4f lightTrans = new Matrix4f().identity().translate(offset.x, offset.y, offset.z);
			
			BlockData lightData = Bukkit.createBlockData(Material.LIGHT);
			if( lightData instanceof Light light ) {
				if( lightData instanceof Levelled levelled ) {
					levelled.setLevel(lightLevel);
				}
			}
			MovingBlock ls = new MovingBlock(helmAnchor.getLocation(), offset, lightData, Material.LIGHT, shipYawAtAssemble);
			shipLights.add(ls);
		}
		return true;
	}
	/*
	 * Create item display for ItemFrames, ArmorStands, Paintings
	 */
	private void createItemFrameDisplays() {
		//item frames
		for(ItemFrameHandle ifh : itemFrames) {
			MaterializedBlock mb = null;
			if(ifh.attachedFace == BlockFace.UP || ifh.attachedFace == BlockFace.DOWN ) {
			 	createUpDownItemFrame(ifh);
			} else {
				createCardinalItemFrame(ifh);
			}
		}
	}

	private void createUpDownItemFrame(ItemFrameHandle ifh) {
		Vector3f scale = new Vector3f(48 * Constants.ONE_64, 48 * Constants.ONE_64, 5 * Constants.ONE_64); //0.75f, 0.05f, 0.75f);
		boolean isUp = ifh.attachedFace.getOppositeFace() == BlockFace.UP;
		Vector3f attachOffset = null;
		MaterializedBlock mb = null;


		if(ifh.visible) {
			//frame
			attachOffset = new Vector3f(-24 * Constants.ONE_64, 0, -24 * Constants.ONE_64);

			Matrix4f frameXform = UtilFuncs.createCustomTransformItem(ifh.frameOffset, ifh.attachedFace.getOppositeFace(), shipYaw, scale, attachOffset);
		
			Display theFrame = ifh.loc.getWorld().spawn(helmAnchor.getLocation().clone(), BlockDisplay.class, bd -> {
					bd.setBlock(Bukkit.createBlockData(Material.BIRCH_PLANKS));
					bd.setPersistent(false);
					bd.setGravity(false);
					bd.setTransformationMatrix(frameXform);
					bd.setInterpolationDuration(SimpleShipsPlugin.configuration.lerpDuration);
					bd.setInterpolationDelay(-1);
					bd.setTeleportDuration(0);
				});
			theFrame.setTeleportDuration(SimpleShipsPlugin.configuration.teleportDuration);
			Constants.markShipComponent(theFrame);
			mb = new MaterializedBlock(theFrame, null, null, ifh.frameOffset, null);
			shipBlocks.add(mb);

			///background
			scale = new Vector3f(40 * Constants.ONE_64, 40 * Constants.ONE_64, 5 * Constants.ONE_64);    //0.06125
			attachOffset = new Vector3f(-20 * Constants.ONE_64, isUp ? Constants.ONE_64/4.0f : Constants.ONE_64/-4.0f, -20 * Constants.ONE_64);
			Matrix4f backgroundXform = UtilFuncs.createCustomTransformItem(ifh.frameOffset, ifh.attachedFace.getOppositeFace(), shipYaw, scale, attachOffset);
		
			Display theBackground = ifh.loc.getWorld().spawn(helmAnchor.getLocation().clone(), BlockDisplay.class, bd -> {
					bd.setBlock(Bukkit.createBlockData(Material.TERRACOTTA));
					bd.setPersistent(false);
					bd.setGravity(false);
					bd.setTransformationMatrix(backgroundXform);
					bd.setInterpolationDuration(SimpleShipsPlugin.configuration.lerpDuration);
					bd.setInterpolationDelay(-1);
					bd.setTeleportDuration(0);
				});
			theBackground.setTeleportDuration(SimpleShipsPlugin.configuration.teleportDuration);
			Constants.markShipComponent(theBackground);
			mb = new MaterializedBlock(theBackground, null, null, ifh.frameOffset, null);
			shipBlocks.add(mb);

		}		

		if( ifh.itemStack == null || ifh.itemStack.getType().isAir()) {
			return;
		}

		scale = new Vector3f(34*Constants.ONE_64,34*Constants.ONE_64, 34*Constants.ONE_64);
		attachOffset = new Vector3f(0, isUp ? Constants.ONE_64 : -5 * Constants.ONE_64, 0);
		Matrix4f itemXform = UtilFuncs.createCustomTransformItem(ifh.frameOffset, ifh.attachedFace.getOppositeFace(), shipYaw, scale, attachOffset, ifh.rotation);
		Display theContents = ifh.loc.getWorld().spawn(helmAnchor.getLocation().clone(), ItemDisplay.class, bd -> {
				bd.setItemStack(ifh.itemStack.clone());
				bd.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
				bd.setPersistent(false);
				bd.setGravity(false);
				bd.setTransformationMatrix(itemXform);
				bd.setInterpolationDuration(SimpleShipsPlugin.configuration.lerpDuration);
				bd.setInterpolationDelay(-1);
				bd.setTeleportDuration(0);
			});
		theContents.setTeleportDuration(SimpleShipsPlugin.configuration.teleportDuration);
		Constants.markShipComponent(theContents);
		mb = new MaterializedBlock(theContents, null, null, ifh.frameOffset, null);
		shipBlocks.add(mb);
		
	}

	private void createCardinalItemFrame(ItemFrameHandle ifh) {
		Vector3f scale = null;
		Vector3f wallOffset = null;
		Vector3f attachOffset = null;
		MaterializedBlock mb = null;
		
		wallOffset = UtilFuncs.getWallOffset(0.0f, ifh.attachedFace.getOppositeFace());
			
		if(ifh.visible == true ) {
			//render the fake frame
			scale = new Vector3f(48 * Constants.ONE_64, 48 * Constants.ONE_64, 4 * Constants.ONE_64); //0.05f);
				
			attachOffset = new Vector3f(wallOffset.x == 0 ? wallOffset.z * (-24 * Constants.ONE_64) : wallOffset.x > 0 ? (-3 * Constants.ONE_64) : (3 * Constants.ONE_64),   //-0.025f : 0.025f,
																	wallOffset.y - (27 * Constants.ONE_64),
																	wallOffset.z == 0 ? wallOffset.x * (24 * Constants.ONE_64) : wallOffset.z > 0 ? (-3 * Constants.ONE_64) : (3 * Constants.ONE_64));   //-0.025f : 0.025f);
			Matrix4f frameXform = UtilFuncs.createCustomTransformItem(ifh.frameOffset, ifh.attachedFace.getOppositeFace(), shipYaw, scale, attachOffset);
				
			Display theFrame = ifh.loc.getWorld().spawn(helmAnchor.getLocation().clone(), BlockDisplay.class, bd -> {
					bd.setBlock(Bukkit.createBlockData(Material.BIRCH_PLANKS));
					bd.setPersistent(false);
					bd.setGravity(false);
					bd.setTransformationMatrix(frameXform);
					bd.setInterpolationDuration(SimpleShipsPlugin.configuration.lerpDuration);
					bd.setInterpolationDelay(-1);
					bd.setTeleportDuration(0);
				});
			Constants.markShipComponent(theFrame);
			theFrame.setTeleportDuration(SimpleShipsPlugin.configuration.teleportDuration);
			mb = new MaterializedBlock(theFrame, null, null, ifh.frameOffset, null);
			shipBlocks.add(mb);
				
			
			scale = new Vector3f(40 * Constants.ONE_64, 40 * Constants.ONE_64, 4 * Constants.ONE_64);
			attachOffset = new Vector3f(wallOffset.x == 0 ? wallOffset.z * (-20 * Constants.ONE_64) : wallOffset.x > 0 ? (-2.95f * Constants.ONE_64) : (2.95f * Constants.ONE_64),
																	wallOffset.y - (23 * Constants.ONE_64),
																	wallOffset.z == 0 ? wallOffset.x * (20 * Constants.ONE_64) : wallOffset.z > 0 ? (-2.95f * Constants.ONE_64) : (2.95f * Constants.ONE_64));
			Matrix4f backgroundXform = UtilFuncs.createCustomTransformItem(ifh.frameOffset, ifh.attachedFace.getOppositeFace(), shipYaw, scale, attachOffset);
				
			Display theBackground = ifh.loc.getWorld().spawn(helmAnchor.getLocation().clone(), BlockDisplay.class, bd -> {
					bd.setBlock(Bukkit.createBlockData(Material.TERRACOTTA));
			 		bd.setPersistent(false);
			 		bd.setGravity(false);
			 		bd.setTransformationMatrix(backgroundXform);
			 		bd.setInterpolationDuration(SimpleShipsPlugin.configuration.lerpDuration);
			 		bd.setInterpolationDelay(-1);
			 		bd.setTeleportDuration(0);
			 	});
			Constants.markShipComponent(theBackground);
			theBackground.setTeleportDuration(SimpleShipsPlugin.configuration.teleportDuration);
			mb = new MaterializedBlock(theBackground, null, null, ifh.frameOffset, null);
			shipBlocks.add(mb);
			
		}
			 
		if( ifh.itemStack == null || ifh.itemStack.getType().isAir()) {
			return;
		}

		scale = new Vector3f(34*Constants.ONE_64,34*Constants.ONE_64, 34*Constants.ONE_64);
		attachOffset = new Vector3f(wallOffset.x == 0 ? 0 : wallOffset.x > 0 ? (2 * Constants.ONE_64) : (-2 * Constants.ONE_64),
																wallOffset.y - (2.0f * Constants.ONE_64),
																wallOffset.z == 0 ? 0 : wallOffset.z > 0 ? (2 * Constants.ONE_64) : (-2 * Constants.ONE_64));
		Matrix4f itemXform = UtilFuncs.createCustomTransformItem(ifh.frameOffset, ifh.attachedFace.getOppositeFace(), shipYaw, scale, attachOffset, ifh.rotation);
		Display theContents = ifh.loc.getWorld().spawn(helmAnchor.getLocation().clone(), ItemDisplay.class, bd -> {
				bd.setItemStack(ifh.itemStack.clone());
				bd.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
				bd.setPersistent(false);
				bd.setGravity(false);
				bd.setTransformationMatrix(itemXform);
				bd.setInterpolationDuration(SimpleShipsPlugin.configuration.lerpDuration);
				bd.setInterpolationDelay(-1);
				bd.setTeleportDuration(0);
			});
		theContents.setTeleportDuration(SimpleShipsPlugin.configuration.teleportDuration);
		Constants.markShipComponent(theContents);
		mb = new MaterializedBlock(theContents, null, null, ifh.frameOffset, null);
		shipBlocks.add(mb);

	}


	/*
	 * Signs have 4 states - Hanging, Wall Hanging, Wall and Standing.
	 *
	 * Wall signs need to know the block they are attached to
	 * but need a custom display model because the default for a sign
	 * has the stick.  Wall signs are Directional indicating the block
	 * the are connected to.
	 *
	 * Standing signs and hanging signs use the Rotatable interface to determine
	 * their face for rotation purposes.
	 *
	 * Wall and Wall Hanging use Directional.
	 */
	private void addHangingSignDisplay(World world, Block block, BlockData displayData, Location startLoc, Vector3f offset, Quaternionf orient) {
		BlockFace facing = null;  
		Material mat = block.getType();

		Display display = null;
		Matrix4f rotation = null;
		BlockState state = block.getState();

		if( Tag.WALL_HANGING_SIGNS.isTagged(mat)) {
			facing = ((Directional)displayData).getFacing();
			
			BlockFace connectedFace = facing;
			rotation = UtilFuncs.createCustomTransformItem(offset, connectedFace, shipYaw, 1, new Vector3f(0,0,0));
			rotation.scale(1.125f, 1.125f, 1.125f);
		} else {
			facing = ((Rotatable)displayData).getRotation();
			rotation = UtilFuncs.createCustomTransformItem(offset, facing, shipYaw, 1, null);			
			rotation.scale(1.125f, 1.125f, 1.125f);
		}

		Matrix4f trans = new Matrix4f(rotation);
		float facingYaw = UtilFuncs.getYawDegrees(facing);
		Collection<ItemStack> items = block.getDrops();
		ItemStack itemStack = items != null && items.size() > 0 ? items.iterator().next().clone() : ItemStack.of(mat);
		display = world.spawn(helmAnchor.getLocation().clone(), ItemDisplay.class, bd -> {
				bd.setItemStack(itemStack);
				bd.setPersistent(false);
				bd.setGravity(false);
				bd.setTransformationMatrix(trans);
				bd.setInterpolationDuration(SimpleShipsPlugin.configuration.lerpDuration);
				bd.setInterpolationDelay(-1);
				bd.setTeleportDuration(0);
			});
		display.setTeleportDuration(SimpleShipsPlugin.configuration.teleportDuration);
		Constants.markShipComponent(display);
		MaterializedBlock mb = new MaterializedBlock(display, block.getBlockData(), state==null?null:state.copy(), offset, null);
		shipBlocks.add(mb);
	}

	private void addSignDisplay(World world, Block block, BlockData originalDisplayData, Location startLoc, Vector3f offset) {
		BlockFace facing = null;  //only wall banners are Directional, standing are Rotatable
		Material mat = block.getType();

		BlockData displayData = originalDisplayData;
		BlockDisplay display = null;
		BlockState state = block.getState();
		
		Matrix4f rotation = null;

		boolean asBlockDisplay = false;

	
		if( Tag.WALL_SIGNS.isTagged(mat) ) {
			facing = ((Directional)displayData).getFacing();
			BlockFace connectedFace = facing.getOppositeFace();
			Block connectedTo = block.getRelative(connectedFace);
			rotation = UtilFuncs.createCustomTransform(offset, facing, shipYaw, 1, new Vector3f(0, 0.325f, 0));
			Material plankType = BlockSupport.getPlankForSign(mat);
			displayData = plankType.createBlockData();
			originalDisplayData.copyTo(displayData);
			rotation = rotation.scale(1.0f, 0.5f, .10f);
		} else {
			facing = ((Rotatable)displayData).getRotation();
			rotation = UtilFuncs.createCustomTransform(offset, facing, shipYaw, 1, null);
		}

		Matrix4f trans = new Matrix4f(rotation);
		display = world.spawn(helmAnchor.getLocation().clone(),BlockDisplay.class);
		display.setBlock(displayData);
		display.setPersistent(false);
		display.setGravity(false);
		display.setInterpolationDuration(SimpleShipsPlugin.configuration.lerpDuration);
		display.setInterpolationDelay(-1);
		display.setTeleportDuration(0);
		display.setTransformationMatrix(rotation);

		display.setTeleportDuration(SimpleShipsPlugin.configuration.teleportDuration);
		Constants.markShipComponent(display);
		MaterializedBlock mb = new MaterializedBlock(display, block.getBlockData(), state==null?null:state.copy(), offset, null);
		shipBlocks.add(mb);
	}

	private void addPlayerHeadDisplay(World world, Block block, BlockData displayData, Location startLoc, Vector3f offset, Quaternionf orient) {
		BlockFace facing = null;  
		Material mat = block.getType();

		Display display = null;
		Matrix4f rotation = null;
		BlockState state = block.getState();

		if(BlockSupport.isWallHead(mat) ) {
			facing = ((Directional)displayData).getFacing();
			
			BlockFace connectedFace = facing.getOppositeFace();
			Block connectedTo = block.getRelative(connectedFace);
			Vector3f woff = UtilFuncs.getWallOffset(0.25f, connectedFace);
			woff.mul(new Vector3f(0.25f, 1.0f, 0.25f));
			rotation = UtilFuncs.createCustomTransformItem(offset, connectedFace, shipYaw, 1, woff);
		} else {
			facing = ((Rotatable)displayData).getRotation();
			rotation = UtilFuncs.createCustomTransformItem(offset, facing, shipYaw, 1, null);			
		}

		Matrix4f trans = new Matrix4f(rotation);
		float facingYaw = UtilFuncs.getYawDegrees(facing);
		Collection<ItemStack> items = block.getDrops();
		ItemStack itemStack = items != null && items.size() > 0 ? items.iterator().next().clone() : ItemStack.of(mat);
		display = world.spawn(helmAnchor.getLocation().clone(), ItemDisplay.class, bd -> {
				bd.setItemStack(itemStack);
				bd.setPersistent(false);
				bd.setGravity(false);
				bd.setTransformationMatrix(trans);
				bd.setInterpolationDuration(SimpleShipsPlugin.configuration.lerpDuration);
				bd.setInterpolationDelay(-1);
				bd.setTeleportDuration(0);
			});
		display.setTeleportDuration(SimpleShipsPlugin.configuration.teleportDuration);
		Constants.markShipComponent(display);
		MaterializedBlock mb = new MaterializedBlock(display, block.getBlockData(), state==null?null:state.copy(), offset, null);
		shipBlocks.add(mb);
	}

	private void addShelfDisplay(World world, Block block, BlockData displayData, Location startLoc, Vector3f offset, ItemStack[] inventoryContents, Quaternionf shipRot, float shipYaw) {
		BlockDisplay display = null;
		BlockFace face = null;
		BlockState state = block.getState();
		Vector3f itemOffset = new Vector3f(0,0,0);


		if( displayData instanceof Directional directional) {
			face = directional.getFacing();
			itemOffset = UtilFuncs.getWallOffset(0.0f, face);
		}

		float itemYaw = UtilFuncs.getYawDegrees(face);
		
		Matrix4f trans = new Matrix4f().identity().rotate(shipRot).translate(offset.x-0.5f, offset.y - SHIP_VERTICAL_OFFSET, offset.z - 0.5f);
		display = world.spawn(helmAnchor.getLocation().clone(), BlockDisplay.class, bd -> {
				bd.setBlock(displayData);
				bd.setPersistent(false);
				bd.setTransformationMatrix(new Matrix4f(trans));
				bd.setGravity(false);
				bd.setInterpolationDuration(SimpleShipsPlugin.configuration.lerpDuration);
				bd.setInterpolationDelay(-1);
				bd.setTeleportDuration(SimpleShipsPlugin.configuration.teleportDuration);
			});
		Constants.markShipComponent(display);
		MaterializedBlock mb = new MaterializedBlock(display, block.getBlockData(), state ==null?null:state.copy(), offset, inventoryContents);
		shipBlocks.add(mb);

		
		if( inventoryContents != null ) {
			int slot = -1;
			
			for(ItemStack item : inventoryContents ) {
				//I think these go in order, left to right.
				if( item != null ) {
					Vector3f translation = new Vector3f(offset.x - (itemOffset.x *  (16 * Constants.ONE_64)) + (itemOffset.z * (slot * (20 * Constants.ONE_64))),
																							offset.y - SHIP_VERTICAL_OFFSET + 0.5f,
																							offset.z - (itemOffset.z * (16 * Constants.ONE_64)) - (itemOffset.x * (slot * (20 * Constants.ONE_64))));
					
					float itemRotation = -UtilFuncs.getYawDegrees(face);
					float scaleAmount = 16;
					
					if( item.getType().isBlock()) {
						scaleAmount = 32;
						if( !BlockSupport.isShelf(item.getType()) && item.getType().createBlockData() instanceof Directional directional) {
							
							itemRotation = UtilFuncs.wrapDegrees(itemRotation+180.0f);

						}
					}
					
					LOG(0,"Adding item %s (is block:%s)  to slot %d translation (%f,%f,%f)  off(%f,%f,%f), rot: %f, scale: %f",
							item.getType(), item.getType().isBlock(),
							slot,
							translation.x, translation.y, translation.z,
							itemOffset.x, itemOffset.y, itemOffset.z,
							itemRotation, scaleAmount);


					
					Matrix4f xt = new Matrix4f()
					 	.identity()
					 	.rotate(shipRot)
					 	.translate(translation)
						.rotateY((float)Math.toRadians(itemRotation))
					 	.scale(scaleAmount * Constants.ONE_64);
				 

					ItemStack matItem = item.clone();
					ItemDisplay itemDisplay = world.spawn(helmAnchor.getLocation().clone(), ItemDisplay.class);
					itemDisplay.setItemStack(matItem);
					itemDisplay.setPersistent(false);
					itemDisplay.setGravity(false);
					itemDisplay.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
					itemDisplay.setTransformationMatrix(new Matrix4f(xt));
					itemDisplay.setInterpolationDuration(SimpleShipsPlugin.configuration.lerpDuration);
					itemDisplay.setInterpolationDelay(-1);
					itemDisplay.setTeleportDuration(SimpleShipsPlugin.configuration.teleportDuration);
					Constants.markShipComponent(itemDisplay);
					mb = new MaterializedBlock(itemDisplay, null, null, offset, null);
					shipBlocks.add(mb);
				}
				slot++;
			}
		}
	}
	
	/**
	 * Banners have 2 states - wall and standing.  As with other similar blocks,
	 * the wall version uses the Directional interface to identify the block they
	 * are connected to.  The standing version uses the rotational interface
	 * to determine the orientation.
	 *
	 * The wall versions have a specific height location depending on type of block.
	 */
	private void addBannerDisplay(World world, Block block, BlockData displayData, Location startLoc, Vector3f offset) {
		BlockFace facing = null;  //only wall banners are Directional
		Material mat = block.getType();

		Display display = null;
		Matrix4f rotation = null;

		BlockState state = block.getState();

		
		if(BlockSupport.isWallBanner(mat) ) {
			facing = ((Directional)displayData).getFacing();
			BlockFace connectedFace = facing.getOppositeFace();
			Block connectedTo = block.getRelative(connectedFace);
			Vector3f woff = UtilFuncs.getWallOffset(-1.0f, connectedFace);
			woff = woff.mul(new Vector3f(0.4375f, 1.0f, 0.4375f));
			rotation = UtilFuncs.createCustomTransformItem(offset, connectedFace, shipYaw, 1, woff);
		} else {
			facing = ((Rotatable)displayData).getRotation();
			rotation = UtilFuncs.createCustomTransformItem(offset, facing.getOppositeFace(), shipYaw, 1, null);			
		}

		Collection<ItemStack> items = block.getDrops();
		ItemStack itemStack = items != null && items.size() > 0 ? items.iterator().next().clone() : ItemStack.of(mat);
		
		Matrix4f trans = new Matrix4f(rotation);
		float facingYaw = UtilFuncs.getYawDegrees(facing);
		display = world.spawn(helmAnchor.getLocation().clone(), ItemDisplay.class, bd -> {
				bd.setItemStack(itemStack);
				bd.setPersistent(false);
				bd.setGravity(false);
				bd.setTransformationMatrix(trans);
				bd.setInterpolationDuration(SimpleShipsPlugin.configuration.lerpDuration);
				bd.setInterpolationDelay(-1);
				bd.setTeleportDuration(0);
			});
		display.setTeleportDuration(SimpleShipsPlugin.configuration.teleportDuration);
		Constants.markShipComponent(display);
		MaterializedBlock mb = new MaterializedBlock(display, block.getBlockData(), state==null?null:state.copy(), offset, null);
		shipBlocks.add(mb);
	}

	/**
	 * Multi structure blocks like beds and chests require custom transformation due
	 * to the fact that as a BlockDisplay only one side of the double block is rendered.
	 * For beds, that only requires the head but the BlockDisplay will look like a full bed.
	 * For chests, the standard BlockDisplay would look like a single chest, so to get
	 * the double appearance we scale that one chest by 2 in the X direction.  That
	 * looks close enough
	 */
	private void addDoubleBlockDisplay(World world, Block block, BlockData displayData, Location startLoc, Vector3f offset, float scale, ItemStack[] inventoryContents) {
		BlockFace facing = ((Directional)displayData).getFacing();
		BlockDisplay display = null;
		BlockState state = block.getState();

		float facingYaw = UtilFuncs.getYawDegrees(facing);
		display = world.spawn(helmAnchor.getLocation().clone(), BlockDisplay.class, bd -> {
				bd.setBlock(displayData);
				bd.setPersistent(false);
				bd.setGravity(false);
				bd.setTransformationMatrix(UtilFuncs.createCustomTransform(offset, facing, shipYaw, scale, null));
				bd.setInterpolationDuration(SimpleShipsPlugin.configuration.lerpDuration);
				bd.setInterpolationDelay(-1);
				bd.setTeleportDuration(0);
			});
		Constants.markShipComponent(display);
		display.setTeleportDuration(SimpleShipsPlugin.configuration.teleportDuration);
		MaterializedBlock mb = new MaterializedBlock(display, block.getBlockData(), state==null?null:state.copy(), offset, inventoryContents);

		shipBlocks.add(mb);
	}


	//For the helmAnchor we're using an armor stand as it
	//will allow the player to be a passenger.
	//After some trial and error I determined the
	//correct offset to place the helmAnchor so when the player
	//is mounted he is sitting on the seat.
	private void createHelmAnchor(Location blockLocation) {
		Quaternionf orient = new Quaternionf().rotateY((float)Math.toRadians(blockLocation.getYaw()));

		World world = blockLocation.getWorld();
		Location helmLocation = new Location(world,
																				 blockLocation.getX() + 0.5f,
																				 blockLocation.getY() + HELM_VERTICAL_OFFSET,
																				 blockLocation.getZ() + 0.5f);

		helmLocation.setYaw(this.shipYaw);
		helmAnchor = world.spawn(helmLocation, ArmorStand.class, as -> {
				as.setSmall(true);
				as.setInvisible(true);
				as.setMarker(false);
				as.setGravity(false);
				as.setPersistent(true);
			});
		LOG(0,"Marking helm anchor");
		Constants.markShipComponent(helmAnchor);

	}

	private void rotateMultipleFacing(MultipleFacing mf, float fromYaw, float toYaw) {
		Set<BlockFace> originalFaces = new HashSet<>();
		for(BlockFace face : mf.getAllowedFaces()) {
			if(mf.hasFace(face)) {
				originalFaces.add(face);
			}
		}

		for(BlockFace face : mf.getAllowedFaces()) {
			if(UtilFuncs.isHorizontalFace(face)) {
				mf.setFace(face, false);
			}
		}

		for(BlockFace face : originalFaces ) {
			if(UtilFuncs.isHorizontalFace(face) ) {
				BlockFace rotated = UtilFuncs.getRotatedFace(face, fromYaw, toYaw);
				if(mf.getAllowedFaces().contains(rotated) ) {
					mf.setFace(rotated, true);
				}
			} else {
				mf.setFace(face, true);
			}
		}
	}



	private void restoreBannerState(Banner origState, Block block) {
		if( block.getState() instanceof Banner restored) {
			if( origState.getBaseColor() != null )
				restored.setBaseColor(origState.getBaseColor());
			int num = origState.numberOfPatterns();
			if( num > 0 ) {
				restored.setPatterns(origState.getPatterns());
			}
			restored.update(true, false);
		}
	}
	private void restoreHeadState(Skull origState, Block block) {
		if( block.getState() instanceof Skull restored ) {
			if( origState.getNoteBlockSound() != null )
				restored.setNoteBlockSound(origState.getNoteBlockSound());
			if( origState.getOwnerProfile() != null ) {
				restored.setOwnerProfile(origState.getOwnerProfile());
			}
			restored.update(true, false);
		}
	}
	private void restoreSignState(Sign origState, Block block) {
		if( block.getState() instanceof Sign restored) {
			SignSide rfront = restored.getSide(Side.FRONT);
			SignSide rback = restored.getSide(Side.BACK);

			SignSide ofront = origState.getSide(Side.FRONT);
			SignSide oback  = origState.getSide(Side.BACK);

			for(int i = 0; i < 4; i++) {
				rfront.setLine(i, ofront.getLine(i));
				rback.setLine(i, oback.getLine(i));
			}
			rfront.setGlowingText(ofront.isGlowingText());
			rback.setGlowingText(oback.isGlowingText());

			rfront.setColor(ofront.getColor());
			rback.setColor(oback.getColor());
			restored.setWaxed(origState.isWaxed());
			restored.update(true, false);
		}
		
	}

	// ------------------------------------------------------------------
	// Sailing state: crew, helm hitbox, sinking, chunk tickets
	// ------------------------------------------------------------------

	/** Bottom-centre of a ship cell (offset from assembly) where the hull is right now. */
	Location cellBase(Vector3f off) {
		Location a = helmAnchor.getLocation();
		double th = Math.toRadians(shipYawAtAssemble - shipYaw);
		double c = Math.cos(th), s = Math.sin(th);
		return new Location(a.getWorld(), a.getX() + off.x * c + off.z * s, a.getY() - HELM_VERTICAL_OFFSET + off.y,
											 a.getZ() - off.x * s + off.z * c);
	}

	/** The pilot, seated passengers and everyone on or right next to the ship. */
	Collection<Player> crew() {
		Map<UUID, Player> out = new LinkedHashMap<>();
		if( pilot != null )
			out.put(pilot.getUniqueId(), pilot);
		for(PassengerSeatHandle psh : passengerSeats) {
			Player rider = psh.seat.getPassenger();
			if( rider != null )
				out.putIfAbsent(rider.getUniqueId(), rider);
		}
		Location a = helmAnchor.getLocation();
		for(Player p : a.getWorld().getNearbyPlayers(a, radius + 6))
			out.putIfAbsent(p.getUniqueId(), p);
		return out.values();
	}

	void crewMessage(String msg) {
		for(Player p : crew())
			p.sendMessage(msg);
	}

	void crewActionBar(Component msg) {
		crewActionBar(msg, false);
	}

	void crewActionBar(Component msg, boolean skipPilot) {
		for(Player p : crew())
			if( !(skipPilot && p.equals(pilot)) )
				p.sendActionBar(msg);
	}

	boolean isUnderway() {
		return gear != GEAR_STOP || Math.abs(currentSpeed) > 0.001f;
	}

	// The hull as players see it: display entities glide to each new position
	// over teleport-duration ticks, so the drawn hull trails the real one.
	private ShipDeck.Pose drawn;

	private void updateDeck() {
		Location a = helmAnchor.getLocation();
		ShipDeck.Pose from = drawn != null ? drawn : new ShipDeck.Pose(a.getX(), a.getY(), a.getZ(), shipYaw);
		float n = Math.max(1, SimpleShipsPlugin.configuration.teleportDuration);
		drawn = new ShipDeck.Pose(from.x() + (a.getX() - from.x()) / n, a.getY(), from.z() + (a.getZ() - from.z()) / n,
														UtilFuncs.wrapDegrees(from.yaw() + UtilFuncs.wrapDegrees(shipYaw - from.yaw()) / n));
		if( Math.abs(drawn.x() - a.getX()) < 1e-4 && Math.abs(drawn.z() - a.getZ()) < 1e-4
				&& Math.abs(UtilFuncs.wrapDegrees(drawn.yaw() - shipYaw)) < 1e-3 )
			drawn = new ShipDeck.Pose(a.getX(), a.getY(), a.getZ(), shipYaw);
		deck.update(a.getWorld(), from, drawn);
	}

	/** Just assembled: remember the waterline, size and helm, spawn the helm hitbox. */
	private void startSailing() {
		assembled = true;
		idleTicks = 0;
		baseAnchorY = helmAnchor.getLocation().getY();
		drawn = null;
		radius = 1f;
		helmOffset = null;
		for(MaterializedBlock mb : shipBlocks) {
			Vector3f o = mb.offset();
			radius = Math.max(radius, (float)Math.sqrt(o.x * o.x + o.z * o.z) + 1f);
			if( mb.data() != null && CustomBlocks.kindOf(mb.data()) == CustomBlocks.Kind.HELM )
				helmOffset = new Vector3f(o);
		}
		if( helmOffset != null ) {
			Location loc = cellBase(helmOffset).add(0, -0.05, 0);
			helmClicker = loc.getWorld().spawn(loc, Interaction.class, i -> {
					i.setInteractionWidth(1.1f);
					i.setInteractionHeight(1.1f);
					i.setResponsive(true);
					i.setPersistent(false);
					i.getPersistentDataContainer().set(CONTROL_KEY, PersistentDataType.STRING, HELM_TAG);
					i.getPersistentDataContainer().set(Constants.SHIP_HELM_ID_KEY, PersistentDataType.STRING, getUniqueIdStr());
				});
			Constants.markShipComponent(helmClicker);
		}
		updateChunkTickets();
	}

	/** Back to blocks (or sunk): take away everything that only exists while sailing. */
	private void endSailing() {
		deck.clear();
		damage.clear();
		if( helmClicker != null ) {
			helmClicker.remove();
			helmClicker = null;
		}
		clearChunkTickets();
		assembled = false;
		idleTicks = 0;
	}

	/** Someone right-clicked the wheel of a ship that is sailing without a pilot. */
	public boolean retakeHelm(Player player) {
		if( !assembled || damage.sinking )
			return false;
		if( pilot != null ) {
			player.sendActionBar(Component.text("Someone is already at the helm", NamedTextColor.YELLOW));
			return false;
		}
		mountPilot(player);
		pilot = player;
		hudTicks = 0;
		showSpeed();
		player.sendMessage("\u00a7aYou take the helm.");
		return true;
	}

	/** The pilot gets up while she is still sailing (or damaged): the ship carries on. */
	private void leaveHelm() {
		Player p = pilot;
		hideHud();
		dismountPilot();
		pilot = null;
		turningLeft = false;
		turningRight = false;
		if( p == null )
			return;
		if( isUnderway() )
			p.sendMessage("\u00a7eYou left the helm - she keeps sailing at " + GEAR_NAMES[gear]
										+ ". Right-click the wheel to take it again.");
		else
			p.sendMessage("\u00a7eYou left the helm. Patch the leaks, then take the helm and get off to drop anchor.");
	}

	/** Full of water: she goes down to the bottom and becomes a wreck there. */
	void startSinking() {
		if( damage.sinking )
			return;
		Location at = helmAnchor.getLocation();
		World world = at.getWorld();
		for(Player p : world.getNearbyPlayers(at, 64))
			p.sendMessage("\u00a74\u00a7lShe's sinking! Abandon ship!");
		if( pilot != null ) {
			hideHud();
			dismountPilot();
			pilot = null;
		}
		damage.sinking = true;
		damage.removeHitboxes();
		stopMoving();
		deck.clear();
		removeShipLights();
		shipLights.clear();
		if( helmClicker != null ) {
			helmClicker.remove();
			helmClicker = null;
		}
		// find where she comes to rest, facing the nearest compass direction
		float restYaw = UtilFuncs.getCardinalYaw(shipYaw);
		int ax = at.getBlockX(), az = at.getBlockZ();
		int y = at.getBlockY();
		while( y > at.getBlockY() - 64 && wreckFits(world, ax, y - 1, az, restYaw) )
			y--;
		sinkTargetY = y + HELM_VERTICAL_OFFSET;
		sinkTicks = 0;
		world.playSound(at, Sound.ENTITY_GENERIC_SPLASH, 2f, 0.5f);
		world.playSound(at, Sound.BLOCK_WOOD_BREAK, 2f, 0.4f);
	}

	private boolean wreckFits(World world, int ax, int y, int az, float restYaw) {
		Vector3f r = new Vector3f();
		for(MaterializedBlock mb : shipBlocks) {
			if( mb.data() == null )
				continue;
			r = UtilFuncs.rotateOffsetCardinal(mb.offset(), shipYawAtAssemble, restYaw, r);
			int by = y + Math.round(r.y);
			if( by <= world.getMinHeight() )
				return false;
			if( !BlockSupport.canPassThru(world.getBlockAt(ax + Math.round(r.x), by, az + Math.round(r.z))) )
				return false;
		}
		return true;
	}

	private void sinkStep() {
		Location loc = helmAnchor.getLocation().clone();
		double y = Math.max(sinkTargetY, loc.getY() - 0.04);
		loc.setY(y);
		moveHelm(loc);
		doMoves();
		updateChunkTickets();
		if( ++sinkTicks % 4 == 0 )
			loc.getWorld().spawnParticle(Particle.BUBBLE_COLUMN_UP, loc, 40, radius / 2, 1.0, radius / 2, 0.1);
		if( sinkTicks % 40 == 0 )
			loc.getWorld().playSound(loc, Sound.BLOCK_BUBBLE_COLUMN_WHIRLPOOL_AMBIENT, 1.5f, 0.6f);
		if( y <= sinkTargetY + 1e-6 ) {
			align();
			disassemble();
			Location at = helmAnchor.getLocation();
			for(Player p : at.getWorld().getNearbyPlayers(at, 64))
				p.sendMessage("\u00a73The ship has gone down. Her wreck lies on the bottom.");
		}
	}

	private static long chunkKey(int x, int z) {
		return ((long)x << 32) | (z & 0xffffffffL);
	}

	/** Keep the chunks under a sailing ship loaded so her entities are never unloaded. */
	private void updateChunkTickets() {
		Location a = helmAnchor.getLocation();
		World w = a.getWorld();
		int r = 1 + (int)(radius / 16f);
		int cx = a.getBlockX() >> 4, cz = a.getBlockZ() >> 4;
		Set<Long> want = new HashSet<>();
		for(int dx = -r; dx <= r; dx++)
			for(int dz = -r; dz <= r; dz++)
				want.add(chunkKey(cx + dx, cz + dz));
		if( want.equals(tickets) && w.equals(ticketWorld) )
			return;
		Plugin plugin = JavaPlugin.getPlugin(SimpleShipsPlugin.class);
		if( ticketWorld != null && !ticketWorld.equals(w) )
			clearChunkTickets();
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

	private void clearChunkTickets() {
		if( ticketWorld != null ) {
			Plugin plugin = JavaPlugin.getPlugin(SimpleShipsPlugin.class);
			for(long k : tickets)
				ticketWorld.removePluginChunkTicket((int)(k >> 32), (int)k, plugin);
		}
		tickets.clear();
		ticketWorld = null;
	}

	private void moveHelm(Location loc) {
		helmAnchor.teleport(loc);
		helmSeat.teleport(loc);
		if( pilotMount != null && pilotMount.isValid() )
			pilotMount.teleport(mountLocation(loc), TeleportFlag.EntityState.RETAIN_PASSENGERS);
	}

	// ------------------------------------------------------------------
	// The pilot rides an invisible display entity, not the armor stand.
	// Armor stands only send their position every 3 ticks while the ship's
	// block displays update every tick, so a pilot on the stand jittered
	// against the deck.  A display updates and interpolates exactly like
	// the hull, so the pilot glides with it.
	// ------------------------------------------------------------------
	private ItemDisplay pilotMount;

	private Location mountLocation(Location anchor) {
		// a display's rider sits at its origin; the stand's rider sat on its top
		return anchor.clone().add(0, helmAnchor.getHeight(), 0);
	}

	private void mountPilot(Player player) {
		dismountPilot();
		Location loc = mountLocation(helmAnchor.getLocation());
		pilotMount = loc.getWorld().spawn(loc, ItemDisplay.class, d -> {
				d.setPersistent(false);
				d.setGravity(false);
				d.setInterpolationDelay(-1);
				d.setTeleportDuration(SimpleShipsPlugin.configuration.teleportDuration);
				d.getPersistentDataContainer().set(CONTROL_KEY, PersistentDataType.STRING, MOUNT_TAG);
				d.getPersistentDataContainer().set(Constants.SHIP_HELM_ID_KEY, PersistentDataType.STRING, getUniqueIdStr());
			});
		Constants.markShipComponent(pilotMount);
		pilotMount.addPassenger(player);
	}

	private void dismountPilot() {
		if( pilotMount != null ) {
			releasing = true;
			pilotMount.eject();
			pilotMount.remove();
			pilotMount = null;
			releasing = false;
		}
	}

	private boolean isBlockTouchingWater(Location loc) {
		//only on the cardinals, not up or down
		Location west = loc.clone().add(-1,0,0);
		Location east = loc.clone().add(1,0,0);
		Location north = loc.clone().add(0,0,-1);
		Location south = loc.clone().add(0,0,1);
		if( Material.WATER == west.getBlock().getType() ||
				Material.WATER == east.getBlock().getType() ||
				Material.WATER == north.getBlock().getType() ||
				Material.WATER == south.getBlock().getType())
			return true;
		return false;
	}


	private boolean isHelmStand(ArmorStand stand) {
		return stand.getUniqueId().equals(helmAnchor.getUniqueId());
	}
	private void captureEntityPad(CompositeDisplay cd, Location anchor, float shipYawAtAssemble) {
		EntityPad pad = new EntityPad(cd);
		entityPads.add(new EntityPadHandle(pad, anchor, shipYawAtAssemble));
	}
	private void captureParrotPerch(CompositeDisplay cd,Location anchor, float shipYawAtAssemble) {
		ParrotPerch perch = new ParrotPerch(cd);
		parrotPerchs.add(new ParrotPerchHandle(perch, anchor, shipYawAtAssemble));
	}
	private void capturePassengerSeat(CompositeDisplay cd, Location anchor, float shipYawAtAssemble) {
		PassengerSeat seat = new PassengerSeat(cd);
		passengerSeats.add(new PassengerSeatHandle(seat, anchor, shipYawAtAssemble));
	}
	private void findAllEntitiesInBounds(HashSet<Vector3i> blocksInShip) {
		Location anchor = helmAnchor.getLocation();
		BoundingBox largerBox = shipBounds.clone().expand(1.0);
		Vector3i blockLoc = new Vector3i();
		Quaternionf inverseShipRotation = new Quaternionf().rotateY((float)Math.toRadians(-shipYawAtAssemble));

		LOG(0,"fae: Looking for entities in box %s ", largerBox);
		for(Entity entity : anchor.getWorld().getNearbyEntities(largerBox)) {
			Location eloc = entity.getLocation().clone();
			if(!largerBox.contains(eloc.getX(), eloc.getY(), eloc.getZ()))
				continue;

			
			if( entity.getVehicle() != null ) {
				//this entity is riding in/on another entity, any direct teleports of the
				//entity will break that hierarchy, so we won't manage these independently.
				continue;
			}
			
			Vector3f worldOffset = new Vector3f((float)(eloc.getX() - anchor.getX()),
																		 (float)(eloc.getY() - anchor.getY()),
																		 (float)(eloc.getZ() - anchor.getZ()));


			if( entity instanceof Interaction inter) {
				if(Constants.isShipComponent(inter)) {
					CompositeDisplay cd = CompositeDisplay.reconstituteFromInteraction(Constants.ENTITY_PAD_ITEM_TYPE, inter);
					if( cd != null ) {
						captureEntityPad(cd, anchor, shipYawAtAssemble);
						continue;
					}
					cd = CompositeDisplay.reconstituteFromInteraction(Constants.PASSENGER_SEAT_ITEM_TYPE, inter);
					if( cd != null ) {
						capturePassengerSeat(cd, anchor, shipYawAtAssemble);
						continue;
					}
					cd = CompositeDisplay.reconstituteFromInteraction(Constants.PARROT_PERCH_ITEM_TYPE, inter);
					if( cd != null ) {
						captureParrotPerch(cd, anchor, shipYawAtAssemble);
						continue;
					}
				}
				interactions.add(new InteractionHandle(inter, anchor, shipYawAtAssemble));
				continue;
			}
			if( entity instanceof ArmorStand stand) {
				if(isHelmStand(stand) ) {
					continue;
				}
				if( CompositeDisplay.isCompositeDisplayEntity(Constants.PARROT_PERCH_ITEM_TYPE, entity)) {
					continue;
				}
				if( CompositeDisplay.isCompositeDisplayEntity(Constants.ENTITY_PAD_ITEM_TYPE, entity)) {
					continue;
				}
				if( CompositeDisplay.isCompositeDisplayEntity(Constants.PASSENGER_SEAT_ITEM_TYPE, entity)) {
					continue;
				}
				armorStands.add(new ArmorStandHandle(stand, anchor, shipYawAtAssemble));
			}
			if(Constants.isShipComponent(entity)) {
				continue;
			}

			if( entity instanceof Display display) {
				//previous check for ship component should have skipped any ship blocks.
				otherDisplayEntities.add(new DisplayEntityHandle(display, anchor, shipYawAtAssemble));
				continue;
			} else 	if(entity instanceof ItemFrame frame) {
				BlockFace attachedFace = frame.getAttachedFace();
				Block attachedBlock = frame.getLocation().getBlock().getRelative(attachedFace);
				Location attachedLoc = attachedBlock.getLocation();
				blockLoc.set(attachedLoc.getBlockX(), attachedLoc.getBlockY(), attachedLoc.getBlockZ());
															
				
				if(BlockSupport.isBlockAllowed(attachedBlock) && blocksInShip.contains(blockLoc)) {
					itemFrames.add(new ItemFrameHandle(anchor, eloc, worldOffset, frame));
					frame.remove();
				}
			} else {
				LOG(0,"Entity is un-supported: %s %s", entity.getType().name(), entity.getName());
			}
		}
	}
	
	private void removeShipLights() {
		for(MovingBlock ls : shipLights ) {
			ls.remove();
		}
	}

	private void checkPlayerRespawn(Location anchor, Player player, HashSet<Vector3i> blocksInShip) {
		LOG(0,"Checking for respawn for %s", player.getUniqueId().toString());
		Location loc = player.getRespawnLocation();
		if( loc == null ) {
			LOG(0,"No respawn point set for player");
			return;
		}

		Vector3i blockLoc = new Vector3i();
		boolean isOnShip = false;
		for(int y = -1; !isOnShip && y <= 1; y++) {
			for(int z = -1; !isOnShip && z <= 1; z++) {
				for(int x = -1; !isOnShip && x <= 1; x++) {
					blockLoc.set(x + loc.getBlockX(),y + loc.getBlockY(), z + loc.getBlockZ());
					if( blocksInShip.contains(blockLoc)) {
						Block blockAt = loc.getWorld().getBlockAt(blockLoc.x, blockLoc.y, blockLoc.z);
						if( blockAt != null && (blockAt.getBlockData() instanceof Bed)) {
							isOnShip = true;
							break;
						}
					}
				}
			}
		}
			

		if(isOnShip ) {
			blockLoc.set(loc.getBlockX(), loc.getBlockY(), loc.getBlockZ());
			LOG(0,"Respawn (%d,%d,%d) for %s found in ship", blockLoc.x, blockLoc.y, blockLoc.z, player.getUniqueId().toString());
			Vector3f offset = new Vector3f(loc.getBlockX() - anchor.getBlockX(),
																		 loc.getBlockY() - anchor.getBlockY(),
																		 loc.getBlockZ() - anchor.getBlockZ());
			respawns.add(new RespawnHandle(player, offset));
		} else {
			LOG(0,"Respawn point not on ship");
		}
	}

	
	
	record BlockAndState(Block block, BlockState state, ItemStack[] inventoryContents) { }
}



