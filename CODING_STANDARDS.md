# Coding Standards

Judgement rules for reviewers. Mechanical style and build checks live in the build, not here.

- A port method acts on its arguments. Do not ignore a passed value in favour of a same-named field or hidden collaborator.
- One module owns a lifecycle. Keep ordering, cleanup and callback wiring inside the module that owns the tick/controller; callers pass data, not shared controllers.
- Share one execution path across composites. Combinators choose scheduling policy; one base/scope owns child creation, error handling, cancellation and interruption.
- Keep compiled configuration immutable and detached from its mutable builder; do not leak live collaborators across a seam.
- Pass dependencies explicitly across seams (ports, injected logger/config). Reusable packages do not import the mod bootstrap or concrete Minecraft adapters.
- Prefer a narrow interface and delete pass-through facades/dead APIs instead of keeping aliases alive.
- Tests exercise public seams and behaviour through fakes at the port, without mutable global state.
