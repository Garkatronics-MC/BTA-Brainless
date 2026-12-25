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
- `llm`: headless chat-completion providers (`LlmProvider`, `OpenAiCompatibleProvider`) with presets for OpenAI, OpenRouter and OpenCode; explicit URL/key, sync and non-blocking async completion.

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

## LLM providers

The `llm` package is a standalone chat-completion client; it is not wired into `Agent` and does not stream. It supports non-streaming OpenAI-style function tool calls.

```java
LlmProvider provider = LlmProviders.openAi(System.getenv("OPENAI_API_KEY"));
LlmResponse reply = provider.complete(LlmRequest.of("gpt-4o-mini",
    LlmRequest.Message.system("You are a helpful game AI assistant."),
    LlmRequest.Message.user("Say hello")));
System.out.println(reply.text());
```

OpenAI, OpenRouter and OpenCode share the same OpenAI-compatible adapter:

```java
// OpenRouter with optional attribution headers (or openRouter(key) for none)
LlmProvider router = LlmProviders.openRouter(System.getenv("OPENROUTER_API_KEY"),
    "https://my-mod.example", "Paperwork");
LlmResponse answer = router.complete(LlmRequest.of("openai/gpt-4o-mini",
    LlmRequest.Message.user("Pick a task for this employee")));

// OpenCode; every preset also has an overload taking an explicit base URL
LlmProvider openCode = LlmProviders.openCode(System.getenv("OPENCODE_API_KEY"));
LlmResponse reply2 = openCode.complete(LlmRequest.of("deepseek-v4.1-flash",
    LlmRequest.Message.user("Describe this room in one sentence")));
```

- `LlmProviders.openAi(apiKey)` / `openAi(apiKey, baseUrl)`
- `LlmProviders.openRouter(apiKey)` / `openRouter(apiKey, referer, title)` / `openRouter(apiKey, baseUrl, referer, title)` — optional attribution headers
- `LlmProviders.openCode(apiKey)` / `openCode(apiKey, baseUrl)`

`provider.complete(request)` blocks; `provider.completeAsync(request)` returns a `CompletableFuture`. A blank API key fails with `LlmException` before any request is sent. The model is chosen per request; `referer` and `title` are optional and blank values are not sent. Transient failures (HTTP 429 and 5xx) are retried with exponential backoff (3 attempts, 500 ms initial delay by default).

### Tool calls

Declare tools with a JSON-object parameters schema and an optional `LlmToolChoice`; inspect `reply.toolCalls()` for the model's parsed calls (id, tool name, arguments object):

```java
LlmTool weatherTool = new LlmTool("get_weather", "Look up the weather", Map.of(
    "type", "object",
    "properties", Map.of("city", Map.of("type", "string")),
    "required", List.of("city")));

LlmRequest request = new LlmRequest("gpt-4o-mini",
    List.of(LlmRequest.Message.user("What is the weather in Rosario?")),
    List.of(weatherTool), LlmToolChoice.AUTO);
LlmResponse reply = provider.complete(request);
for (LlmToolCall call : reply.toolCalls()) {
    // call.id(), call.name(), call.arguments() (immutable Map<String, Object>)
}
```

Send the assistant tool-call turn back together with `Message.tool(callId, result)` to let the model produce the final answer. Tool definitions, message turns, tool choices and arguments are validated; malformed provider tool calls fail with `LlmException` (including `finish_reason` when arguments are truncated), while a `content: null` response with tool calls yields empty text.

Opaque provider metadata is preserved for round-tripping: unknown fields on the assistant response message (e.g. DeepSeek `reasoning_content`, OpenRouter `reasoning`/`reasoning_details`) are exposed as `LlmResponse.metadata()` and can be attached to the next assistant turn with `Message.assistantToolCalls(..., metadata)` or `withMetadata(...)`; unknown sibling fields on tool calls (e.g. Gemini `extra_content.google.thought_signature`) live in `LlmToolCall.metadata()` and are re-sent automatically with the tool call. Only message-level and tool-call-level sibling fields are preserved; fields inside `function` or at response top level are ignored, and metadata keys that collide with core wire fields are rejected.

