package deus.brainless.smartObjects;

/** Narrow seam for a world that can locate nearby SmartObjects by source kind. */
public interface SmartObjectScanner {

	Iterable<Interactable> blocksNear(double x, double y, double z, double radius);

	Iterable<Interactable> entitiesNear(double x, double y, double z, double radius);
}
