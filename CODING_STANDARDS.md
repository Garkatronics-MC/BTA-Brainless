# Coding Standards

Judgement rules for reviewers. Mechanical style and build checks live in the build, not here:
`./gradlew check` runs the source-hygiene check (trailing whitespace, final newline, unused imports)
plus the tests; `just hooks` points git at the tracked pre-commit hook that runs it.

- A port method acts on its arguments. Do not ignore a passed value in favour of a same-named field or hidden collaborator.
- One module owns a lifecycle. Keep ordering, cleanup and callback wiring inside the module that owns the tick/controller; callers pass data, not shared controllers.
- Share one execution path across composites. Combinators choose scheduling policy; one base/scope owns child creation, error handling, cancellation and interruption.
- Keep compiled configuration immutable and detached from its mutable builder; do not leak live collaborators across a seam.
- Pass dependencies explicitly across seams (ports, injected logger/config). Reusable packages do not import the mod bootstrap or concrete Minecraft adapters.
- Prefer a narrow interface and delete pass-through facades/dead APIs instead of keeping aliases alive. Public APIs explicitly required by an active spec or downstream consumer compatibility are not dead code; keep them narrow and covered by tests.
- Tests exercise public seams and behaviour through fakes at the port, without mutable global state. Unit tests use no real sockets, HTTP servers, filesystem side effects or wall-clock sleeps: inject the transport/client/delay seam and fake it. A bounded await such as `future.get(5, SECONDS)` protecting a test from hanging is a guard, not a wall-clock sleep; real sleeps, delays, sockets, HTTP servers and filesystem side effects are banned. Tests that intentionally exercise a real adapter over localhost are named as integration tests and kept to the adapter under test.
