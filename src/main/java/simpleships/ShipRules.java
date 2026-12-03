package simpleships;
/*
 * SimpleShips
 * Copyright (c) 2026, Jere McDevitt
 *
 * Licensed under the MIT License.
 * See LICENSE file in the project root for full license information.
 */

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Waterlogged;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.permissions.PermissionAttachmentInfo;
import org.joml.Vector3i;

/**
 * Checks that a set of blocks is actually a ship before it may sail:
 * mostly wooden hull, sitting down in the water, with a raised edge,
 * longer than wide, and with a mast and enough sail to move its weight.
 * Also works out the sail speed factor and per-permission size limits.
 *
 * Everything is tunable under "ship-rules" in config.yml.
 */
public final class ShipRules {
	public static final String BYPASS_PERMISSION = "simpleships.bypass-rules";
	public static final String SIZE_TIER_PERMISSION = "simpleships.size.";

	static boolean enabled = true;
	static Set<Material> hullBlocks = EnumSet.noneOf(Material.class);
	static Set<Material> mastBlocks = EnumSet.noneOf(Material.class);
	static Set<Material> sailBlocks = EnumSet.noneOf(Material.class);
	static int minHullPercent = 60;
	static int minBottomHullPercent = 80;
	static int minBottomInWaterPercent = 60;
	static int minSubmergedPercent = 10;
	static int minRimPercent = 70;
	static double minLengthToWidth = 1.3;
	static int minMastHeight = 4;
	static int minMasts = 1;
	static int minSailBlocks = 6;
	static int blocksPerSail = 12;
	static int minSpeedPercent = 20;
	static boolean requireBell = false;
	static final Map<String, int[]> sizeTiers = new HashMap<>();

	private ShipRules() {}

	public record Result(boolean ok, List<String> problems, float speedFactor, String summary) {}

	// ------------------------------------------------------------------
	// Config
	// ------------------------------------------------------------------

	static void load(FileConfiguration cfg) {
		ConfigurationSection r = cfg.getConfigurationSection("ship-rules");
		if( r == null )
			r = cfg.createSection("ship-rules"); // all defaults
		enabled = r.getBoolean("enabled", true);
		hullBlocks = materials(r.getStringList("hull-blocks"),
			List.of("#PLANKS", "#LOGS", "#WOODEN_STAIRS", "#WOODEN_SLABS", "#WOODEN_FENCES",
							"#FENCE_GATES", "#WOODEN_TRAPDOORS", "#BAMBOO_BLOCKS"));
		hullBlocks.add(CustomBlocks.HELM_BLOCK);
		mastBlocks = materials(r.getStringList("mast-blocks"), List.of("#LOGS", "#WOODEN_FENCES"));
		sailBlocks = materials(r.getStringList("sail-blocks"), List.of("#WOOL", "#WOOL_CARPETS", "#BANNERS"));
		minHullPercent = r.getInt("min-hull-percent", 60);
		minBottomHullPercent = r.getInt("min-bottom-hull-percent", 80);
		minBottomInWaterPercent = r.getInt("min-bottom-in-water-percent", 60);
		minSubmergedPercent = r.getInt("min-submerged-percent", 10);
		minRimPercent = r.getInt("min-rim-percent", 70);
		minLengthToWidth = r.getDouble("min-length-to-width", 1.3);
		minMastHeight = r.getInt("min-mast-height", 4);
		minMasts = r.getInt("min-masts", 1);
		minSailBlocks = r.getInt("min-sail-blocks", 6);
		blocksPerSail = r.getInt("blocks-per-sail", 12);
		minSpeedPercent = r.getInt("min-speed-percent", 20);
		requireBell = r.getBoolean("require-bell", false);

		sizeTiers.clear();
		ConfigurationSection tiers = cfg.getConfigurationSection("size-tiers");
		if( tiers != null ) {
			for(String name : tiers.getKeys(false)) {
				ConfigurationSection t = tiers.getConfigurationSection(name);
				if( t == null )
					continue;
				sizeTiers.put(name.toLowerCase(Locale.ROOT), new int[]{
						t.getInt("max-ship-blocks", -1), t.getInt("max-ship-x-width", -1),
						t.getInt("max-ship-z-width", -1), t.getInt("max-ship-height", -1)});
			}
		}
	}

