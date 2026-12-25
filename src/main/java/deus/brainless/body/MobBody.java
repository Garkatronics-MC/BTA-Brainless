package deus.brainless.body;

import java.util.Random;

/**
 * Narrow port between reusable behaviours/pathfinding and the concrete mob
 * implementation. Adapters (for example the Minecraft mob) implement this
 * interface; headless tests can provide a fake.
 */
public interface MobBody {

	/**
	 * Target view used by behaviours. {@code handle} optionally carries the
	 * adapter's concrete target so it can act on exactly the observed target.
	 */
	record Target(double x, double y, double z, boolean alive, String name, Object handle) {
		public Target(double x, double y, double z, boolean alive, String name) {
			this(x, y, z, alive, name, null);
		}
	}

	/** Current target, or {@code null} when there is none. */
	Target target();

	/** Current target when it is alive, otherwise {@code null}. */
	default Target liveTarget() {
		Target current = target();
		return current != null && current.alive() ? current : null;
	}

	double posX();
	double posY();
	double posZ();
	float yaw();
	boolean isOnGround();

	void navigateTo(double targetX, double targetY, double targetZ);

	default void navigateTo(double targetX, double targetZ) {
		navigateTo(targetX, posY(), targetZ);
	}

	void stopMoving();

	void face(Target target);

	void attack(Target target, float distance);

	Random random();

	default double distanceTo(Target target) {
		double dx = posX() - target.x();
		double dy = posY() - target.y();
		double dz = posZ() - target.z();
		return Math.sqrt(dx * dx + dy * dy + dz * dz);
	}
}
