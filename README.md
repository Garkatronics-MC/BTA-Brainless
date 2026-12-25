# Brainless Library

Game AI framework and utilities for Better Than Adventure (BTA). WIP.

It is a game AI library: layered drives, GOAP planning, tasks and a tick loop.
The game AI itself is deterministic and uses no generative AI or neural networks;
the optional `systemOne` and `llm` packages are separate provider clients.

## Layout

- `limbic`: reusable `Temperament` (inputs, layers, mixes), compiled once into an immutable `CompiledTemperament`; per-agent `Psyche` evaluates the shared plan into drive `Proposal`s.
- `drive`: drive identities (`Drives`) and `Proposal`.
- `goap`: `Goal`, `GoapState`, `GoapAction` and `GoapPlanner`; the planner is pure and headless. `Agent` picks the drive from `Psyche` proposals with one priority floor and a fallback drive.
- `task`: `Task`, `TaskController`, `TaskExecution`, behaviour tasks (with shared movement in `MoveTo`) and flow combinators (`Sequence`, `Fallback`, `Retry`, `Parallel`).
- `agent`: `Agent` owns one tick (snapshot → timer-gated plan → advance task → finish/cleanup); `Snapshot` carries the sensed facts; `AgentMob` and `MinecraftSmartObjectScanner` are the Minecraft/BTA adapters; `DriveGoals` maps drives to goals.
- `pathfinding`: `MobNavigator` computes movement `Intent`s for a `MobBody`; `DefaultWalkValidator` is the Minecraft validation adapter.
- `smartObjects`: `Interactable`, `SmartObjectScanner` and `SmartObjects` expose nearby GOAP actions through the `GoapActionSource` seam; the Minecraft scanner is an adapter in `agent`.
- `body`: narrow `MobBody` port used by behaviours and pathfinding.
- `systemOne`: external classifier provider interface and HTTP provider.

## Example

The full wiring lives in `example/ExampleAgent` and `example/ExampleZombie`:

```java
Temperament temperament = new Temperament();
temperament.inputs(in -> in.declare("hunger", 0.0));
temperament.layer("drives", layer -> layer
    .mix("hunger")
    .bias(0.0)
    .add("hunger", 1.0)
    .onHigh(Drives.HUNGER));

CompiledTemperament plan = temperament.compile(); // once per mob type
Psyche psyche = new Psyche(plan);                  // one per agent
psyche.set("hunger", 0.9);
List<Proposal> proposals = psyche.proposals();
```

`Temperament` is a mutable builder; its compiled plan is immutable and shared by every `Psyche` created from it. Each `Psyche` holds one agent's values. `Agent` selects a drive (above its priority floor, else the fallback drive), `DriveGoals` turns it into a `Goal`, `GoapPlanner` plans actions, and each `GoapAction` builds its own `Task` for the mob's body. Actions reach the agent through a `GoapActionSource`: the example registers its static actions, and `AgentMob` adds the actions of nearby smart objects.

To connect an `Agent` to a BTA mob, extend `AgentMob` and return an `Agent` from `createAgent()`; override `acquireTarget()` and `strike()` for target acquisition and damage, and `addSenses` for additional facts. `AgentMob` builds one `Snapshot` of sensed facts, supplies movement, and forwards one `Agent.tick(snapshot)` per game tick. Sensed facts are declared once as `Fact` constants shared by the temperament inputs and the planner state keys; planner-only effect keys default to zero.

## Build and tests

```bash
./gradlew build   # compile, resources and tests
./gradlew test    # JUnit tests only
```

Run tests offline with `./gradlew test --offline` when dependencies are already cached.

With [just](https://just.systems):

```bash
just          # launch the dev client (gradlew runClient)
just server   # launch the dev server
just build    # compile and test
just test     # tests only
```