	static Set<Material> materials(List<String> names, List<String> defaults) {
		Set<Material> out = EnumSet.noneOf(Material.class);
		for(String name : (names == null || names.isEmpty()) ? defaults : names) {
			if( name.startsWith("#") ) {
				for(Material m : tagMaterials(name.substring(1)))
					if( m.isBlock() && !m.isAir() )
						out.add(m);
			} else {
				Material m = Material.matchMaterial(name);
				if( m != null )
					out.add(m);
				else
					SimpleShipsPlugin.LOG(1, "ship-rules: unknown block %s", name);
			}
		}
		return out;
	}

	@SuppressWarnings("unchecked")
	static Set<Material> tagMaterials(String name) {
		try {
			Field f = Tag.class.getField(name.toUpperCase(Locale.ROOT));
			Object tag = f.get(null);
			if( tag instanceof Tag<?> t )
				return ((Tag<Material>) t).getValues();
		} catch(ReflectiveOperationException ignored) {
		}
		Tag<Material> tag = Bukkit.getTag(Tag.REGISTRY_BLOCKS, NamespacedKey.minecraft(name.toLowerCase(Locale.ROOT)), Material.class);
		if( tag != null )
			return tag.getValues();
		SimpleShipsPlugin.LOG(1, "ship-rules: unknown tag #%s", name);
		return Set.of();
	}

	// ------------------------------------------------------------------
	// Size tiers
	// ------------------------------------------------------------------

	/** Size limits for this pilot: the biggest size tier they have permission for, else ship-size. */
	static Configuration sizeLimitsFor(Player pilot) {
		Configuration base = SimpleShipsPlugin.configuration;
		Configuration out = new Configuration();
		out.maxBlocks = base.maxBlocks;
		out.maxXWidth = base.maxXWidth;
		out.maxZWidth = base.maxZWidth;
		out.maxHeight = base.maxHeight;
		if( pilot == null )
			return out;

		int[] best = null;
		for(Map.Entry<String, int[]> e : sizeTiers.entrySet()) {
			if( !pilot.hasPermission(SIZE_TIER_PERMISSION + e.getKey()) )
				continue;
			if( best == null || bigger(e.getValue()[0], best[0]) )
				best = e.getValue();
		}
		if( best != null ) {
			out.maxBlocks = best[0];
			out.maxXWidth = best[1];
			out.maxZWidth = best[2];
			out.maxHeight = best[3];
		}
		return out;
	}

	private static boolean bigger(int a, int b) {
		if( a == -1 ) return b != -1;
		if( b == -1 ) return false;
		return a > b;
	}

	/** Highest N from simpleships.ships.N permissions, or -2 if none. -1 = unlimited. */
	static int shipCapFromPermissions(Player player) {
		int best = -2;
		for(PermissionAttachmentInfo p : player.getEffectivePermissions()) {
			if( !p.getValue() )
				continue;
			String perm = p.getPermission();
			if( !perm.startsWith("simpleships.ships.") )
				continue;
			String n = perm.substring("simpleships.ships.".length());
			if( n.equals("unlimited") || n.equals("*") )
				return -1;
			try {
				best = Math.max(best, Integer.parseInt(n));
			} catch(NumberFormatException ignored) {
			}
		}
		return best;
	}

	// ------------------------------------------------------------------
	// The checks
	// ------------------------------------------------------------------

