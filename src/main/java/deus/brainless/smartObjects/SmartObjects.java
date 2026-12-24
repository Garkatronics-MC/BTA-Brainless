package deus.brainless.smartObjects;

import deus.brainless.goap.GoapAction;
import net.minecraft.core.block.entity.TileEntity;
import net.minecraft.core.entity.Entity;
import net.minecraft.core.world.World;
import net.minecraft.core.world.pos.TilePos;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Finds the {@link Interactable} things near a point — the smart objects an
 * agent can act on. Two sources are searched: block entities (furnaces, chests,
 * workbenches…) and regular entities (mobs, dropped items…).
 */
public final class SmartObjects {
	private SmartObjects() {}

	/** Every smart object within {@code radius} of the centre tile. */
	public static List<Interactable> find(World world, TilePos center, double radius) {
		return find(world, center.x, center.y, center.z, radius);
	}

	/** Every smart object within {@code radius} of the centre point. */
	public static List<Interactable> find(World world, double x, double y, double z, double radius) {
		return find(new SmartObjectScanner() {
			@Override
			public Iterable<Interactable> blocksNear(double sx, double sy, double sz, double r) {
				return findInBlocks(world, sx, sy, sz, r);
			}

			@Override
			public Iterable<Interactable> entitiesNear(double sx, double sy, double sz, double r) {
				return findAmongEntities(world, sx, sy, sz, r);
			}
		}, x, y, z, radius);
	}

	/** Every smart object reported by both sources of the scanner. */
	public static List<Interactable> find(SmartObjectScanner scanner, double x, double y, double z, double radius) {
		List<Interactable> found = new ArrayList<>();
		for (Interactable interactable : scanner.blocksNear(x, y, z, radius)) {
			if (interactable != null) found.add(interactable);
		}
		for (Interactable interactable : scanner.entitiesNear(x, y, z, radius)) {
			if (interactable != null) found.add(interactable);
		}
		return found;
	}

	/** Smart objects that live in blocks, within {@code radius} of the centre tile. */
	public static List<Interactable> findInBlocks(World world, TilePos center, double radius) {
		return findInBlocks(world, center.x, center.y, center.z, radius);
	}

	/** Smart objects that live in blocks, within {@code radius} of the centre point. */
	public static List<Interactable> findInBlocks(World world, double x, double y, double z, double radius) {
		List<Interactable> found = new ArrayList<>();
		for (TileEntity tileEntity : world.getLoadedTileEntityList()) {
			if (tileEntity instanceof Interactable interactable && tileEntity.getDistanceFrom(x, y, z) <= radius)
				found.add(interactable);
		}
		return found;
	}

	/** Smart objects that live as entities, within {@code radius} of the centre tile. */
	public static List<Interactable> findAmongEntities(World world, TilePos center, double radius) {
		return findAmongEntities(world, center.x, center.y, center.z, radius);
	}

	/** Smart objects that live as entities, within {@code radius} of the centre point. */
	public static List<Interactable> findAmongEntities(World world, double x, double y, double z, double radius) {
		List<Interactable> found = new ArrayList<>();
		for (Entity entity : world.getEntitiesWithinRadius(Entity.class, x, y, z, radius)) {
			if (entity instanceof Interactable interactable) found.add(interactable);
		}
		return found;
	}

	/** Available actions within {@code radius}. */
	public static List<GoapAction> actionsNear(World world, TilePos center, double radius) {
		return actionsNear(world, center.x, center.y, center.z, radius);
	}

	/** Available actions within {@code radius}. */
	public static List<GoapAction> actionsNear(World world, double x, double y, double z, double radius) {
		return actionsFrom(find(world, x, y, z, radius));
	}

	/** Available actions reported by both sources of the scanner. */
	public static List<GoapAction> actionsNear(SmartObjectScanner scanner, double x, double y, double z, double radius) {
		return actionsFrom(find(scanner, x, y, z, radius));
	}

	/**
	 * Collects actions from discovered smart objects in iteration order.
	 * Repeated references to the same action are collapsed; two different
	 * actions sharing an id are rejected as ambiguous.
	 */
	public static List<GoapAction> actionsFrom(Iterable<? extends Interactable> objects) {
		Map<String, GoapAction> unique = new LinkedHashMap<>();
		for (Interactable object : objects) {
			if (object == null) continue;
			for (GoapAction action : object.actions()) {
				if (action == null) continue;
				GoapAction existing = unique.get(action.id());
				if (existing == null) {
					unique.put(action.id(), action);
				} else if (existing != action) {
					throw new IllegalArgumentException("Duplicate SmartObject action id: " + action.id());
				}
			}
		}
		return List.copyOf(unique.values());
	}
}
