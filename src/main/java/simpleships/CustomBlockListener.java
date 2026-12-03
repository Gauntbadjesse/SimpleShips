package simpleships;
/*
 * SimpleShips
 * Copyright (c) 2026, Jere McDevitt
 *
 * Licensed under the MIT License.
 * See LICENSE file in the project root for full license information.
 */

import java.util.Collection;
import java.util.Iterator;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityDismountEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.BoundingBox;

/**
 * Handles the real-block helm console and passenger seat: taking the
 * helm / sitting on right click, normal mining with the right drops, and
 * cleaning up the display part drawn on top.
 */
public class CustomBlockListener implements Listener {
	static final NamespacedKey SEAT_STAND_KEY = new NamespacedKey(Constants.NAME_SPACE, "seat_stand");
	/** Rider stand height above the seat block's bottom (seat top + 0.1, as the original stair seat). */
	static final double SEAT_STAND_HEIGHT = 1.1;

	private final Plugin plugin;

	public CustomBlockListener(Plugin plugin) {
		this.plugin = plugin;
	}

	// ------------------------------------------------------------------
	// Placing
	// ------------------------------------------------------------------

	static void placeSeat(PlayerInteractEvent event, ItemStack itemStack) {
		Player player = event.getPlayer();
		Block clicked = event.getClickedBlock();
		if( clicked == null )
			return;
		if( CustomBlocks.isCustom(clicked) && !player.isSneaking() )
			return; // right clicking a seat/helm uses it instead

		event.setCancelled(true);
		Block target = clicked.isReplaceable() ? clicked : clicked.getRelative(event.getBlockFace());
		if( !target.isReplaceable() || !target.getRelative(BlockFace.UP).isReplaceable() ) {
			player.sendMessage("The seat needs an empty space (and room above it for the backrest)");
			return;
		}
		if( blocked(target) ) {
			player.sendMessage("Something is in the way of the seat");
			return;
		}

		CustomBlocks.place(target, CustomBlocks.Kind.SEAT, player.getFacing());
		playPlace(target);
		if( player.getGameMode() != GameMode.CREATIVE )
			itemStack.subtract(1);
	}

	static boolean blocked(Block block) {
		return !block.getWorld().getNearbyEntities(BoundingBox.of(block), e -> e instanceof LivingEntity).isEmpty();
	}

	static void playPlace(Block block) {
		block.getWorld().playSound(block.getLocation().add(0.5, 0.5, 0.5), Sound.BLOCK_WOOD_PLACE, 1f, 0.8f);
	}

	// ------------------------------------------------------------------
	// Using
	// ------------------------------------------------------------------

	@EventHandler(priority = EventPriority.LOW)
	public void onUse(PlayerInteractEvent event) {
		if( event.getAction() != Action.RIGHT_CLICK_BLOCK )
			return;
		Block block = event.getClickedBlock();
		if( block == null )
			return;
		CustomBlocks.Kind kind = CustomBlocks.kindOf(block);
		if( kind == null )
			return;

		Player player = event.getPlayer();
		if( player.isSneaking() )
			return; // sneak + right click places things against it like a normal block

		event.setCancelled(true);
		if( event.getHand() != EquipmentSlot.HAND )
			return;

		if( kind == CustomBlocks.Kind.HELM ) {
			Ship ship = HelmListener.findShipByHelmBlock(block);
			if( ship == null ) {
				player.sendMessage("This helm has lost its ship. Break it and place it again.");
				return;
			}
			if( ship.isPiloted() ) {
				player.sendMessage("Someone is already at the helm");
				return;
			}
			HelmListener.mountShip(player, ship);
		} else {
			sit(player, block);
		}
	}

	private void sit(Player player, Block block) {
		for(ArmorStand stand : seatStands(block)) {
			if( !stand.getPassengers().isEmpty() ) {
				player.sendMessage("Passenger seat already occupied");
				return;
			}
			stand.remove();
		}
		if( player.isInsideVehicle() )
			player.leaveVehicle();

		BlockFace facing = CustomBlocks.facingOf(block);
		Location loc = block.getLocation().add(0.5, SEAT_STAND_HEIGHT, 0.5);
		loc.setYaw(UtilFuncs.getDegreesFromFace(facing.getOppositeFace()));
		ArmorStand stand = block.getWorld().spawn(loc, ArmorStand.class, as -> {
				as.setSmall(true);
				as.setInvisible(true);
				as.setMarker(false);
				as.setGravity(false);
				as.setInvulnerable(true);
				as.setPersistent(false);
				as.setCanTick(false);
				as.getPersistentDataContainer().set(SEAT_STAND_KEY, PersistentDataType.BOOLEAN, true);
			});
		stand.addPassenger(player);
	}

