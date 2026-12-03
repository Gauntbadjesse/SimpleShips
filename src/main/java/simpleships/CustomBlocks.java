package simpleships;
/*
 * SimpleShips
 * Copyright (c) 2026, Jere McDevitt
 *
 * Licensed under the MIT License.
 * See LICENSE file in the project root for full license information.
 */

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.Slab;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.BoundingBox;

/**
 * The helm console and passenger seat are real blocks.  A plugin can't
 * add new block types to the client, so they are built on vanilla blocks
 * that can't be obtained in survival, which the resource pack redraws
 * and renames (so F3 / Jade show "Ship Helm" and "Passenger Seat"):
 *
 *   HELM: petrified_oak_slab (type=double) - breaks like wood
 *   SEAT: infested_chiseled_stone_bricks   - breaks quickly by hand
 *
 * Those blocks have no facing, so the parts that point somewhere (the
 * wheel, the backrest) are item display entities sitting on top of the
 * block.  The ship carries and turns them like any other display entity.
 *
 * Keep in sync with tools/make_pack_json.py.
 */
public final class CustomBlocks {
	public enum Kind { HELM, SEAT }

	public static final Material HELM_BLOCK = Material.PETRIFIED_OAK_SLAB;
	public static final Material SEAT_BLOCK = Material.INFESTED_CHISELED_STONE_BRICKS;

	/** PDC tag on the display entity drawn on top of a helm/seat block. */
	static final NamespacedKey PART_KEY = new NamespacedKey(Constants.NAME_SPACE, "block_part");

	private CustomBlocks() {}

	public static BlockData create(Kind kind) {
		if( kind == Kind.HELM ) {
			Slab slab = (Slab) Bukkit.createBlockData(HELM_BLOCK);
			slab.setType(Slab.Type.DOUBLE);
			return slab;
		}
		return Bukkit.createBlockData(SEAT_BLOCK);
	}

	/** @return the kind of custom block, or null for anything else */
	public static Kind kindOf(BlockData data) {
		if( data == null )
			return null;
		Material mat = data.getMaterial();
		if( mat == HELM_BLOCK )
			return Kind.HELM;
		if( mat == SEAT_BLOCK )
			return Kind.SEAT;
		return null;
	}

	public static Kind kindOf(Block block) {
		Material mat = block.getType();
		if( mat == HELM_BLOCK )
			return Kind.HELM;
		if( mat == SEAT_BLOCK )
			return Kind.SEAT;
		return null;
	}

	public static boolean isCustom(BlockData data) {
		return kindOf(data) != null;
	}

	public static boolean isCustom(Block block) {
		return kindOf(block) != null;
	}

	/** Nothing in the block itself faces anywhere; the display part turns with the ship. */
	public static BlockData rotate(BlockData data, float fromYaw, float toYaw) {
		return data;
	}

	/** Place the block and the part drawn on top of it. */
	public static void place(Block block, Kind kind, BlockFace facing) {
		block.setBlockData(create(kind), false);
		spawnPart(block, kind, facing);
	}

	/**
	 * The part entity sits at the top-centre of the block (so it is lit by
	 * the air above, not darkened inside the block) and its yaw is the
	 * facing.  Its item model is drawn with model y=8 at the block's top.
	 */
	public static ItemDisplay spawnPart(Block block, Kind kind, BlockFace facing) {
		Location loc = block.getLocation().add(0.5, 1.0, 0.5);
		loc.setYaw(UtilFuncs.getDegreesFromFace(facing));
		loc.setPitch(0);
		String model = kind == Kind.HELM ? "helm_wheel_part" : "seat_back_part";

		ItemStack item = ItemStack.of(Material.PAPER);
		ItemMeta meta = item.getItemMeta();
		meta.setItemModel(new NamespacedKey(Constants.NAME_SPACE, model));
		item.setItemMeta(meta);

		return block.getWorld().spawn(loc, ItemDisplay.class, d -> {
				d.setItemStack(item);
				d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
				d.setBillboard(Display.Billboard.FIXED);
				d.setPersistent(true);
				d.setGravity(false);
				d.setViewRange(1.0f);
				d.getPersistentDataContainer().set(PART_KEY, PersistentDataType.STRING, kind.name());
			});
	}

	static final String PILOT_SEAT_TAG = "PILOT_SEAT";

	/**
	 * The pilot's chair: a lit 3D model in the space where the pilot sits
	 * (the block above the deck), facing the same way as the ship.
	 */
	public static ItemDisplay spawnPilotSeat(Block spot, BlockFace facing) {
		Location loc = spot.getLocation().add(0.5, 0.5, 0.5);
		loc.setYaw(UtilFuncs.getDegreesFromFace(facing));
		loc.setPitch(0);
		ItemStack item = ItemStack.of(Material.PAPER);
		ItemMeta meta = item.getItemMeta();
		meta.setItemModel(new NamespacedKey(Constants.NAME_SPACE, "pilot_seat_part"));
		item.setItemMeta(meta);
		return spot.getWorld().spawn(loc, ItemDisplay.class, d -> {
				d.setItemStack(item);
				d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
				d.setBillboard(Display.Billboard.FIXED);
				d.setPersistent(true);
				d.setGravity(false);
				d.getPersistentDataContainer().set(PART_KEY, PersistentDataType.STRING, PILOT_SEAT_TAG);
			});
	}

	public static void removePilotSeat(Block spot) {
		BoundingBox box = BoundingBox.of(spot).expand(0.1);
		for(var e : spot.getWorld().getNearbyEntities(box, e -> e instanceof ItemDisplay
																										&& PILOT_SEAT_TAG.equals(e.getPersistentDataContainer().get(PART_KEY, PersistentDataType.STRING))))
			e.remove();
	}

	/** The display part on top of this block, if any. */
	public static ItemDisplay findPart(Block block) {
		BoundingBox box = new BoundingBox(block.getX(), block.getY() + 0.5, block.getZ(),
																			block.getX() + 1, block.getY() + 1.5, block.getZ() + 1);
		for(var e : block.getWorld().getNearbyEntities(box, e -> e instanceof ItemDisplay && e.getPersistentDataContainer().has(PART_KEY)))
			return (ItemDisplay) e;
		return null;
	}

	public static void removeParts(Block block) {
		BoundingBox box = new BoundingBox(block.getX(), block.getY() + 0.5, block.getZ(),
																			block.getX() + 1, block.getY() + 1.5, block.getZ() + 1);
		for(var e : block.getWorld().getNearbyEntities(box, e -> e instanceof ItemDisplay && e.getPersistentDataContainer().has(PART_KEY)))
			e.remove();
	}

	/** Facing of a placed block, read from its part (north if the part is missing). */
	public static BlockFace facingOf(Block block) {
		ItemDisplay part = findPart(block);
		if( part == null )
			return BlockFace.NORTH;
		return faceFromYaw(part.getLocation().getYaw());
	}

	/** Inverse of UtilFuncs.getDegreesFromFace for the four cardinals. */
	public static BlockFace faceFromYaw(float yaw) {
		float target = UtilFuncs.wrapDegrees(UtilFuncs.getCardinalYaw(yaw));
		for(BlockFace f : new BlockFace[]{ BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST }) {
			float d = Math.abs(UtilFuncs.wrapDegrees(UtilFuncs.getDegreesFromFace(f)) - target);
			if( d < 1f || Math.abs(d - 360f) < 1f )
				return f;
		}
		return BlockFace.NORTH;
	}
}
