package deus.brainless.agent;

import deus.brainless.smartObjects.Interactable;
import deus.brainless.smartObjects.SmartObjectScanner;
import net.minecraft.core.block.entity.TileEntity;
import net.minecraft.core.entity.Entity;
import net.minecraft.core.world.World;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Minecraft/BTA adapter for {@link SmartObjectScanner}: block entities
 * (furnaces, chests, workbenches…) and regular entities (mobs, dropped items…)
 * within a radius that implement {@link Interactable}.
 */
public class MinecraftSmartObjectScanner implements SmartObjectScanner {

	private final World world;

	public MinecraftSmartObjectScanner(World world) {
		this.world = Objects.requireNonNull(world, "world");
	}

	@Override
	public Iterable<Interactable> blocksNear(double x, double y, double z, double radius) {
		List<Interactable> found = new ArrayList<>();
		for (TileEntity tileEntity : world.getLoadedTileEntityList()) {
			if (tileEntity instanceof Interactable interactable && tileEntity.getDistanceFrom(x, y, z) <= radius)
				found.add(interactable);
		}
		return found;
	}

	@Override
	public Iterable<Interactable> entitiesNear(double x, double y, double z, double radius) {
		List<Interactable> found = new ArrayList<>();
		for (Entity entity : world.getEntitiesWithinRadius(Entity.class, x, y, z, radius)) {
			if (entity instanceof Interactable interactable) found.add(interactable);
		}
		return found;
	}
}
