# Glossary

Domain terms used by Brainless's code, docs and tickets. Prefer these names when
naming modules, tests, issues and commits.

## Agent tick

- **Agent** — the headless brain. One `Agent.tick(Snapshot)` applies senses, re-plans on a timer, selects a drive, asks for a goal and a plan, and advances the current task on its `TaskController`.
- **Snapshot** — the facts sensed in one tick, keyed by `Fact`. Values feed the `Psyche`; the same names (and optional ranges) seed the planner's `GoapState`.
- **Fact** — a named sensed input declared once and shared by temperament inputs and planner state keys (`Fact.of("hunger")`, `AgentMob.HEALTH`, `AgentMob.TARGET_DIST`). Every declared input must be present in the snapshot; unknown facts fail visibly. Planner-only effect keys (e.g. `attacked`) stay out of the snapshot and read as zero.
- **AgentMob** — the Minecraft/BTA adapter implementing `MobBody`. Hooks: `createAgent`, `acquireTarget`, `strike`, `snapshot`/`addSenses`, `logger`, `createNavigator`, `onPlan`, `smartObjectRadius`. It runs the brain before the mob's movement update.
- **Drive** — an interned impulse identity (`Drive.of("hunger")`, built-ins in `Drives`).
- **Proposal** — a drive with a priority, emitted by the psyche.
- **DrivePolicy / BandPolicy** — interprets bands and silencing into proposals. `BandPolicy` proposes in-band drives or the loudest non-silenced binding; it applies no urgency floor.
- **MobBody** — the narrow port behaviours and pathfinding act on (`target()`, `liveTarget()`, position/yaw, `navigateTo`, `stopMoving`, `face`, `attack`, `random`); `Target` is its view of an entity/target.

## Limbic system

- **Temperament** — mutable builder of inputs, layers and mixes. `extend()` returns a fresh independent copy (used by jobs and tests); `layerFirst` prepends a layer; `compile()` returns an immutable plan.
- **CompiledTemperament** — immutable evaluation plan shared by any number of psyches; ordered layers, cancellation rules and drive bindings.
- **Psyche** — one agent's values over a compiled plan plus a policy; `apply(Map<Fact, Double>)` validates a tick snapshot, `proposals()` evaluates the plan.
- **Sensor**, **Influence**, **Layer**, **MixBuilder** — builder-time pieces of a temperament (nodes, weighted operator wires, layers, fluent mix configuration).
- **Urges** — the flat value vector a compiled plan evaluates.

## GOAP

- **Goal** — the planning contract: satisfied predicate, cost heuristic and start state.
- **GoapState** — float facts with optional ranges (values rounded to 2 decimals). `get` returns `0f` for absent keys (effect keys).
- **GoapAction** — one action: planner spec (id, precondition, effect, cost) and its task builder (`Function<MobBody, Task>`). `withTask` swaps the task keeping the spec.
- **GoapPlanner** — stateless A* planner: `compute(Goal, Collection<GoapAction>)`; duplicate ids are rejected.
- **GoapActionSource** — `GoapState world -> List<GoapAction>` seam; static actions and smart-object actions reach the agent through it.

## Tasks

- **Task** — `start`, `tick` (`TaskStatus`: RUNNING/SUCCESS/FAILURE), `stop(StopReason)`, `interruptible`, `bindErrors`.
- **TaskController** — owns exactly one run (typed origin, e.g. `Drive`), releases it before notifying `onFinished`, refuses replacement of a non-interruptible run, supports `cancelCurrent` on the agent.
- **TaskExecution / Child** — run lifecycle and the multi-child scope used by flow combinators; exceptions become a failed stop via the injected error handler.
- **Flow combinator** — `Sequence`, `Fallback`, `Retry` (shared `Stepwise` stepping) and `Parallel` (`all`/`any`): lazy `Supplier<Task>` steps, policy-only classes.
- **MoveTo** — shared movement task for `Approach`, `Flee` and `Wander`: destination, arrival check, timeout, `stopMoving` on every exit; `REACH` (2.5) is shared with `Attack`.
- **Behaviour task** — `Approach`, `Attack`, `Flee`, `Recover`, `Wander`, `Wait`.
- **Timer** — tick-domain timer (`fromTicks`, `fromSecs`, reset/tick/hasElapsed).

## Pathfinding and smart objects

- **MobNavigator** — computes movement `Intent(yRot, forward, jumping)` for a `MobBody` along a Pathetic path; `setTarget(x, y, z)` floors coordinates; `think()` returns the intent.
- **DefaultWalkValidator** — Minecraft walkability adapter (solid floor, free feet/head, no lava/water).
- **Smart object (Interactable)** — a block entity or entity exposing `Set<GoapAction>`; `SmartObjectScanner` finds blocks and entities near a point; `SmartObjects` merges and deduplicates actions; `MinecraftSmartObjectScanner` is the Minecraft adapter.

## Providers

- **SystemOne** — standalone classifier client (`SystemOne.Request`/`Response`, `SystemOneProvider`, `GenericProvider(url, apiKey)`), not wired into `Agent`.
- **LLM provider** — standalone chat-completion client (`LlmProvider`, `LlmRequest`/`Message`, `LlmResponse`/`Usage`, `LlmException`) with `OpenAiCompatibleProvider` and `LlmProviders` presets for OpenAI, OpenRouter and OpenCode. `RetryPolicy` covers transient 429/5xx retries; non-streaming tool calls are supported, with no Agent integration yet.
- **Tool (`LlmTool`)** — a function definition the model may call: validated name, description and JSON-object parameters schema.
- **Tool call (`LlmToolCall`)** — the model's requested invocation with id, tool name, parsed immutable JSON arguments and opaque provider metadata (e.g. Gemini thought signatures).
- **Tool choice (`LlmToolChoice`)** — `AUTO`, `NONE`, `REQUIRED` or `named(tool)` passed to the provider; servers may ignore forced choices (e.g. Ollama), so the loop enforces permissions locally.
- **Tool registry (`LlmToolRegistry`)** — immutable registration of tool definitions and their `LlmToolHandler`s, preserving order and rejecting duplicate names.
- **Tool loop (`LlmToolLoop`)** — runs model/tool turns synchronously (`run`) or non-blocking (`runAsync(request, toolExecutor)`); executes only tools declared in the request and registered, converts handler/unknown errors to sanitized tool results, caps iterations and returns `LlmToolResult` with transcript, executions and accumulated usage. Failure mid-run raises `LlmToolLoopException` with partial trace/pending calls. Async handlers run on the supplied executor; cancellation/timeout stops queued/future handlers and provider requests without overwriting the caller's future.
- **Provider metadata** — opaque assistant-message fields (`reasoning_content`, `reasoning`/`reasoning_details`) and tool-call sibling fields (`extra_content`) preserved in `LlmResponse.metadata()`/`LlmToolCall.metadata()` and re-emitted on follow-up requests.
- **ProviderConfig** — typed provider settings loaded by `ModConfig` into `Brainless.CONFIG`; `buildLlmProvider()`, `request(messages...)` (uses the configured default model) and `buildSystemOneProvider()`; masks API keys in `toString()`.

## FSM

- **FSM** — standalone generic state machine (`FSMDefinition` built from transitions, `whileIn`/`always` rules and enter/exit hooks; `update`, `dispatch`, `forceState`); not wired into `Agent`. Runtime state is `current`/`previous` states; definitions stay code-first.
