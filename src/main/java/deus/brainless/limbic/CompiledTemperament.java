package deus.brainless.limbic;

import deus.brainless.drive.Drive;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Immutable result of {@link Temperament#compile()}: ordered sensor
 * evaluations, per-sensor initial values and drive bindings over plain value
 * indices. A compiled plan is independent from later edits to the temperament.
 */
public final class CompiledTemperament {

	private final List<List<Sensor>> layers;
	private final List<DriveBinding> bindings;
	private final double[] initialValues;
	private final Map<String, Integer> indexes;
	private final Map<String, Integer> inputs;

	private CompiledTemperament(List<List<Sensor>> layers, List<DriveBinding> bindings,
	                            double[] initialValues, Map<String, Integer> indexes,
	                            Map<String, Integer> inputs) {
		this.layers = layers.stream().map(List::copyOf).toList();
		this.bindings = List.copyOf(bindings);
		this.initialValues = initialValues;
		this.indexes = Collections.unmodifiableMap(indexes);
		this.inputs = Collections.unmodifiableMap(inputs);
	}

	static CompiledTemperament compile(Temperament template) {
		Map<String, Sensor> copies = new LinkedHashMap<>();
		template.getNodes().forEach((name, sensor) -> copies.put(name, sensor.copy()));

		List<List<Sensor>> compiledLayers = template.layerSensors().stream()
			.map(layer -> layer.stream().map(copies::get).toList())
			.toList();

		List<DriveBinding> compiledBindings = new ArrayList<>();
		copies.forEach((name, sensor) -> {
			for (Sensor.OutputAction out : sensor.outputs()) {
				compiledBindings.add(new DriveBinding(
					name, sensor.index(), out.min(), out.max(), out.maxInclusive(),
					out.drive(), sensor.cancellations()));
			}
		});

		double[] initial = new double[template.size()];
		Map<String, Integer> indexMap = new LinkedHashMap<>();
		Map<String, Integer> inputMap = new LinkedHashMap<>();
		copies.forEach((name, sensor) -> {
			initial[sensor.index()] = sensor.initialValue();
			indexMap.put(name, sensor.index());
			if (sensor.isInput()) inputMap.put(name, sensor.index());
		});
		return new CompiledTemperament(compiledLayers, compiledBindings, initial, indexMap, inputMap);
	}

	int size() { return initialValues.length; }

	Urges newState() {
		Urges urges = new Urges(size());
		for (int i = 0; i < initialValues.length; i++) urges.set(i, initialValues[i]);
		return urges;
	}

	void evaluate(Urges urges) {
		for (List<Sensor> layer : layers) {
			for (Sensor sensor : layer) sensor.compute(urges);
		}
	}

	int indexOf(String name) {
		Integer index = indexes.get(name);
		if (index == null) throw new IllegalArgumentException("Node not found: " + name);
		return index;
	}

	double initialValue(int index) {
		return initialValues[index];
	}

	/** Declared inputs: name to value index. */
	Map<String, Integer> inputs() {
		return inputs;
	}

	List<DriveBinding> driveBindings() {
		return bindings;
	}

	Set<Drive> declaredDrives() {
		Set<Drive> set = new LinkedHashSet<>();
		for (DriveBinding binding : bindings) set.add(binding.drive());
		return Collections.unmodifiableSet(set);
	}

	public int sensorCount() { return initialValues.length; }
}
