package deus.brainless.goap;

import java.util.List;

/** Supplies extra GOAP actions available for a given world state, e.g. actions from nearby SmartObjects. */
@FunctionalInterface
public interface GoapActionSource {

	GoapActionSource NONE = world -> List.of();

	List<GoapAction> actions(GoapState world);
}
