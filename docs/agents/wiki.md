# Repository wiki

The project wiki is a separate git repository:

- Remote: `https://github.com/Garkatronics-MC/BTA-Brainless.wiki.git`
- Agent checkout on this machine: `/tmp/opencode/wiki`
- If the checkout is missing: `git clone https://github.com/Garkatronics-MC/BTA-Brainless.wiki.git /tmp/opencode/wiki`

Update the wiki (for example `LLM-Providers.md`, `Agent.md`) when user-facing API, README, config
or provider behavior changes. Keep pages aligned with the current API and commit/push from the wiki
checkout separately from the main repository.

Feature branches in this repo are based on `8.0`; use `8.0` as the fixed point for code reviews of
feature branches unless told otherwise.
