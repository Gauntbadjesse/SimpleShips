package simpleships;
/*
 * SimpleShips
 * Copyright (c) 2026, Jere McDevitt
 *
 * Licensed under the MIT License.
 * See LICENSE file in the project root for full license information.
 */

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.EnumSet;
import java.util.Set;
import org.bukkit.entity.Player;

/**
 * Moves a player by a small offset relative to where their client has
 * them, without resetting their own movement.
 *
 * The Bukkit teleport API only does absolute teleports: the client is put
 * exactly where the server last saw it, throwing away whatever the player
 * walked since then, and the server ignores their movement until the
 * client confirms.  On a moving deck that feels like walking through mud.
 *
 * The vanilla protocol can also send a fully relative position update
 * ("move by dx, dz, turn by dyaw, keep velocity").  The client applies it
 * on top of its own movement and shifts its interpolation with it, so it
 * is seamless.  Paper has no API for it, so it is sent through the
 * (Mojang-mapped) server internals with reflection.  If anything there
 * does not match this server version, {@link #carry} returns false and
 * the caller falls back to a plain teleport.
 */
final class SmoothCarry {
	private static boolean tried;
	private static boolean ok;
	private static Method getHandle;
	private static Field connection;
	private static Method send;
	private static Constructor<?> vec3;
	private static Constructor<?> positionMoveRotation;
	private static Constructor<?> packet;
	private static Set<?> allRelative;
	private static Set<?> pushRelative;
	private static Object zero;

	private SmoothCarry() {}

	@SuppressWarnings({ "unchecked", "rawtypes" })
	private static synchronized boolean init(Player sample) {
		if( tried )
			return ok;
		tried = true;
		try {
			getHandle = sample.getClass().getMethod("getHandle");
			Object handle = getHandle.invoke(sample);
			connection = findField(handle.getClass(), "connection");
			Object conn = connection.get(handle);
			Class<?> packetType = Class.forName("net.minecraft.network.protocol.Packet");
			send = findMethod(conn.getClass(), "send", packetType);

			Class<?> vecType = Class.forName("net.minecraft.world.phys.Vec3");
			vec3 = vecType.getConstructor(double.class, double.class, double.class);
			Class<?> pmrType = Class.forName("net.minecraft.world.entity.PositionMoveRotation");
			positionMoveRotation = pmrType.getConstructor(vecType, vecType, float.class, float.class);
			Class relativeType = Class.forName("net.minecraft.world.entity.Relative");
			allRelative = EnumSet.allOf(relativeType);
			// everything relative except turning the momentum with the yaw change
			EnumSet push = EnumSet.allOf(relativeType);
			for(Object c : relativeType.getEnumConstants())
				if( ((Enum)c).name().equals("ROTATE_DELTA") )
					push.remove(c);
			pushRelative = push;
			Class<?> packetClass = Class.forName("net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket");
			packet = packetClass.getConstructor(int.class, pmrType, Set.class);
			zero = vec3.newInstance(0d, 0d, 0d);
			ok = true;
			SimpleShipsPlugin.LOG(0, "Smooth deck movement enabled");
		} catch( Throwable t ) {
			ok = false;
			java.util.logging.Logger.getLogger("SimpleShips").warning(
				"Smooth deck movement unavailable on this server version (" + t + "); using teleports instead");
		}
		return ok;
	}

	private static Field findField(Class<?> c, String name) throws NoSuchFieldException {
		for(Class<?> k = c; k != null; k = k.getSuperclass()) {
			try {
				Field f = k.getDeclaredField(name);
				f.setAccessible(true);
				return f;
			} catch( NoSuchFieldException ignored ) {
			}
		}
		throw new NoSuchFieldException(name);
	}

	private static Method findMethod(Class<?> c, String name, Class<?> param) throws NoSuchMethodException {
		for(Class<?> k = c; k != null; k = k.getSuperclass()) {
			for(Method m : k.getDeclaredMethods()) {
				if( m.getName().equals(name) && m.getParameterCount() == 1 && m.getParameterTypes()[0] == param ) {
					m.setAccessible(true);
					return m;
				}
			}
		}
		throw new NoSuchMethodException(name);
	}

	/**
	 * Add (dvx, dvz) to the player's own momentum and turn their view by
	 * dYaw, on their client, without moving them directly.  Their client
	 * then glides them along with its normal physics every frame, which is
	 * what makes riding a deck feel like walking on land.
	 * @return false if not supported here
	 */
	static boolean push(Player player, double dvx, double dvz, float dYaw) {
		if( !init(player) )
			return false;
		try {
			Object change = positionMoveRotation.newInstance(zero, vec3.newInstance(dvx, 0d, dvz), dYaw, 0f);
			Object pkt = packet.newInstance(-1, change, pushRelative);
			send.invoke(connection.get(getHandle.invoke(player)), pkt);
			return true;
		} catch( Throwable t ) {
			ok = false;
			java.util.logging.Logger.getLogger("SimpleShips").warning("Smooth deck movement failed (" + t + "); using teleports instead");
			return false;
		}
	}

	/**
	 * Shift the player by (dx, dy, dz) and turn them by dYaw on their own
	 * client, keeping their momentum.  @return false if not supported here
	 */
	static boolean carry(Player player, double dx, double dy, double dz, float dYaw) {
		if( !init(player) )
			return false;
		try {
			Object change = positionMoveRotation.newInstance(vec3.newInstance(dx, dy, dz), zero, dYaw, 0f);
			// id -1 never matches a pending server teleport, so the client's
			// confirmation of it is simply ignored
			Object pkt = packet.newInstance(-1, change, allRelative);
			send.invoke(connection.get(getHandle.invoke(player)), pkt);
			return true;
		} catch( Throwable t ) {
			ok = false;
			java.util.logging.Logger.getLogger("SimpleShips").warning("Smooth deck movement failed (" + t + "); using teleports instead");
			return false;
		}
	}
}