	static List<ArmorStand> seatStands(Block block) {
		BoundingBox box = new BoundingBox(block.getX(), block.getY() + 0.5, block.getZ(),
																			block.getX() + 1, block.getY() + 1.8, block.getZ() + 1);
		Collection<Entity> found = block.getWorld().getNearbyEntities(box,
			e -> e instanceof ArmorStand && e.getPersistentDataContainer().has(SEAT_STAND_KEY));
		return found.stream().map(e -> (ArmorStand) e).toList();
	}

	@EventHandler
	public void onDismount(EntityDismountEvent event) {
		if( !(event.getDismounted() instanceof ArmorStand stand) )
			return;
		if( !stand.getPersistentDataContainer().has(SEAT_STAND_KEY) )
			return;
		Bukkit.getScheduler().runTask(plugin, () -> {
				if( stand.isValid() && stand.getPassengers().isEmpty() )
					stand.remove();
			});
	}

	// ------------------------------------------------------------------
	// Breaking
	// ------------------------------------------------------------------

	@EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
	public void onBreak(BlockBreakEvent event) {
		Block block = event.getBlock();
		CustomBlocks.Kind kind = CustomBlocks.kindOf(block);
		if( kind == null )
			return;
		Player player = event.getPlayer();
		if( kind == CustomBlocks.Kind.HELM ) {
			Ship ship = HelmListener.findShipByHelmBlock(block);
			if( ship != null && ship.isPiloted() ) {
				event.setCancelled(true);
				player.sendMessage("Helm must be dismounted before breaking it.");
				return;
			}
			HelmListener.removeShip(ship);
		} else {
			ejectSeat(block);
		}

		// no vanilla drops (and for the infested block, no silverfish)
		event.setDropItems(false);
		event.setExpToDrop(0);
		CustomBlocks.removeParts(block);
		if( player.getGameMode() != GameMode.CREATIVE )
			dropItem(block, kind);
	}

	private static void ejectSeat(Block block) {
		for(ArmorStand stand : seatStands(block)) {
			stand.eject();
			stand.remove();
		}
	}

	private static void dropItem(Block block, CustomBlocks.Kind kind) {
		ItemStack drop = kind == CustomBlocks.Kind.HELM
			? HelmSeat.createShipHelmItemStack()
			: PassengerSeatManager.createPassengerSeatItemStack();
		if( drop != null )
			block.getWorld().dropItemNaturally(block.getLocation().add(0.5, 0.5, 0.5), drop);
	}

	@EventHandler(ignoreCancelled = true)
	public void onEntityExplode(EntityExplodeEvent event) {
		handleExplosion(event.blockList());
	}

	@EventHandler(ignoreCancelled = true)
	public void onBlockExplode(BlockExplodeEvent event) {
		handleExplosion(event.blockList());
	}

	private void handleExplosion(List<Block> blocks) {
		Iterator<Block> it = blocks.iterator();
		while( it.hasNext() ) {
			Block block = it.next();
			CustomBlocks.Kind kind = CustomBlocks.kindOf(block);
			if( kind == null )
				continue;
			it.remove();
			if( kind == CustomBlocks.Kind.HELM ) {
				Ship ship = HelmListener.findShipByHelmBlock(block);
				if( ship != null && ship.isPiloted() )
					continue; // the helm survives while someone is steering
				HelmListener.removeShip(ship);
			} else {
				ejectSeat(block);
			}
			CustomBlocks.removeParts(block);
			block.setType(Material.AIR, false);
			dropItem(block, kind);
		}
	}

	/** Silverfish burrowing in/out would turn the seat into stone bricks. */
	@EventHandler(ignoreCancelled = true)
	public void onEntityChangeBlock(EntityChangeBlockEvent event) {
		if( CustomBlocks.isCustom(event.getBlock()) )
			event.setCancelled(true);
	}

	@EventHandler(ignoreCancelled = true)
	public void onPistonExtend(BlockPistonExtendEvent event) {
		for(Block b : event.getBlocks())
			if( CustomBlocks.isCustom(b) ) {
				event.setCancelled(true);
				return;
			}
	}

	@EventHandler(ignoreCancelled = true)
	public void onPistonRetract(BlockPistonRetractEvent event) {
		for(Block b : event.getBlocks())
			if( CustomBlocks.isCustom(b) ) {
				event.setCancelled(true);
				return;
			}
	}
}
