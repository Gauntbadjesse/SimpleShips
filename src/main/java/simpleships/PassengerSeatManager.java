package simpleships;
/*
 * Copyright (c) 2026, Jere McDevitt
 *
 * Licensed under the MIT License.
 * See LICENSE file in the project root for full license information.
 *
 * Responsible for handling details related to the entity pad
 */

import java.util.UUID;
import net.kyori.adventure.text.Component;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import static simpleships.SimpleShipsPlugin.LOG;

public class PassengerSeatManager implements Listener {
	final SimpleShipsPlugin plugin;

	public PassengerSeatManager(SimpleShipsPlugin plugin) {
		this.plugin = plugin;
	}

	@EventHandler
	public void onPlayerPlace(PlayerInteractEvent event) {
		if( event.getAction() != Action.RIGHT_CLICK_BLOCK)
			return;
		ItemStack itemStack = event.getItem();
		if(itemStack == null )
			return;
		ItemMeta meta = itemStack.getItemMeta();
		if(meta == null )
			return;

		String type = meta.getPersistentDataContainer().get(Constants.ITEM_TYPE_KEY, PersistentDataType.STRING);
		if(!Constants.PASSENGER_SEAT_ITEM_TYPE.equals(type))
			return;

		// seats are now a real block (see CustomBlocks); older display seats keep working below
		CustomBlockListener.placeSeat(event, itemStack);
	}

	@EventHandler
	public void onEntityClicked(PlayerInteractAtEntityEvent event) {
		Entity entity = event.getRightClicked();
		Interaction inter = null;
		if( entity instanceof Interaction) {
			inter = (Interaction)event.getRightClicked();
		} else {
			String id = entity.getPersistentDataContainer().get(Constants.SS_CD_INTERACTION_ID, PersistentDataType.STRING);
			if( id == null )
				return;
			Entity byid = entity.getWorld().getEntity(UUID.fromString(id));
			if( byid == null )
				return;
			if( !(byid instanceof Interaction)) {
				return;
			}
			inter = (Interaction)byid;
		}
		
		CompositeDisplay cd = CompositeDisplay.reconstituteFromInteraction(Constants.PASSENGER_SEAT_ITEM_TYPE, inter);
		if( cd == null )
			return;
		
		event.setCancelled(true);
		
		Player player = event.getPlayer();

		if( cd.hasPassenger() ) {
			player.sendMessage("Passenger seat already occupied");
			return;
		}
		
		if( player.isSneaking()) {
			cd.removePassengers();
			return;
		}
		cd.mountPassenger(player);
	}

	@EventHandler
	public void onEntityHit(EntityDamageByEntityEvent event) {
		
		if( !(event.getDamager() instanceof Player player))
			return;  //only care about players causing damage
		if( !(event.getEntity() instanceof Interaction inter )) {
			return;
		}
		CompositeDisplay cd = CompositeDisplay.reconstituteFromInteraction(Constants.PASSENGER_SEAT_ITEM_TYPE, inter);
		if( cd == null )
			return;

		event.setCancelled(true);
		if( player.isSneaking()) {
			if( cd.hasPassenger()) {
				player.sendMessage("Need to remove passenger before picking seat up");
				return;
			} else {
				cd.remove(); 
				if( player.getGameMode() != GameMode.CREATIVE) {
					giveSeatToPlayer(player);
				}
			}
		}
	}
		
	static public void giveSeatToPlayer(Player player) {
		ItemStack itemStack = createPassengerSeatItemStack();
		if( itemStack != null )
			player.getInventory().addItem(itemStack);
	}

	static public ItemStack createPassengerSeatItemStack() {
		ItemStack itemStack = ItemStack.of(Material.MANGROVE_STAIRS);
		ItemMeta meta = itemStack.getItemMeta();

		if( meta == null ) {
			return null;
		}

		meta.displayName(Component.text(Constants.getStringFor(Constants.PASSENGER_SEAT_ITEM_TYPE)));
		meta.getPersistentDataContainer().set(Constants.ITEM_TYPE_KEY, PersistentDataType.STRING, Constants.PASSENGER_SEAT_ITEM_TYPE);
		meta.setItemModel(new org.bukkit.NamespacedKey(Constants.NAME_SPACE, "passenger_seat"));
		itemStack.setItemMeta(meta);
		return itemStack;
	}
}
