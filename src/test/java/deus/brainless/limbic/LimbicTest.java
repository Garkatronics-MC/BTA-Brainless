package deus.brainless.limbic;

import deus.brainless.drive.Drives;
import deus.brainless.drive.Proposal;
import org.junit.jupiter.api.Test;

import java.util.List;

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

		Psyche psyche = new Psyche(t);
		psyche.set("x", 0.9);
		List<Proposal> proposals = psyche.proposals();

		assertEquals(0.9, psyche.get("a"), 1e-9);
		assertEquals(0.9, psyche.get("b"), 1e-9);
		assertEquals(List.of(Drives.ANGER, Drives.FEAR),
			proposals.stream().map(Proposal::drive).toList());
	}

	@Test
	void fallbackProposesLoudestDriveOnlyAboveConfiguredThreshold() {
		Temperament t = new Temperament();
		t.layer("drives", layer -> layer.mix("want")
			.bias(0.4)
			.onHigh(Drives.HUNGER));

		assertTrue(new Psyche(t).proposals().stream().anyMatch(p -> p.drive().equals(Drives.HUNGER)));
		assertTrue(new Psyche(t, new AbsoluteThresholdPolicy(0.5)).proposals().isEmpty());
	}

	@Test
	void suppressedByUsesCallerThresholdAsInhibitorThresholdAndCoversFullValueRange() {
		Temperament t = new Temperament();
		t.inputs(in -> in.declare("anger", 0.0));
		t.layer("drives", layer -> layer.mix("fear")
			.bias(0.8)
			.onHigh(Drives.FEAR)
			.suppressedBy("anger", 0.7));

		Psyche psyche = new Psyche(t);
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
		Psyche high = new Psyche(highThreshold);
		high.set("anger", 0.95);
		assertTrue(high.proposals().stream().noneMatch(p -> p.drive().equals(Drives.FEAR)),
			"suppression applies across the whole value range, not only above the threshold");
	}

	@Test
	void mixOutsideALayerFailsClearly() {
		Temperament t = new Temperament();
		IllegalStateException error = assertThrows(IllegalStateException.class, () -> t.mix("floating"));
		assertTrue(error.getMessage().contains("inside a layer"));
	}

	@Test
	void compiledPlanDoesNotChangeWhenTemperamentIsEditedLater() {
		Temperament t = new Temperament();
		t.layer("drives", layer -> layer.mix("want").bias(0.5).onHigh(Drives.ANGER));

		Psyche psyche = new Psyche(t);
		psyche.proposals();
		assertEquals(0.5, psyche.get("want"), 1e-9);

		t.edit("want").bias(0.9);
		psyche.proposals();
		assertEquals(0.5, psyche.get("want"), 1e-9);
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

		Psyche psyche = new Psyche(t, policy);
		assertEquals(List.of(new Proposal(Drives.ANGER, 0.6)), psyche.proposals());
	}
}
