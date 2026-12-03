package simpleships;
/*
 * SimpleShips
 * Copyright (c) 2026, Jere McDevitt
 *
 * Licensed under the MIT License.
 * See LICENSE file in the project root for full license information.
 */

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Input;
import org.bukkit.entity.Interaction;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerInputEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import static simpleships.SimpleShipsPlugin.LOG;

/**
 * The HelmListener is responsible for most of the management
 * of a ship's helm and for the player input and events.
 */
public class HelmListener implements Listener {
	static Map<UUID, Ship>     playerToShip = new HashMap<>();
	static Map<String, Player> mountedPlayers = new HashMap<>();
	static Map<String, Ship>   shipById = new HashMap<>();
	final SimpleShipsPlugin plugin;

	public HelmListener(SimpleShipsPlugin plugin) {
		this.plugin = plugin;
	}
	

	public void flushAll() {
		LOG(0,"Flushing all");
		for(Ship ship : shipById.values()) {
			ship.forceUnmount();
		}
		playerToShip.clear();
		mountedPlayers.clear();
		shipById.clear();
	}
		
	public void onDisable() {
		flushAll();
	}

	
	@EventHandler
	public void onPlayerQuit(PlayerQuitEvent evt) {
		Player player = evt.getPlayer();
		unmountPlayer(player, true);
	}

	@EventHandler
	public void onPlayerDeath(PlayerDeathEvent evt) {
		LOG(0,"Player died, restoring ship ");
		Player player = evt.getPlayer();
		if( player == null )
			return;
		
		Ship ship = playerToShip.get(player.getUniqueId());
		if( ship == null )
			return;

		Bukkit.getScheduler().runTaskLater(plugin, () -> {
				ship.forceUnmount();
				LOG(0,"Unmounting player");
			}, 5L);
	}

	static public void onPlayerPlaceEntity(PlayerInteractEvent event, ItemStack itemStack) {
		Player player = event.getPlayer();

		Block block = event.getClickedBlock();
		if( block == null )
			return;
		if( CustomBlocks.isCustom(block) && !player.isSneaking() )
			return; // clicking an existing helm/seat uses it

		if( !BlockSupport.isBlockAllowedForHelm(block.getType())) {
			LOG(1, player, "The helm must be placed on top of a deck block (planks, logs, wool, glass...)");
			return;
		}
		if( BlockSupport.isLowerSlab(block)) {
			LOG(1, player, "Helm can not be placed on a lower slab");
			return;
		}

		// the pilot sits on the deck block you clicked; the console goes in front of them
		BlockFace facing = player.getFacing();
		Block pilotSpot = block.getRelative(BlockFace.UP);
		Block console = pilotSpot.getRelative(facing);
		if( !pilotSpot.isReplaceable() || !console.isReplaceable() || !console.getRelative(BlockFace.UP).isReplaceable() ) {
			LOG(1, player, "The helm needs room: an empty space above the deck for the pilot and two in front of it for the wheel");
			return;
		}
		if( CustomBlockListener.blocked(console) ) {
			LOG(1, player, "Something is in the way of the helm");
			return;
		}

		int maxShips = ShipRegistry.maxShips(player);
		int owned = ShipRegistry.count(player.getUniqueId());
		if( maxShips != -1 && owned >= maxShips ) {
			LOG(1, player, "You already own %d ship%s (the limit is %d). Break one of your helms first.", owned, owned == 1 ? "" : "s", maxShips);
			return;
		}

		Ship ship = new Ship(facing, block.getLocation());
		shipById.put(ship.getUniqueIdStr(), ship);
		ship.setOwner(player.getUniqueId());
		ShipRegistry.add(player.getUniqueId(), ship.getUniqueIdStr());

		CustomBlocks.place(console, CustomBlocks.Kind.HELM, facing);
		CustomBlocks.spawnPilotSeat(pilotSpot, facing);
		CustomBlockListener.playPlace(console);

		if(player.getGameMode() != GameMode.CREATIVE) {
			itemStack.subtract(1);
		}
	}

