package deus.brainless.limbic;

import deus.brainless.drive.Drives;
import deus.brainless.drive.Proposal;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class LimbicTest {

	@Test
	void compiledPlanEvaluatesSensorsInLayerDeclarationOrder() {
		Temperament t = new Temperament();
		t.inputs(in -> in.declare("x", 0.0));
		t.layer("chain", layer -> {
			layer.mix("a").bias(0.0).add("x", 1.0).onRange(0.8, 1.0, true, Drives.ANGER);
			layer.mix("b").bias(1.0).mul("a", 1.0).onRange(0.8, 1.0, true, Drives.FEAR);
		});

		Psyche psyche = new Psyche(t.compile());
		psyche.set("x", 0.9);
		List<Proposal> proposals = psyche.proposals();

		assertEquals(0.9, psyche.get("a"), 1e-9);
		assertEquals(0.9, psyche.get("b"), 1e-9);
		assertEquals(List.of(Drives.ANGER, Drives.FEAR),
			proposals.stream().map(Proposal::drive).toList());
	}

	@Test
	void bandPolicyProposesLoudestDriveWhenNoBandMatchesAndLeavesTheFloorToTheAgent() {
		Temperament t = new Temperament();
		t.layer("drives", layer -> layer.mix("want")
			.bias(0.4)
			.onHigh(Drives.HUNGER));

		assertEquals(List.of(new Proposal(Drives.HUNGER, 0.4)), new Psyche(t.compile()).proposals());
	}

	@Test
	void bandPolicyProposesOnlyDrivesWhoseBandMatches() {
		Temperament t = new Temperament();
		t.inputs(in -> in.declare("hunger", 0.0).declare("fear", 0.0));
		t.layer("drives", layer -> {
			layer.mix("hungry").bias(0.0).add("hunger", 1.0).onHigh(Drives.HUNGER);
			layer.mix("afraid").bias(0.0).add("fear", 1.0).onHigh(Drives.FEAR);
		});
		Psyche psyche = new Psyche(t.compile());
		psyche.set("hunger", 0.9).set("fear", 0.1);

		assertEquals(List.of(new Proposal(Drives.HUNGER, 0.9)), psyche.proposals());
	}

	@Test
	void suppressedByUsesCallerThresholdAsInhibitorThresholdAndCoversFullValueRange() {
		Temperament t = new Temperament();
		t.inputs(in -> in.declare("anger", 0.0));
		t.layer("drives", layer -> layer.mix("fear")
			.bias(0.8)
			.onHigh(Drives.FEAR)
			.suppressedBy("anger", 0.7));

		Psyche psyche = new Psyche(t.compile());
		psyche.set("anger", 0.6);
		assertTrue(psyche.proposals().stream().anyMatch(p -> p.drive().equals(Drives.FEAR)),
			"inhibitor below threshold must not suppress");

		psyche.set("anger", 0.75);
		assertTrue(psyche.proposals().stream().noneMatch(p -> p.drive().equals(Drives.FEAR)),
			"inhibitor above threshold must suppress");

		Temperament highThreshold = new Temperament();
		highThreshold.inputs(in -> in.declare("anger", 0.0));
		highThreshold.layer("drives", layer -> layer.mix("fear")
			.bias(0.8)
			.onHigh(Drives.FEAR)
			.suppressedBy("anger", 0.9));
		Psyche high = new Psyche(highThreshold.compile());
		high.set("anger", 0.95);
		assertTrue(high.proposals().stream().noneMatch(p -> p.drive().equals(Drives.FEAR)),
			"suppression applies across the whole value range, not only above the threshold");
	}

	@Test
	void psychesFromOneCompiledPlanShareItAndKeepSeparateState() {
		Temperament t = new Temperament();
		t.inputs(in -> in.declare("x", 0.0));
		t.layer("drives", layer -> layer.mix("want")
			.bias(0.0).add("x", 1.0).onHigh(Drives.HUNGER));
		CompiledTemperament plan = t.compile();

		Psyche hungry = new Psyche(plan);
		Psyche calm = new Psyche(plan);
		hungry.set("x", 0.9);
		calm.set("x", 0.1);

		assertEquals(List.of(new Proposal(Drives.HUNGER, 0.9)), hungry.proposals());
		assertEquals(List.of(new Proposal(Drives.HUNGER, 0.1)), calm.proposals());
		assertEquals(0.9, hungry.get("want"), 1e-9);
		assertEquals(0.1, calm.get("want"), 1e-9);
	}

	@Test
	void compiledPlanDoesNotChangeWhenTemperamentIsEditedLater() {
		Temperament t = new Temperament();
		t.layer("drives", layer -> layer.mix("want").bias(0.5).onHigh(Drives.ANGER));

		Psyche psyche = new Psyche(t.compile());
		psyche.proposals();
		assertEquals(0.5, psyche.get("want"), 1e-9);

		t.edit("want").bias(0.9);
		psyche.proposals();
		assertEquals(0.5, psyche.get("want"), 1e-9);
	}

	@Test
	void extendCopiesIndependentlyAndLayerFirstEvaluatesBeforeExistingLayers() {
		Temperament base = new Temperament();
		base.inputs(in -> in.declare("x", 0.0));
		base.layer("late", layer -> layer.mix("doubled")
			.bias(0.0).add("x", 0.5).onHigh(Drives.ANGER));

		Temperament copy = base.extend();
		copy.layerFirst("early", layer -> layer.mix("early")
			.bias(0.0).add("x", 1.0));
		copy.edit("doubled").add("early", 0.5);

		assertFalse(base.getNodes().containsKey("early"), "the base template must not gain the extension layer");
		assertFalse(base.getNodes().containsKey("early"));
		assertTrue(copy.declaredDrives().contains(Drives.ANGER));

		Psyche copyPsyche = new Psyche(copy.compile());
		copyPsyche.set("x", 0.9);
		copyPsyche.proposals();
		assertEquals(0.9, copyPsyche.get("early"), 1e-9);
		assertEquals(0.9 * 0.5 + 0.9 * 0.5, copyPsyche.get("doubled"), 1e-9,
			"the first layer must run before the existing layers");

		Psyche basePsyche = new Psyche(base.compile());
		basePsyche.set("x", 0.9);
		basePsyche.proposals();
		assertEquals(0.9 * 0.5, basePsyche.get("doubled"), 1e-9, "the edit stayed on the copy");
	}

	@Test
	void applyRequiresEveryDeclaredInputAndRejectsUnknownFacts() {
		Temperament t = new Temperament();
		t.inputs(in -> in.declare("a", 0.0).declare("b", 0.0));
		Psyche psyche = new Psyche(t.compile());

		IllegalArgumentException missing = assertThrows(IllegalArgumentException.class,
			() -> psyche.apply(Map.of(Fact.of("a"), 0.5)));
		assertTrue(missing.getMessage().contains("b"));

		IllegalArgumentException unknown = assertThrows(IllegalArgumentException.class,
			() -> psyche.apply(Map.of(Fact.of("a"), 0.5, Fact.of("b"), 0.5, Fact.of("c"), 1.0)));
		assertTrue(unknown.getMessage().contains("c"));

		psyche.apply(Map.of(Fact.of("a"), 0.5, Fact.of("b"), 0.25));
		assertEquals(0.5, psyche.get("a"), 1e-9);
		assertEquals(0.25, psyche.get("b"), 1e-9);
	}

	@Test
	void policyReceivesPlainBindingDataWithoutSensors() {
		Temperament t = new Temperament();
		t.layer("drives", layer -> layer.mix("want").bias(0.6).onHigh(Drives.ANGER));

		DrivePolicy policy = (urges, bindings) -> {
			assertFalse(bindings.isEmpty());
			DriveBinding binding = bindings.get(0);
			assertEquals("want", binding.name());
			assertEquals(0.6, urges.get(binding.sensorIndex()), 1e-9);
			return List.of(new Proposal(binding.drive(), 0.6));
		};

		Psyche psyche = new Psyche(t.compile(), policy);
		assertEquals(List.of(new Proposal(Drives.ANGER, 0.6)), psyche.proposals());
	}
}