	static Result check(World world, Set<Vector3i> blocks, Player pilot) {
		List<String> problems = new ArrayList<>();
		int total = blocks.size();
		if( total == 0 )
			return new Result(false, List.of("No ship blocks found"), 0f, "");

		int hull = 0, sails = 0;
		boolean hasBell = false;
		Map<Long, int[]> columns = new HashMap<>(); // (x,z) -> {minY, maxY}
		int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;

		for(Vector3i v : blocks) {
			Material m = world.getBlockAt(v.x, v.y, v.z).getType();
			if( hullBlocks.contains(m) ) hull++;
			if( sailBlocks.contains(m) ) sails++;
			if( m == Material.BELL ) hasBell = true;
			long key = key(v.x, v.z);
			int[] c = columns.get(key);
			if( c == null )
				columns.put(key, new int[]{ v.y, v.y });
			else {
				c[0] = Math.min(c[0], v.y);
				c[1] = Math.max(c[1], v.y);
			}
			minX = Math.min(minX, v.x); maxX = Math.max(maxX, v.x);
			minZ = Math.min(minZ, v.z); maxZ = Math.max(maxZ, v.z);
		}

		// speed always gets worked out, even for bypass players
		float speed = Math.min(1f, (float) sails * blocksPerSail / total);
		if( minSailBlocks <= 0 && sails == 0 )
			speed = 1f;

		boolean bypass = !enabled || (pilot != null && pilot.hasPermission(BYPASS_PERMISSION));
		String summary = String.format("%d blocks, %d%% hull, %d sail, speed %d%%",
																	 total, pct(hull, total), sails, Math.round(speed * 100));
		if( bypass )
			return new Result(true, problems, 1f, summary + " (rules bypassed)");

		// 2. hull material
		if( pct(hull, total) < minHullPercent )
			problems.add(String.format("Hull too thin: %d%% of the ship is hull blocks (planks, logs, wooden stairs/slabs/fences), needs %d%%.",
																 pct(hull, total), minHullPercent));

		// 3 + 4. bottom layer: wooden, and with water under it
		int bottomHull = 0, bottomWet = 0;
		for(Map.Entry<Long, int[]> e : columns.entrySet()) {
			int x = keyX(e.getKey()), z = keyZ(e.getKey()), y = e.getValue()[0];
			if( hullBlocks.contains(world.getBlockAt(x, y, z).getType()) ) bottomHull++;
			if( isWater(world.getBlockAt(x, y - 1, z)) ) bottomWet++;
		}
		int cols = columns.size();
		if( pct(bottomHull, cols) < minBottomHullPercent )
			problems.add(String.format("The bottom of the ship must be wooden hull: %d%% is, needs %d%%.",
																 pct(bottomHull, cols), minBottomHullPercent));
		if( pct(bottomWet, cols) < minBottomInWaterPercent )
			problems.add(String.format("The ship isn't sitting in the water: only %d%% of its bottom has water under it, needs %d%%.",
																 pct(bottomWet, cols), minBottomInWaterPercent));

		// 3. displacement: part of the ship must be below the waterline
		int waterline = waterline(world, blocks, columns);
		if( waterline == Integer.MIN_VALUE ) {
			problems.add("The ship isn't in water.");
		} else {
			int submerged = 0;
			for(Vector3i v : blocks)
				if( v.y < waterline ) submerged++;
			if( pct(submerged, total) < minSubmergedPercent )
				problems.add(String.format("The ship rides too high to float: %d%% of it is below the waterline, needs %d%%. Build the hull down into the water.",
																	 pct(submerged, total), minSubmergedPercent));
		}

		// 4. raised edge around the deck
		if( minRimPercent > 0 ) {
			List<Long> perimeter = new ArrayList<>();
			Map<Integer, Integer> deckTops = new HashMap<>();
			for(Map.Entry<Long, int[]> e : columns.entrySet()) {
				int x = keyX(e.getKey()), z = keyZ(e.getKey());
				boolean edge = !columns.containsKey(key(x + 1, z)) || !columns.containsKey(key(x - 1, z))
					|| !columns.containsKey(key(x, z + 1)) || !columns.containsKey(key(x, z - 1));
				if( edge )
					perimeter.add(e.getKey());
				else
					deckTops.merge(e.getValue()[1], 1, Integer::sum);
			}
			if( deckTops.isEmpty() ) {
				problems.add("The ship has no deck: it's only one block wide.");
			} else {
				int deck = deckTops.entrySet().stream().max(Map.Entry.comparingByValue()).get().getKey();
				int raised = 0;
				for(long k : perimeter)
					if( columns.get(k)[1] >= deck + 1 ) raised++;
				if( pct(raised, perimeter.size()) < minRimPercent )
					problems.add(String.format("No raised edge: only %d%% of the ship's outer edge rises above the deck, needs %d%%. Add railings or a gunwale.",
																		 pct(raised, perimeter.size()), minRimPercent));
			}
		}

		// 4. boat shaped
		if( minLengthToWidth > 0 ) {
			int a = maxX - minX + 1, b = maxZ - minZ + 1;
			double ratio = (double) Math.max(a, b) / Math.min(a, b);
			if( ratio + 1e-9 < minLengthToWidth )
				problems.add(String.format("The ship is too square: %d x %d (%.1f long for every 1 wide), needs %.1f.",
																	 Math.max(a, b), Math.min(a, b), ratio, minLengthToWidth));
		}

		// 5. masts
		if( minMasts > 0 ) {
			int masts = 0;
			for(Map.Entry<Long, int[]> e : columns.entrySet()) {
				int x = keyX(e.getKey()), z = keyZ(e.getKey());
				int run = 0, best = 0;
				for(int y = e.getValue()[0]; y <= e.getValue()[1]; y++) {
					boolean mast = blocks.contains(new Vector3i(x, y, z)) && mastBlocks.contains(world.getBlockAt(x, y, z).getType());
					run = mast ? run + 1 : 0;
					best = Math.max(best, run);
				}
				if( best >= minMastHeight ) masts++;
			}
			if( masts < minMasts )
				problems.add(String.format("No mast: needs %d upright column%s of at least %d logs or fences.",
																	 minMasts, minMasts == 1 ? "" : "s", minMastHeight));
		}

		// 5. sails and speed
		if( sails < minSailBlocks )
			problems.add(String.format("Not enough sail: %d sail blocks (wool, carpet, banners), needs %d.", sails, minSailBlocks));
		else if( speed * 100 < minSpeedPercent )
			problems.add(String.format("Too heavy for its sails: %d blocks, but %d sail blocks only move %d. Add sail or make the ship lighter.",
																 total, sails, sails * blocksPerSail));

		if( requireBell && !hasBell )
			problems.add("The ship needs a ship's bell.");

		return new Result(problems.isEmpty(), problems, speed, summary);
	}