	static Ship findShipByHelmBlock(Block block) {
		for(Ship ship : shipById.values()) {
			if( block.equals(ship.getHelmBlock()) )
				return ship;
		}
		return null;
	}

	static void mountShip(Player player, Ship ship) {
		ship.mount(player);
		mountedPlayers.put(ship.getUniqueIdStr(), player);
		playerToShip.put(player.getUniqueId(), ship);
	}

	static void removeShip(Ship ship) {
		if( ship == null )
			return;
		ship.removeHelm(false); // the block itself is being broken by the caller
		shipById.remove(ship.getUniqueIdStr());
	}


	/**
	 * Locate existing armor stands when the world or a chunk is loaded
	 */
	public void rehydrateHelms() {
		for(World world : Bukkit.getWorlds()) {
			for(ArmorStand stand : world.getEntitiesByClass(ArmorStand.class)) {
				checkIfIsHelmStand(stand, "startup");
			}
		}
	}

	static public void onEntityClicked(Player player, ArmorStand stand, PlayerInteractAtEntityEvent event) {

		//sneak right clicking on a helm results in ship materializing but player not
		//actually mounting.  This should prevent that
		if( player.isSneaking()) {
			event.setCancelled(true);
			return;
		}
		
		String shipHelmId = stand.getPersistentDataContainer().get(Constants.SHIP_HELM_ID_KEY, PersistentDataType.STRING);
		if( shipHelmId == null ) {
			return;
		}

		Ship ship = shipById.get(shipHelmId);
		Location standLoc = stand.getLocation().clone();
		if(ship == null ) {
			LOG(1,player,"Problem with helm, no ship associated with it.  Pickup and replace");
			return;
		}
		
		ship.mount(player);
		mountedPlayers.put(ship.getUniqueIdStr(), player);
		playerToShip.put(player.getUniqueId(), ship);
	}

	static public void onEntityHit(Player player, ArmorStand stand, EntityDamageByEntityEvent event) {

		if( stand.getPersistentDataContainer().has(Constants.SHIP_HELM_ID_KEY)) {
			event.setCancelled(true);

			if( player.isSneaking() ) {
				String shipId = stand.getPersistentDataContainer().get(Constants.SHIP_HELM_ID_KEY, PersistentDataType.STRING);
				Ship ship = shipById.get(shipId);
				if( ship != null && ship.isPiloted()) {
					LOG(0, player, "Helm must be dismounted before picking it up.");
					return;
				}
				if( ship != null ) {
					ship.removeHelm();
					shipById.remove(shipId);
					if( player.getGameMode() != GameMode.CREATIVE) {
						SimpleShipsPlugin.giveHelmToPlayer(player);
					}
				} else {
					removeLooseHelm(stand, shipId);
				}
			}
		}
	}
	
	public void onChunkLoad(ArmorStand stand) {
		checkIfIsHelmStand(stand, "chunkLoad");
	}

	private void checkIfIsHelmStand(ArmorStand stand, String fromWhere) {
		String type = stand.getPersistentDataContainer().get(Constants.ITEM_TYPE_KEY, PersistentDataType.STRING);
		if(!Constants.SHIP_HELM_ITEM_TYPE.equals(type))
			return;

		String id = stand.getPersistentDataContainer().get(Constants.SHIP_HELM_ID_KEY, PersistentDataType.STRING);
		if(id == null)
			return;

		// TODO consider using a factory to rehydrate to do additional checks
		Ship ship = new Ship(stand);
		shipById.put(id, ship);
	}
	
	@EventHandler
	public void onPlayerInput(PlayerInputEvent event) {
		Input input = event.getInput();
		Player player = event.getPlayer();
		UUID playerId = player.getUniqueId();
		
		Ship ship = playerToShip.get(playerId);
		if( ship == null )
			return;

		if( !ship.isPlayerPilot(player))
			return;
		
		if(input.isSneak()) {
			ship.unmount(player);
		} else {
			if(input.isForward() ) {
				ship.moveForward(true);
			} else {
				ship.moveForward(false);
			}
			if( input.isBackward() ) {
				ship.moveBackward(true);
			} else {
				ship.moveBackward(false);
			}
			if( input.isLeft() ) {
				ship.turnLeft(true);
			} else {
				ship.turnLeft(false);
			}
			if( input.isRight() ) {
				ship.turnRight(true);
			} else {
				ship.turnRight(false);
			}
			if( input.isSprint() ) {
				ship.align();
			}
			if(input.isJump() ) {
				ship.autoMove(); // all stop
			}
		}
	}


