package deus.brainless.limbic;

import deus.brainless.drive.Proposal;

import java.util.ArrayList;
import java.util.List;

/**
 * Drives propose while their binding's band matches; if none does, the loudest
 * valid drive proposes once. Silenced drives are excluded. No urgency floor is
 * applied here: choosing between proposals, or falling back to a drive when
 * nothing applies, is the agent's decision.
 */
public final class BandPolicy implements DrivePolicy {

	@Override
	public List<Proposal> evaluate(Urges urges, List<DriveBinding> bindings) {
		List<Proposal> proposals = new ArrayList<>();

		DriveBinding dominant = null;
		double dominantValue = -1.0;

		for (DriveBinding binding : bindings) {
			double value = urges.get(binding.sensorIndex());
			if (binding.silenced(value, urges)) continue;

			// Strict >, so an exact tie keeps the first declaration: declaration
			// order decides, not hash or iteration luck.
			if (value > dominantValue) {
				dominantValue = value;
				dominant = binding;
			}

			if (binding.matches(value)) {
				proposals.add(new Proposal(binding.drive(), value));
			}
		}

		if (proposals.isEmpty() && dominant != null) {
			proposals.add(new Proposal(dominant.drive(), dominantValue));
		}

		return proposals;
	}
}
