# Brainless Library

Game AI framework and utilities for Better Than Adventure (BTA). WIP.

It is a game AI library: layered drives, GOAP planning, tasks and a tick loop.
It has nothing to do with generative AI or neural networks.

## Layout

- `limbic`: reusable `Temperament` (inputs, layers, mixes), compiled once into an immutable `CompiledTemperament`; per-agent `Psyche` evaluates the shared plan into drive `Proposal`s.
- `drive`: drive identities (`Drives`) and `Proposal`.
- `goap`: `Goal`, `GoapState`, `GoapAction` and `GoapPlanner`; the planner is pure and headless. `Agent` picks the drive from `Psyche` proposals with one priority floor and a fallback drive.
- `task`: `Task`, `TaskController`, `TaskExecution`, behaviour tasks and flow combinators (`Sequence`, `Fallback`, `Retry`, `Parallel`).
- `agent`: `Agent` owns one tick (sense → timer-gated plan → advance task → finish/cleanup); `AgentMob` is the Minecraft/BTA adapter; `DriveGoals` maps drives to goals.
- `pathfinding`: `MobNavigator` computes movement `Intent`s for a `MobBody`; `DefaultWalkValidator` is the Minecraft validation adapter.
- `smartObjects`: `Interactable` / `SmartObjects` expose nearby GOAP actions through the `GoapActionSource` seam.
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

`Temperament` is a mutable builder; its compiled plan is immutable and shared by every `Psyche` created from it. Each `Psyche` holds one agent's values. `Agent` selects a drive (above its priority floor, else the fallback drive), `DriveGoals` turns it into a `Goal`, `GoapPlanner` plans actions, and each `GoapAction` builds its own `Task` for the mob's body.

To connect an `Agent` to a BTA mob, extend `AgentMob` and return an `Agent` from `createAgent()`; override `acquireTarget()` and `strike()` for target acquisition and damage. `AgentMob` supplies senses, world state and movement, and forwards one `Agent.tick(world)` per game tick.

## Build and tests

```bash
./gradlew build   # compile, resources and tests
./gradlew test    # JUnit tests only
```

Run tests offline with `./gradlew test --offline` when dependencies are already cached.
