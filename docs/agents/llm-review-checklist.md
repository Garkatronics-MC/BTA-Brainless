# LLM provider review checklist

Read before changing `src/main/java/deus/brainless/llm/` or adding provider features (SSE, new
tools, Agent integration). These are the failure modes exposed by the tool-calls work; verify every
relevant item with tests at the public seams.

## Provider metadata and wire compatibility

- Preserve opaque provider metadata across parse → response/message → follow-up request: assistant
  message fields (DeepSeek `reasoning_content`, OpenRouter `reasoning`/`reasoning_details`) and
  tool-call sibling fields (Gemini `extra_content.google.thought_signature`). Document the boundary
  (only those two sibling levels are preserved) and reject keys that collide with core wire fields.
- Requests without tools keep the exact previous wire shape; tool arguments travel as a JSON string
  in `tool_calls[].function.arguments`; tool-call and message metadata is emitted verbatim as
  sibling fields.
- `tool_choice` is passed through as-is; some compatible servers (e.g. Ollama) ignore forced
  choices, so permissions must be enforced locally, never delegated to the provider/model.
- Parse `choices[0].message` defensively: `content: null` with tool calls becomes empty text;
  present non-textual content fails; malformed/truncated arguments, duplicate ids, unsupported types
  and missing id/name fail with `LlmException` naming the call/tool and include textual
  `finish_reason` when present.

## JSON and validation

- JSON objects/lists in public model and metadata types preserve insertion order, allow `null`
  values and are deeply immutable. Never use `Map.copyOf`/`List.copyOf`/`Map.of` for JSON values.
- Reject non-finite/unsupported values and reference cycles during recursive validation/copying; do
  not let them become `StackOverflowError` or raw serialization failures.
- Tool definitions and tool calls validate visibly with `LlmException` naming the tool/id; message
  and request misuse (including null message fields) fails with `IllegalArgumentException`, not
  `NullPointerException`.
- Jackson parsing enables `FAIL_ON_TRAILING_TOKENS` and rejects the JSON literal `null` as an
  arguments object.

## Tool loop permissions and traceability

- Execute handlers only when the tool is declared in `request.tools()` **and** registered in the
  registry. Undeclared/unknown calls become sanitized `{"error":...}` tool results and never invoke
  a handler. Effective `tool_choice=NONE` (compare mode/equality, not instance identity) forbids all
  execution and fails with `LlmToolLoopException` if the model returns tool calls.
- Handler errors never leak `e.getMessage()`, class names or stack traces to the model; result
  serialization/cycle failures become error results. `InterruptedException` restores the interrupt
  flag and aborts with partial state.
- `maxIterations` caps provider requests and fails before executing pending tools. Requests without
  tools return the first response as final (no handler, no follow-up request even if the model sent
  tool calls).
- `run` and `runAsync` return `LlmToolResult` with transcript, ordered executions and accumulated
  usage. Every failure after start carries partial `messages`/`executions`/`usage` plus cause in
  `LlmToolLoopException`. Provider HTTP retries never re-execute handlers.
- Sync and async share the execution core. Async handlers run only on the supplied `toolExecutor`;
  check `isDone()` before each provider request and each handler (including queued tasks) so
  cancel/timeout stops all further work without overwriting the caller's future. Null contracts are
  explicit: `run(null)` throws NPE synchronously; `runAsync(null, executor)` returns a failed future
  with NPE; `runAsync(request, null)` throws NPE synchronously.

## Docs and tests

- Update README, wiki (`LLM-Providers.md`) and GLOSSARY for each capability; document metadata
  boundary, threading/cancellation and `tool_choice` caveats.
- Tests use `FakeHttpTransport`/fake `Delay` and controlled executors/futures; no real sockets or
  sleeps. Cover sync/async parity, permissions/NONE, sanitized errors, interruption, max
  iterations, provider failures/retries, metadata round-trips, cancellation/timeout and null
  contracts.