	/** Water surface around the ship: one above the highest water block next to or under it. */
	private static int waterline(World world, Set<Vector3i> blocks, Map<Long, int[]> columns) {
		int top = Integer.MIN_VALUE;
		int[][] sides = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
		for(Vector3i v : blocks) {
			for(int[] s : sides) {
				int x = v.x + s[0], z = v.z + s[1];
				if( blocks.contains(new Vector3i(x, v.y, z)) )
					continue;
				if( v.y >= top && isWater(world.getBlockAt(x, v.y, z)) )
					top = v.y;
			}
		}
		for(Map.Entry<Long, int[]> e : columns.entrySet()) {
			int y = e.getValue()[0] - 1;
			if( y >= top && isWater(world.getBlockAt(keyX(e.getKey()), y, keyZ(e.getKey()))) )
				top = y;
		}
		return top == Integer.MIN_VALUE ? top : top + 1;
	}

	static boolean isWater(Block block) {
		Material m = block.getType();
		if( m == Material.WATER || m == Material.BUBBLE_COLUMN || m == Material.KELP || m == Material.KELP_PLANT
				|| m == Material.SEAGRASS || m == Material.TALL_SEAGRASS )
			return true;
		BlockData data = block.getBlockData();
		return data instanceof Waterlogged w && w.isWaterlogged();
	}

	private static int pct(int part, int whole) {
		return whole == 0 ? 0 : (int) Math.floor(part * 100.0 / whole);
	}

	private static long key(int x, int z) {
		return ((long) x << 32) ^ (z & 0xffffffffL);
	}

	private static int keyX(long key) {
		return (int) (key >> 32);
	}

	private static int keyZ(long key) {
		return (int) key;
	}
}
