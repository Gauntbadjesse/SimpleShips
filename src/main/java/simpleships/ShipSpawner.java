package simpleships;
/*
 * SimpleShips
 * Copyright (c) 2026, Jere McDevitt
 *
 * Licensed under the MIT License.
 * See LICENSE file in the project root for full license information.
 */

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;

/**
 * /spawnship: builds a small ready-to-sail ship on the water in front of
 * an admin, facing the way they look.  13 long and 5 wide, with a keel and
 * hull down in the water, a railed deck, a mast with a 5x4 sail, the helm,
 * pilot chair and two passenger seats.  Built to pass every ship rule.
 */
public final class ShipSpawner {
	static final int LENGTH = 13;
	static final int MAST_U = 6;
	static final int SAIL_U = 7;
	static final int HELM_U = 2;

	private ShipSpawner() {}

	/** Half width of the hull at position u along the ship (0 = stern). */
	private static int halfWidth(int u) {
		if( u == 0 || u == LENGTH - 2 ) return 1;
		if( u == LENGTH - 1 ) return 0;
		return 2;
	}

	public static void spawn(Player player) {
		BlockFace fwd = player.getFacing();
		if( fwd != BlockFace.NORTH && fwd != BlockFace.SOUTH && fwd != BlockFace.EAST && fwd != BlockFace.WEST ) {
			player.sendMessage("§cLook horizontally toward open water.");
			return;
		}
		World world = player.getWorld();
		int fx = fwd.getModX(), fz = fwd.getModZ();
		int rx = -fz, rz = fx; // to the right of forward

		Block feet = player.getLocation().getBlock();
		int ox = feet.getX() + fx * 3, oz = feet.getZ() + fz * 3; // stern, 3 blocks ahead

		// water surface under the middle of the ship
		int cx = ox + fx * MAST_U, cz = oz + fz * MAST_U;
		int surface = Integer.MIN_VALUE;
		for(int y = feet.getY() + 4; y >= feet.getY() - 12; y--) {
			if( world.getBlockAt(cx, y, cz).getType() == Material.WATER ) {
				surface = y;
				break;
			}
		}
		if( surface == Integer.MIN_VALUE ) {
			player.sendMessage("§cNo water in front of you. Stand at the edge of open water and look out over it.");
			return;
		}

		// footprint and space check
		List<int[]> columns = new ArrayList<>();
		for(int u = 0; u < LENGTH; u++) {
			int hw = halfWidth(u);
			for(int v = -hw; v <= hw; v++)
				columns.add(new int[]{ u, v, ox + fx * u + rx * v, oz + fz * u + rz * v });
		}
		for(int[] c : columns) {
			for(int y = surface - 2; y <= surface; y++) {
				if( world.getBlockAt(c[2], y, c[3]).getType() != Material.WATER ) {
					player.sendMessage("§cNeeds open water at least 3 deep for a 13 x 5 ship in front of you.");
					return;
				}
			}
			for(int y = surface + 1; y <= surface + 9; y++) {
				Block b = world.getBlockAt(c[2], y, c[3]);
				if( !b.isEmpty() && !b.isReplaceable() ) {
					player.sendMessage("§cSomething is in the way above the water in front of you.");
					return;
				}
			}
		}

		Set<Long> footprint = new HashSet<>();
		for(int[] c : columns)
			footprint.add(key(c[0], c[1]));

		for(int[] c : columns) {
			int u = c[0], v = c[1], x = c[2], z = c[3];
			int hw = halfWidth(u);
			// keel, one below the surface, inside the hull
			if( hw >= 1 && Math.abs(v) <= hw - 1 )
				world.getBlockAt(x, surface - 1, z).setType(Material.SPRUCE_PLANKS);
			// hull at the waterline, deck above it
			world.getBlockAt(x, surface, z).setType(Material.SPRUCE_PLANKS);
			world.getBlockAt(x, surface + 1, z).setType(Material.OAK_PLANKS);
			// railing all the way round the edge
			boolean edge = !footprint.contains(key(u + 1, v)) || !footprint.contains(key(u - 1, v))
				|| !footprint.contains(key(u, v + 1)) || !footprint.contains(key(u, v - 1));
			if( edge )
				world.getBlockAt(x, surface + 2, z).setType(Material.OAK_FENCE);
		}

		// mast and sail
		int mx = ox + fx * MAST_U, mz = oz + fz * MAST_U;
		for(int y = surface + 2; y <= surface + 8; y++)
			world.getBlockAt(mx, y, mz).setType(Material.SPRUCE_LOG);
		for(int v = -2; v <= 2; v++) {
			int sx = ox + fx * SAIL_U + rx * v, sz = oz + fz * SAIL_U + rz * v;
			for(int y = surface + 4; y <= surface + 7; y++)
				world.getBlockAt(sx, y, sz).setType(y == surface + 7 ? Material.RED_WOOL : Material.WHITE_WOOL);
		}

		// passenger seats near the bow, facing forward
		for(int v : new int[]{ -1, 1 }) {
			Block seat = world.getBlockAt(ox + fx * 9 + rx * v, surface + 2, oz + fz * 9 + rz * v);
			CustomBlocks.place(seat, CustomBlocks.Kind.SEAT, fwd.getOppositeFace());
		}

		// helm: pilot stands at the stern, console in front of them
		Block deck = world.getBlockAt(ox + fx * HELM_U, surface + 1, oz + fz * HELM_U);
		Block pilotSpot = deck.getRelative(BlockFace.UP);
		Block console = pilotSpot.getRelative(fwd);
		Ship ship = new Ship(fwd, deck.getLocation());
		HelmListener.shipById.put(ship.getUniqueIdStr(), ship);
		CustomBlocks.place(console, CustomBlocks.Kind.HELM, fwd);
		CustomBlocks.spawnPilotSeat(pilotSpot, fwd);

		Location at = pilotSpot.getLocation().add(0.5, 0, 0.5);
		world.playSound(at, Sound.BLOCK_WOOD_PLACE, 1f, 0.6f);
		player.sendMessage("§aShip spawned. Right-click the helm at the stern to set sail.");
	}

	private static long key(int u, int v) {
		return ((long) u << 32) ^ (v & 0xffffffffL);
	}
}
