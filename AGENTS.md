## Agent skills

### Issue tracker

Issues and specs live in GitHub Issues (via `gh`). See `docs/agents/issue-tracker.md`.

### Triage labels

Default triage labels: `needs-triage`, `needs-info`, `ready-for-agent`, `ready-for-human`, `wontfix`. See `docs/agents/triage-labels.md`.

### Domain docs

Single-context: `GLOSSARY.md` and `docs/adr/` at the repo root. See `docs/agents/domain.md`.

### Downstream consumers

Brainless is consumed by `../BTA-Paperwork` through JitPack. Read `docs/agents/downstream.md` before changing public API, bumping the dependency, or debugging JitPack resolution in Paperwork.
