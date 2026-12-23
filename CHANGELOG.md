# Changelog

## 26.3-3.2

* With NewLifeTeams installed, a ship won't sail with a chest on board that another team has locked
* Chests and other containers keep data that plugins store in them (such as team locks) when the ship docks

## 26.3-3.1

* Smooth sailing is back: under way the ship glides; the moment she stops she drops anchor and is real blocks
  again, so you walk, build and use everything on board normally
* Players standing on deck when she sets sail hold on where they stand (shown seated) until she anchors;
  the pilot's Shift under way means all stop
* Push W (or S) at the helm to set sail; Space or Shift brings her to a stop and she anchors by herself
* Ramming something stops her, she anchors and the hull is holed for real: fill the holes with blocks before
  she floods and sinks. Top-heavy or lopsided ships also take on water. She can't sail until the holes are filled.
* Less chat: no 'Ship assembled' message; ongoing trouble only in the action bar

## 26.3-3.0

* Ships now sail as real blocks, one block at a time: every block keeps its hitbox, players walk on deck like
  land, and can place, break and use blocks while she sails. Blocks built on are carried along.
* Any heading, including diagonals (a staircase of steps); the hull turns in quarter turns past 45 degrees
* The hold stays dry while sailing and no holes are left in the water behind her
* Damage: missing hull blocks at or below the waterline (crash or broken by players) are holes that flood her -
  fill them with any block. Getting much more top-heavy or lopsided than at launch also floods her.
  Full of water she sinks to the bottom and stays there as a wreck.
* Fewer chat messages: ongoing trouble is shown in the action bar; chat only for crashes, sinking and new trouble
* New config: ship-damage.max-load-ratio, ship-damage.max-lean

## 26.3-2.7

* Walking on a sailing ship feels like land: the deck's motion is given to players as momentum that their own
  client glides them with every frame, instead of position nudges; players standing still are held on their spot
* No more holes in the water where a ship set sail: hull blocks at or below the waterline, and air trapped in
  the hull below it, are filled with water source blocks

## 26.3-2.6

