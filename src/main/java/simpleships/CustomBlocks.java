package simpleships;
/*
 * SimpleShips
 * Copyright (c) 2026, Jere McDevitt
 *
 * Licensed under the MIT License.
 * See LICENSE file in the project root for full license information.
 */

import org.bukkit.Bukkit;
import org.bukkit.Instrument;
import org.bukkit.Material;
import org.bukkit.Note;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.NoteBlock;

/**
 * The helm and passenger seat are real blocks: note blocks in a state
 * vanilla never produces on its own (instrument=custom_head, powered=true,
 * note 0-7).  The resource pack draws those states as the helm wheel and
 * the seat, so they mine like wood, show cracks, and ride along with the
 * ship like any other block.
 *
 *   note 0-3 = helm facing N/E/S/W
 *   note 4-7 = seat facing N/E/S/W
 *
 * Keep in sync with tools/make_pack_json.py.
 */
public final class CustomBlocks {
	public enum Kind { HELM, SEAT }

	private static final BlockFace[] FACES = { BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST };

	private CustomBlocks() {}

	public static BlockData create(Kind kind, BlockFace facing) {
		NoteBlock data = (NoteBlock) Bukkit.createBlockData(Material.NOTE_BLOCK);
		data.setInstrument(Instrument.CUSTOM_HEAD);
		data.setPowered(true);
		data.setNote(new Note(base(kind) + faceIndex(facing)));
		return data;
	}

	/** @return the kind of custom block, or null for anything else */
	public static Kind kindOf(BlockData data) {
		if( !(data instanceof NoteBlock nb))
			return null;
		if( nb.getInstrument() != Instrument.CUSTOM_HEAD || !nb.isPowered())
			return null;
		int id = nb.getNote().getId();
		if( id >= 0 && id < 4 )
			return Kind.HELM;
		if( id >= 4 && id < 8 )
			return Kind.SEAT;
		return null;
	}

	public static Kind kindOf(Block block) {
		if( block.getType() != Material.NOTE_BLOCK )
			return null;
		return kindOf(block.getBlockData());
	}

	public static boolean isCustom(BlockData data) {
		return kindOf(data) != null;
	}

	public static boolean isCustom(Block block) {
		return kindOf(block) != null;
	}

	public static BlockFace facingOf(BlockData data) {
		NoteBlock nb = (NoteBlock) data;
		return FACES[nb.getNote().getId() % 4];
	}

	/** Returns a copy rotated the same way the ship turned. */
	public static BlockData rotate(BlockData data, float fromYaw, float toYaw) {
		Kind kind = kindOf(data);
		if( kind == null )
			return data;
		BlockFace face = UtilFuncs.getRotatedFace(facingOf(data), fromYaw, toYaw);
		return create(kind, face);
	}

	private static int base(Kind kind) {
		return kind == Kind.HELM ? 0 : 4;
	}

	private static int faceIndex(BlockFace face) {
		for(int i = 0; i < FACES.length; i++)
			if( FACES[i] == face )
				return i;
		return 0;
	}
}
