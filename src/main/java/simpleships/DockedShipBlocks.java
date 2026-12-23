package simpleships;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import org.bukkit.Chunk;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

/**
 * Tags the real blocks of a docked (anchored) ship in the chunk's persistent data,
 * so other plugins can tell ship blocks apart from ordinary builds without depending
 * on SimpleShips. BridgeFalls reads this to leave hulls resting on water alone.
 *
 * Format (stable, read by other plugins): key {@code simpleships:docked_ship_blocks},
 * a sorted INTEGER_ARRAY of {@code (x & 15) | (z & 15) << 4 | (y + 2048) << 8}.
 */
public final class DockedShipBlocks implements Listener {

	public static final NamespacedKey KEY = new NamespacedKey(Constants.NAME_SPACE, "docked_ship_blocks");

	static int pack(Block b) {
		return (b.getX() & 15) | ((b.getZ() & 15) << 4) | ((b.getY() + 2048) << 8);
	}

	/** Tag these blocks as part of a docked ship. */
	public static void mark(Collection<Block> blocks) {
		update(blocks, true);
	}

	/** Remove the docked-ship tag from these blocks (ship set sail, block broken...). */
	public static void unmark(Collection<Block> blocks) {
		update(blocks, false);
	}

	public static boolean isMarked(Block b) {
		int[] arr = b.getChunk().getPersistentDataContainer().get(KEY, PersistentDataType.INTEGER_ARRAY);
		return arr != null && Arrays.binarySearch(arr, pack(b)) >= 0;
	}

	private static void update(Collection<Block> blocks, boolean add) {
		Map<Chunk, List<Block>> byChunk = new HashMap<>();
		for (Block b : blocks)
			byChunk.computeIfAbsent(b.getChunk(), c -> new ArrayList<>()).add(b);

		for (var e : byChunk.entrySet()) {
			PersistentDataContainer pdc = e.getKey().getPersistentDataContainer();
			int[] existing = pdc.get(KEY, PersistentDataType.INTEGER_ARRAY);
			if (!add && existing == null)
				continue;
			TreeSet<Integer> set = new TreeSet<>();
			if (existing != null)
				for (int v : existing) set.add(v);
			for (Block b : e.getValue()) {
				if (add) set.add(pack(b));
				else set.remove(pack(b));
			}
			if (set.isEmpty()) {
				pdc.remove(KEY);
			} else {
				int[] out = new int[set.size()];
				int i = 0;
				for (int v : set) out[i++] = v;
				pdc.set(KEY, PersistentDataType.INTEGER_ARRAY, out);
			}
		}
	}

	// A broken or exploded ship block is no longer part of the ship, so drop its tag;
	// otherwise a block later placed in that spot would inherit the exemption.

	@EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
	public void onBreak(BlockBreakEvent event) {
		if (isMarked(event.getBlock()))
			unmark(List.of(event.getBlock()));
	}

	@EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
	public void onBlockExplode(BlockExplodeEvent event) {
		unmark(event.blockList());
	}

	@EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
	public void onEntityExplode(EntityExplodeEvent event) {
		unmark(event.blockList());
	}
}