* Smooth walking on a sailing ship: players are moved with the deck by a relative nudge that keeps their own
  walking and momentum (falls back to teleports if the server internals don't match)
* Deck barriers and carrying follow the hull as it is drawn, and correct for each player's ping

## 26.3-2.5

* Get up from the helm while under way: the ship keeps sailing at her gear; right-click the wheel to take it again
* Walk around on a sailing ship: invisible barriers follow the deck, and players on board are carried along
* Hull damage: ramming something at speed opens leaks; patch them with planks (right-click the spraying water)
  before she fills up, or she sinks and her wreck settles on the bottom
* Flooded ships ride lower and sail slower; patched ships are bailed dry over time
* A stopped, undamaged ship with nobody at the helm drops anchor (turns back into blocks) after 3 seconds
* Unattended ships stop when no player is within 96 blocks; sailing ships keep their chunks loaded
* Collisions are now checked when going astern too
* New config: walkable-decks, ship-damage section

## 26.3-2.4

* Fixed the pilot stuttering while sailing: the pilot now rides an invisible display entity that moves
  in step with the hull, instead of an armor stand that only updated every 3 ticks

## 26.3-2.3

* Throttle: tap W to go up a gear (Astern, Stop, Slow, Half, Full ahead), tap S to go down; Space is all stop
* Smoother sailing: the ship speeds up, slows down and turns gradually instead of jumping
* Light blocks on the ship only move when they cross into a new block (less lighting stutter)
* Boss bar removed; the action bar just shows the gear and speed

## 26.3-2.2

* New admin command `/spawnship` (op only, `simpleships.spawnship.use`): builds a ready-to-sail 13 x 5 ship with mast, sail, helm and two seats on the water in front of you

## 26.3-2.1

* New one-block 3D helm: base plate and pedestal with angled braces carrying the wheel on the pilot's side
* New 3D captain's chair for the pilot (no longer dark), removed together with the helm
* Breaking the helm now always finds its ship, whichever side of the pilot it is on
* Pilot HUD: boss bar with speed state, heading, sail rating and size, plus a controls hint while stopped

## 26.3-2.0

* Updated for Minecraft / Paper 26.3
* Ship rules: a ship must be mostly wooden hull, sit down in the water (bottom in water, part below the waterline), have a raised edge around the deck, be longer than it is wide, and have a mast and sails. Every failed rule is told to the pilot. All tunable under `ship-rules`; `simpleships.bypass-rules` skips them
* Speed now depends on sail compared to ship size
* Per-player ship limit (`max-ships-per-player`, permission `simpleships.ships.<n>` / `simpleships.ships.unlimited`)
* Size tiers by permission (`size-tiers`, permission `simpleships.size.<tier>`)
* Helm recipe now needs a compass, iron, a fence, planks and logs

## 26.2-1.9

* Fixed purple (missing) textures on the placed helm console and seat blocks
* Helm wheel is smaller and mounted on the pilot side of the console, so you can see over it while steering

## 26.2-1.8

* Placed helm and seat are now fully textured blocks; F3 and block-info mods (Jade) show "Ship Helm" and "Passenger Seat"
* The helm is a wheel console one block in front of the pilot's stool; the seat is a cushioned box with a backrest
* Built on survival-unobtainable vanilla blocks (petrified oak slab, infested chiseled stone bricks) that the resource pack renames and redraws
* Fixed seated players sitting too low
* Helms/seats placed with 1.6-1.7 (note blocks) are no longer recognised; break and re-place them

## 26.2-1.7

* Resource pack is now sent from a public GitHub link by default, so it downloads on hosted servers (fixes purple helm/seat textures)
* New `resource-pack.url` config option; set it to "" to use the built-in pack server instead

## 26.2-1.6

* The ship helm and passenger seat are now real blocks: they mine like wood (axes help), show break cracks and drop their item
* Right click the helm block to steer, right click a seat block to sit
* New helm wheel and seat models/textures, delivered by a built-in resource pack (see `resource-pack` in config.yml)
* Helm and seat items show their new models in the inventory
* Helms and display seats placed with older versions keep working

## 26.2-1.5

* Ship helm, passenger seat, entity pad and parrot perch recipes now show in the crafting recipe book (unlocked for every player on join)

## 26.2-1.4

* Moved speed settings into the config file for better tuning

## 26.2-1.3

* Cleaned up the assembly that was duplicating the entity pad identification

## 26.2-1.2

* Light blocks were not being moved correctly, updated MovingBlock to handle the rotation of the ship during movements.

## 26.2-1.1

* Moved allowed block details out of code into the config file.

## 26.2-1.0

* First release for working with Minecraft 26.2 servers

## 1.1.1

* Fixed issue where shift-right clicking to mount the helm resulted in unexpected behaviour

## 1.1.0

* Reworking PersistentData information used
* Reworked ship components to utilize a new CompositeDisplay manager which eliminates needs to rehydrate and should work consistently now after login/logout and server restarts

## 1.0.1

* Cleaned up extraneous debug messages

## 1.0
* Added permission checks to the available commands

## 0.9.11-beta

* Modified helm recipe to work with any wooden trapdoor and wooden fence post
* Modified seat recipe to work with any wooden stair and carpet
* Modified pad recipe to work with any wooden fence post
* Added a parrot perch

## 0.9.10-beta

### Enhancement

* Add support for moving a player's spawn point bed when it is on a moving vehicle

## 0.9.9-beta

### Fixed

* Shelves now properly show their contents when virtualized

## 0.9.8-beta

### Fixed

* Modifed inventory handling to detect InventoryHolder types and not Containers, this corrects inventory loss from Shelves and BookShelves and should work for all InventoryHolders

### Outstanding

* Shelves currently do not show their contents when materialized but they are restored when ship is restored.

## 0.9.7-beta

### Fixed

* Improved entity scanning logic to better preserve internal SimpleShips control entities while excluding managed ship display components.

### Improved

* Added support for transporting third-party decorative display entities attached to ships.
* Improved compatibility with decoration-style datapacks and plugins that use `Display` and `Interaction` entities.
* Decorative entities that are part of parent/child passenger hierarchies are now preserved correctly during ship movement and restoration.
* Decorations from datapacks such as *Decorations Plus* now move and restore correctly with ships.
* External display entities now temporarily inherit SimpleShips interpolation and teleport settings during movement for smoother visual motion, with original settings restored on disassembly.

### Compatibility

* Improved interoperability with datapacks/plugins that use composite entity structures for custom decorations.
* Prevented orphaned display entities caused by independent movement of passenger-linked decorative entities.


## 0.9.6-beta
Added enchanting tables and bookshelves to supported blocks.

## 0.9.5-beta
Corrected orientation issues with logs and blocks that are Orientable.

## 0.9.4-beta
Added checks for using death chest type plugins or data packs.  Assuming
the chest is placed at the location of the player's death, the re-assembly logic
now looks if there is a container at the location that the root block would be
placed and if that is the case, the root block is not restored and the container
is left untouched. 

## 0.9.3-beta
Implemented immediate restore of the ship on player death to
avoid ship loss.

## 0.9.2-beta
Updated the collision checks to ignore kelp and lily pads

## 0.9.1-beta

Initial public beta release.

### Features
- Sailing ships
- Passenger seats
- Entity pads
- Decorative support
- Item frame support
- Armor stand support
- Collision handling
- Ship persistence

### Notes
- Water-only ships currently supported
