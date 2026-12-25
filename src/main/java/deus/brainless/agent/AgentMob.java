package deus.brainless.agent;

import deus.brainless.agent.Agent.Plan;
import deus.brainless.agent.Agent.TickResult;
import deus.brainless.body.MobBody;
import deus.brainless.goap.GoapAction;
import deus.brainless.goap.GoapState;
import deus.brainless.pathfinding.DefaultWalkValidator;
import deus.brainless.pathfinding.MobNavigator;
import deus.brainless.smartObjects.SmartObjects;
import net.minecraft.core.entity.Entity;
import net.minecraft.core.world.World;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Optional;
import java.util.Random;

/**
 * A BTA mob driven by a Brainless {@link Agent}. Extend, supply an agent via
 * {@link #createAgent()}, and override {@link #acquireTarget()} / {@link #strike}.
 * Does not call {@code super.updateAI()} — the brain owns all behaviour.
 */
public abstract class AgentMob extends net.minecraft.core.entity.Mob implements MobBody {

	private Agent agent;
	private MobNavigator navigator;
	private Logger logger;
	private Entity target;

	protected AgentMob(World world) {
		super(world);
	}

	/** The brain for this mob; created lazily on first use. */
	protected abstract Agent createAgent();

	/** Logger used for navigation and plan output; override to route it elsewhere. */
	protected Logger logger() {
		if (logger == null) logger = LoggerFactory.getLogger("brainless");
		return logger;
	}

	/** Builds this mob's navigator; override to tune or replace navigation. */
	protected MobNavigator createNavigator() {
		Logger log = logger();
		return new MobNavigator(this, log, () -> List.of(new DefaultWalkValidator(this.world, log)));
	}

	/** This mob's navigator, created on first use through {@link #createNavigator()}. */
	protected MobNavigator navigator() {
		if (navigator == null) navigator = createNavigator();
		return navigator;
	}

	protected Entity acquireTarget() {
		return null;
	}

	protected void strike(Entity target, float distance) {}

	// ------------------------------------------------------------------ the loop

	@Override
	public void tick() {
		if (world != null && !noAI) {
			// The brain runs before super.tick(), so its movement intent is applied by
			// the mob's own movement update on this same tick.
			this.entityAge++;

			Agent brain = agent();
			Entity acquired = acquireTarget();
			if (acquired != null) setTarget(acquired);
			sense(brain);
			TickResult result = brain.tick(worldState());
			onPlan(result.activatedPlan());
			moveAsInstructed();
		}
		super.tick();
	}

	@Override
	protected void updateAI() {
		// The brain owns all behaviour; AgentMob.tick() runs it before super.tick().
	}

	// ---------------------------------------------------------------- the hooks

	protected void sense(Agent agent) {
		agent.sense("health", healthFraction());
		agent.sense("targetDist", targetDistance());
	}

	protected GoapState worldState() {
		GoapState state = new GoapState();
		state.range("targetDist", 0f, 1f);
		state.set("targetDist", targetDistance());
		state.set("health", healthFraction());
		return state;
	}

	protected void onPlan(Optional<Plan> plan) {
		if (plan.isEmpty()) return;
		logger().debug("[brainless] {} decided drive={} actions={}",
			getClass().getSimpleName(),
			plan.get().drive().id(),
			plan.get().actions().stream().map(GoapAction::id).toList());
	}

	// ---------------------------------------------------------------- movement

	private void moveAsInstructed() {
		MobNavigator.Intent intent = navigator().think();
		this.yRot = intent.yRot();
		this.moveForward = this.moveSpeed * intent.forward();
		this.isJumping = intent.jumping();

		if (intent.jumping() && this.onGround) jump();
	}

	@Override
	public void navigateTo(double targetX, double targetY, double targetZ) {
		navigator().setTarget(targetX, targetY, targetZ);
	}

	@Override
	public void navigateTo(double targetX, double targetZ) {
		navigator().setTarget(targetX, this.y, targetZ);
	}

	@Override
	public void stopMoving() {
		navigator().clearTarget();
	}

	@Override
	public Target target() {
		Entity current = getTarget();
		if (current == null) return null;
		return toTarget(current);
	}

	private static Target toTarget(Entity entity) {
		return new Target(entity.x, entity.y, entity.z, entity.isAlive(),
			entity.getClass().getSimpleName(), entity);
	}

	@Override
	public double posX() { return this.x; }
	@Override
	public double posY() { return this.y; }
	@Override
	public double posZ() { return this.z; }
	@Override
	public float yaw() { return this.yRot; }
	@Override
	public boolean isOnGround() { return this.onGround; }

	@Override
	public void face(Target target) {
		if (target == null) return;
		double dx = target.x() - this.x;
		double dz = target.z() - this.z;
		this.yRot = (float) Math.toDegrees(Math.atan2(dz, dx)) - 90f;
	}

	public void face(Entity target) {
		if (target == null) return;
		face(toTarget(target));
	}

	@Override
	public void attack(Target target, float distance) {
		if (target == null) return;
		if (target.handle() instanceof Entity entity) strike(entity, distance);
	}

	public void attack(Entity target, float distance) {
		strike(target, distance);
	}

	// ------------------------------------------------------------------- state

	public Entity getTarget() {
		return target;
	}

	public void setTarget(Entity target) {
		this.target = target;
	}

	public void setAgent(Agent agent) {
		this.agent = agent;
	}

	public Agent agent() {
		Agent a = this.agent;
		if (a == null) {
			a = createAgent();
			a.addActionSource(world -> nearbySmartObjectActions());
			this.agent = a;
		}
		return a;
	}

	@Override
	public Random random() {
		return this.random;
	}

	protected float healthFraction() {
		int max = getMaxHealth();
		return max <= 0 ? 1f : getHealth() / (float) max;
	}

	protected float targetDistance() {
		Entity current = getTarget();
		if (current == null || !current.isAlive()) return 1f;
		return (float) Math.min(1.0, current.distanceTo(this) / 16.0);
	}

	/** SmartObject actions currently reachable from this mob; override the radius to tune discovery. */
	public List<GoapAction> nearbySmartObjectActions() {
		return SmartObjects.actionsNear(this.world, this.x, this.y, this.z, smartObjectRadius());
	}

	protected double smartObjectRadius() {
		return 4.0;
	}
}
