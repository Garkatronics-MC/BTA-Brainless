package deus.brainless.limbic;


import deus.brainless.drive.Drive;

import java.util.*;
import java.util.function.Consumer;

/** Reusable structure (nodes, connections, layers); holds no values. {@link Psyche} executes it. */
public class Temperament {
	private final List<Layer> layers;
	private final Map<String, Sensor> nodes;
	private int nextIndex;
	private final InputBuilder inputBuilder = new InputBuilder(this);

	private Temperament(Map<String, Sensor> nodes, List<Layer> layers, int nextIndex) {
		this.nodes = nodes;
		this.layers = layers;
		this.nextIndex = nextIndex;
	}

	public Temperament() {
		this(new LinkedHashMap<>(), new ArrayList<>(), 0);
	}

	public void layerFirst(String name, Consumer<Layer> config) {
		Layer layer = new Layer(name, this);
		config.accept(layer);
		layers.add(0, layer);
	}

	public Temperament extend() {
		Temperament copy = new Temperament();
		nodes.forEach((name, sensor) -> copy.nodes.put(name, sensor.copy()));
		copy.nextIndex = nextIndex;
		layers.forEach(layer -> copy.layers.add(layer.copyFor(copy, copy.nodes)));
		return copy;
	}

	public MixBuilder edit(String name) {
		return new MixBuilder(getNode(name), this);
	}

	/** Mixes must be declared inside a layer; use {@link Layer#mix(String)}. */
	public MixBuilder mix(String name) {
		throw new IllegalStateException("Mix '" + name + "' must be declared inside a layer");
	}

	public void layer(String name, Consumer<Layer> config) {
		Layer layer = new Layer(name, this);
		config.accept(layer);
		layers.add(layer);
	}

	public void inputs(Consumer<InputBuilder> config) {
		config.accept(inputBuilder);
	}

	Sensor createNode(String name, boolean isInput) {
		if (nodes.containsKey(name)) throw new IllegalArgumentException("Node already exists: " + name);
		Sensor sensor = isInput ? Sensor.input(nextIndex) : Sensor.index(nextIndex);
		nextIndex++;
		nodes.put(name, sensor);
		return sensor;
	}

	// (package-private)

	List<List<String>> layerSensors() {
		List<List<String>> result = new ArrayList<>(layers.size());
		for (Layer layer : layers) {
			result.add(List.copyOf(layer.nodes().keySet()));
		}
		return result;
	}

	public CompiledTemperament compile() {
		return CompiledTemperament.compile(this);
	}

	Urges newState() {
		return compile().newState();
	}

	List<DriveBinding> driveBindings() {
		return compile().driveBindings();
	}

	public int size() {
		return nextIndex;
	}

	public Sensor getNode(String name) {
		Sensor sensor = nodes.get(name);
		if (sensor == null) throw new IllegalArgumentException("Node not found: " + name);
		return sensor;
	}

	public Map<String, Sensor> getNodes() {
		return Collections.unmodifiableMap(nodes);
	}

	public Set<Drive> declaredDrives() {
		return compile().declaredDrives();
	}
}
