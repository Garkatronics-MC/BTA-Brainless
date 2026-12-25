package deus.brainless.smartObjects;

import deus.brainless.goap.GoapAction;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Finds the {@link Interactable} things near a point and collects their actions.
 * World lookup is supplied by a {@link SmartObjectScanner} adapter; this module
 * only merges the scanner's block and entity sources and de-duplicates actions.
 */
public final class SmartObjects {
	private SmartObjects() {}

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