	/** Right-click on a sailing ship's wheel (take the helm) or on a leak (patch it). */
	@EventHandler
	public void onShipControlClicked(PlayerInteractEntityEvent event) {
		if( !(event.getRightClicked() instanceof Interaction hit) )
			return;
		String tag = hit.getPersistentDataContainer().get(Ship.CONTROL_KEY, PersistentDataType.STRING);
		if( tag == null )
			return;
		event.setCancelled(true);
		if( event.getHand() != EquipmentSlot.HAND )
			return;
		String id = hit.getPersistentDataContainer().get(Constants.SHIP_HELM_ID_KEY, PersistentDataType.STRING);
		Ship ship = id == null ? null : shipById.get(id);
		if( ship == null || !ship.assembled ) {
			hit.remove();
			return;
		}
		Player player = event.getPlayer();
		if( ShipDamage.LEAK_TAG.equals(tag) ) {
			ship.damage.patch(player, hit);
		} else if( Ship.HELM_TAG.equals(tag) && ship.retakeHelm(player) ) {
			mountedPlayers.put(ship.getUniqueIdStr(), player);
			playerToShip.put(player.getUniqueId(), ship);
		}
	}

	/** Under way, the pilot and crew can't let go (they would drop through the gliding hull). */
	@EventHandler(ignoreCancelled = true)
	public void onLetGo(org.bukkit.event.entity.EntityDismountEvent event) {
		if( !(event.getDismounted() instanceof org.bukkit.entity.ItemDisplay mount) )
			return;
		if( !Ship.MOUNT_TAG.equals(mount.getPersistentDataContainer().get(Ship.CONTROL_KEY, PersistentDataType.STRING)) )
			return;
		String id = mount.getPersistentDataContainer().get(Constants.SHIP_HELM_ID_KEY, PersistentDataType.STRING);
		Ship ship = id == null ? null : shipById.get(id);
		if( ship == null || !ship.assembled || ship.releasing )
			return;
		event.setCancelled(true);
		if( event.getEntity() instanceof Player p && !p.equals(ship.pilot) )
			p.sendActionBar(net.kyori.adventure.text.Component.text("Hold on - you can get up once she anchors",
				net.kyori.adventure.text.format.NamedTextColor.YELLOW));
	}

	public void doUpdate() {
		for(Ship ship : shipById.values()) {
			if( ship.isPiloted() || ship.sailing.active || ship.assembled ) {
				ship.doUpdate();
			}
		}
	}
	private static void removeLooseHelm(ArmorStand stand, String shipHelmId) {
		Location loc = stand.getLocation().clone().add(-0.5f, 0.5f, -0.5f);
		float yaw = loc.getYaw();
		
		for(BlockDisplay display : loc.getWorld().getEntitiesByClass(BlockDisplay.class)) {
			if(display.getLocation().distanceSquared(loc) >= 4)
				break;
			String seatHelmId = stand.getPersistentDataContainer().get(Constants.SHIP_HELM_ID_KEY, PersistentDataType.STRING);
			if(shipHelmId.equals(seatHelmId)) {
				display.remove();
			}
		}
		
		stand.remove();
	}

	static public boolean isShipHelm(ArmorStand stand) {
		if(stand.getPersistentDataContainer().has(Constants.SHIP_HELM_ID_KEY))
			return true;
		return false;
	}

	private void unmountPlayer(Player player, boolean forceShipRestore) {
		UUID playerId = player.getUniqueId();
		Ship ship = playerToShip.get(playerId);
		if( ship == null ) {
			return;
		}

		if( ship.isPlayerPilot(player) ) {
			if( forceShipRestore ) 
				ship.forceUnmount();
			else
				ship.unmount(player);
		}
	}

}