### Tool loop

`LlmToolLoop` runs the model/tool loop for you. Handlers execute only for tools declared in the request and registered in the registry; undeclared/unknown tools and handler exceptions become sanitized error tool results, `tool_choice=NONE` forbids any execution, and `maxIterations` (default 5) caps provider calls.

```java
LlmToolRegistry registry = LlmToolRegistry.builder()
    .register(weatherTool, call -> Map.of("tempC", 21)) // args are the immutable parsed Map
    .build();

LlmToolLoop loop = new LlmToolLoop(provider, registry);
LlmToolResult result = loop.run(new LlmRequest("gpt-4o-mini",
    List.of(LlmRequest.Message.user("What is the weather in Rosario?")),
    registry.tools(), LlmToolChoice.AUTO));

String answer = result.response().text();
List<LlmRequest.Message> transcript = result.messages();
List<LlmToolResult.ToolExecution> executed = result.executions();
LlmResponse.Usage used = result.usage(); // accumulated over all provider turns
```

Handlers run synchronously on the calling thread in `run(request)`, so do not call it on the server tick thread with a real HTTP provider. Tool errors are sent back to the model; failures after the loop starts (provider error, `maxIterations` reached with pending calls, `tool_choice=NONE` violation, interrupt) throw `LlmToolLoopException` carrying the partial transcript, executions and accumulated usage plus the cause. Provider HTTP retries never re-execute a handler. Some OpenAI-compatible servers (e.g. Ollama) may ignore a forced `tool_choice`; never rely on the server for permissions — the loop enforces declared tools locally.

Use `runAsync(request, toolExecutor)` for non-blocking execution: provider calls use the provider's async path, response processing and every handler run on the supplied executor (pass one that dispatches to the server tick thread for world-touching tools), and multiple tool calls still run sequentially. If the returned future is cancelled, times out (`orTimeout`) or is completed exceptionally, no further provider requests or handlers are started, including already-queued tasks, and the caller's future state is preserved. `runAsync(null, executor)` returns a future failed with `NullPointerException`; a null executor throws `NullPointerException` synchronously. Provider/loop failures and executor rejection complete the future exceptionally with `LlmToolLoopException` carrying the partial trace and cause.

```java
CompletableFuture<LlmToolResult> pending = loop.runAsync(new LlmRequest("gpt-4o-mini",
    List.of(LlmRequest.Message.user("What is the weather in Rosario?")),
    registry.tools(), LlmToolChoice.AUTO), serverTickExecutor);
```

### Configuration

The mod config file declares each setting once:

```toml
[LLM]
	provider = "openai"        # openai | openrouter | opencode
	url = ""                   # blank uses the selected preset's default base URL
	api_key = ""
	model = "gpt-4o-mini"
	referer = ""               # OpenRouter optional attribution header
	title = ""                 # OpenRouter optional attribution header

[SystemOne]
	url = "https://api.typesafe.ai/v1/systemone"
	api_key = ""
```

`Brainless.CONFIG` is the loaded `ProviderConfig`. `ProviderConfig.buildLlmProvider()` builds the selected LLM preset, `ProviderConfig.request(messages...)` builds a request with the configured default model, and `buildSystemOneProvider()` builds the SystemOne provider from the same settings. Unknown provider names, a blank model and a blank SystemOne URL fail while loading; a blank API key fails when the provider is built or used. API keys are masked by `ProviderConfig.toString()` and never logged.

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
just check    # source hygiene + tests (what CI and the pre-commit hook run)
just build    # compile, check and test
just test     # tests only
just hooks    # point git at the tracked pre-commit hook (.githooks)
```
