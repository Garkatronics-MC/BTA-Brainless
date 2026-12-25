# Brainless Library

Game AI framework and utilities for Better Than Adventure (BTA). WIP.

Brainless is a deterministic game AI library: layered drives, GOAP planning, tasks and a tick loop.
It uses no generative AI or neural networks; the optional `systemOne` and `llm` packages are separate provider clients.

Full guides, API details and longer examples live in the **[wiki](https://github.com/Garkatronics-MC/BTA-Brainless/wiki)**.

## Documentation

- [Agent](https://github.com/Garkatronics-MC/BTA-Brainless/wiki/Agent) — tick loop, `Snapshot`, wiring an `AgentMob`
- [Temperament and drives](https://github.com/Garkatronics-MC/BTA-Brainless/wiki/Temperament-and-Drives) — inputs, layers, mixes, `Psyche`
- [GOAP](https://github.com/Garkatronics-MC/BTA-Brainless/wiki/GOAP) — goals, state, actions and planner
- [Tasks](https://github.com/Garkatronics-MC/BTA-Brainless/wiki/Tasks) — lifecycle, combinators and behaviours
- [Pathfinding](https://github.com/Garkatronics-MC/BTA-Brainless/wiki/Pathfinding) — `MobNavigator`, `MobBody`, walk validation
- [Smart objects](https://github.com/Garkatronics-MC/BTA-Brainless/wiki/Smart-Objects) — nearby interactables as GOAP actions
- [Finite state machine](https://github.com/Garkatronics-MC/BTA-Brainless/wiki/Finite-State-Machine) — standalone FSM utility
- [LLM providers](https://github.com/Garkatronics-MC/BTA-Brainless/wiki/LLM-Providers) — presets, tool calls, metadata round-tripping, tool loop, async/cancellation, retries and config
- [SystemOne](https://github.com/Garkatronics-MC/BTA-Brainless/wiki/SystemOne) — external classifier provider

## Packages

- `limbic`: `Temperament` (inputs, layers, mixes) compiled into an immutable `CompiledTemperament`; per-agent `Psyche` evaluates the shared plan into drive proposals.
- `drive`: drive identities (`Drives`) and `Proposal`.
- `goap`: `Goal`, `GoapState`, `GoapAction` and the pure, headless `GoapPlanner`; `DriveGoals` maps a drive to a goal.
- `task`: `Task`, `TaskController`, `TaskExecution`, behaviours (shared movement in `MoveTo`) and flow combinators.
- `agent`: `Agent` tick loop, `Snapshot` facts, `AgentMob` and Minecraft adapters.
- `pathfinding`: `MobNavigator` movement intents for `MobBody`; `DefaultWalkValidator`.
- `smartObjects`: `Interactable`, `SmartObjectScanner` and `SmartObjects` through the `GoapActionSource` seam.
- `body`: narrow `MobBody` port used by behaviours and pathfinding.
- `systemOne`: external classifier provider interface and HTTP provider.
- `llm`: standalone OpenAI-compatible chat client (OpenAI, OpenRouter, OpenCode presets) with non-streaming tool calls and a sync/async tool loop; not wired into `Agent`.

The example mob lives in `example/ExampleAgent` and `example/ExampleZombie`.

## LLM providers in brief

```java
LlmProvider provider = LlmProviders.openAi(System.getenv("OPENAI_API_KEY"));
LlmResponse reply = provider.complete(LlmRequest.of("gpt-4o-mini",
    LlmRequest.Message.system("You are a helpful game AI assistant."),
    LlmRequest.Message.user("Say hello")));
```

For tool declarations, metadata preservation, the tool loop, async/cancellation, retries and the `[LLM]`/`[SystemOne]` config schema, see [LLM providers](https://github.com/Garkatronics-MC/BTA-Brainless/wiki/LLM-Providers).

## Build and tests

```bash
./gradlew check   # source hygiene + tests (also run by the pre-commit hook and CI)
./gradlew build   # compile, resources, check and tests
./gradlew test    # JUnit tests only
```

Run tests offline with `./gradlew test --offline` when dependencies are already cached.

With [just](https://just.systems): `just` / `just server` launch the dev client/server, `just check`, `just build` and `just test` wrap Gradle, and `just hooks` points git at the tracked pre-commit hook.

Downstream `BTA-Paperwork` consumes Brainless through JitPack; see `docs/agents/downstream.md` for release/tag and reproducible pinning notes.
