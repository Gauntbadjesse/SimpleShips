package simpleships;

import java.util.Collection;
import java.util.logging.Level;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.block.Container;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

/** Asks the NewLifeTeams plugin, when it is installed, whether a player may move a team's locked chests. */
final class TeamLocks {
	private TeamLocks() {}

	static boolean canMoveAll(Player pilot, Collection<Location> blocks) {
		Plugin teams = Bukkit.getPluginManager().getPlugin("NewLifeTeams");
		if( teams == null || !teams.isEnabled() )
			return true;
		try {
			// by reflection, so SimpleShips builds and runs without NewLifeTeams
			var canMove = teams.getClass().getMethod("canMoveBlock", Player.class, Block.class);
			for(Location l : blocks) {
				Block block = l.getBlock();
				if( block.getState(false) instanceof Container && !(boolean)canMove.invoke(teams, pilot, block) )
					return false;
			}
			return true;
		} catch(ReflectiveOperationException e) {
			teams.getLogger().log(Level.WARNING, "SimpleShips could not check team chest locks, so the ship stays put", e);
			return false;
		}
	}
}
