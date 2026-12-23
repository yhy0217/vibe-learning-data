---
name: agent-operating-procedures
description: Create Virtual Assistant (VA/AOP) endpoints for Faire's help center chatbot system
paths:
  - backend/backend-help-center/**/chat_bot/**
  - backend/backend-help-center/**/*ChatBot*
  - protos/src/main/proto/faire/help_center/*chat_bot*.proto
  - protos/src/main/proto/faire/help_center/help_center_chatbot.proto
  - protos/src/main/proto/faire/help_center/help_center_idv.proto
metadata:
  id: 51f8f332-236d-4170-9619-f2f1ec3813a3
  version: 6
  product_area: VIRTUAL_ASSISTANT
---

# Agent Operating Procedures: VA Endpoint Creator

## When This Skill Activates

Use this skill when:

1. User asks to create a new VA or AOP (chatbot) endpoint
2. User needs to add new retailer or brand self-service capabilities to the help center chatbot
3. Adding new features to the virtual assistant (`/api/help-center/chat-bot/`)
4. User asks to expand what the chatbot can do (orders, actions, info retrieval, etc.)

## Mandatory Process

### Phase 1: Gather Requirements

Ask the user before writing any code:

1. **Endpoint purpose** — What data or action does this provide?
2. **User type** — Retailer, Brand, or Both?
3. **HTTP method** — GET (data retrieval) or POST (action)?
4. **Required capabilities** — Which `CHATBOT_*` capability enum value is needed?
5. **Request parameters** — Query params (GET) or request body fields (POST)?
6. **Response data** — What fields should be returned?
7. **Timezone-sensitive?** — Does this involve dates or times?

### Phase 2: Define Protos

Add request/response messages to the matching help-center proto file:

- Order/retailer/brand/payment/insider VA messages: `protos/src/main/proto/faire/help_center/help_center_chatbot.proto`
- IDV VA messages (`ChatBotRetailerInfoResponse`, `ChatBotRetailerRejectedVerificationResponse`) and `SelfServeContextIdvResponse`: `protos/src/main/proto/faire/help_center/help_center_idv.proto`
- Messenger, self-serve, contact, and article types: `protos/src/main/proto/faire/help_center/help-center.proto`

- Use `ChatBot` prefix for new messages (e.g., `ChatBotRetailerInfoResponse`); note that some older existing messages
  use the legacy `HCChatBot` prefix — don't copy that pattern
- Always use `optional` or `repeated` fields
- Include an `errorMessage` field in response messages

Then build:

- Run `bazel build //protos/src/main/proto/faire/help_center:com_faire_proto_helpcenter` to confirm the new proto messages compile. Prefer the named Wire/`*_jar` target over `//protos/src/main/proto/faire/help_center/...` so the IDE-only `*_proto_info` companions are not the thing being built.

### Phase 3: Implement Service + API

Follow these steps in order:

1. Put the logic in the domain class it belongs to: an existing `ChatBot*Service` (for example
   `ChatBotRetailerService` / `RealChatBotRetailerService`), an existing `ChatBot*Fetcher` or `ChatBot*Updater` in
   `chat_bot/api/`, or a new focused `@Singleton` class named for what it does. Use
   `transactor.callReplicaReadOnly` for reads and `callPrimary` for writes.
2. Inject that class into `ChatBotApi` and add the annotated endpoint with correct `@UserSession`,
   `@RequiredCapabilities`, and `@EndpointPriority`
3. Run `/kotlin-review` skill on all new Kotlin files before proceeding

### Phase 4: Write Tests (load `kotlin-testing` first)

Load `kotlin-testing` and choose unit / component / integration levels there — do not invent a
case list in this skill.

**Integration** — happy-path smoke plus auth/capability boundaries only (`ForbiddenException` for
wrong user type or missing capabilities).

**Unit** — extract request/parameter validation into a pure validator (or helper) and unit test it.
Prefer that over covering validation via the Api/HTTP stack.

**Service behavior** — place at the cheapest capable level per `kotlin-testing` (usually component
when real collaborators are needed). Use nearby tests only for fixtures and wiring after the
level is chosen.

### Phase 5: Validate

Run build/lint first:

- Run `bazel build //backend/backend-help-center/...` to confirm compilation and detekt (detekt targets build, not test).

Then run **only the source sets you actually added**, with separate filters per task:
`bazel test //backend/backend-help-center/...` with `--test_filter='.*ChatBot{Name}.*Test'` scoped
to the relevant `src/test`, `src/componentTest`, or `src/integrationTest` target.

Do not chain source sets under one `--test_filter` — a class usually exists in only one source
set, and the other targets will fail with no matching tests.

## Success Criteria

- [ ] Proto messages defined with `ChatBot` prefix and built successfully
- [ ] Logic added to the domain `ChatBot*` service, fetcher, or updater it belongs to
- [ ] API endpoint added to `ChatBotApi` with correct auth and capability annotations
- [ ] Tests follow `kotlin-testing` levels: integration for happy path + auth/capability; unit for
      request validation; service behavior at the cheapest capable level
- [ ] `bazel build //backend/backend-help-center/...` (detekt target) passes
- [ ] `/kotlin-review` skill completed on all new Kotlin files

## Key Files

| File                                                                                             | Purpose                                                   |
| ------------------------------------------------------------------------------------------------ | --------------------------------------------------------- |
| `backend/backend-help-center/src/main/kotlin/com/faire/help_center/chat_bot/api/ChatBotApi.kt`   | Add new endpoint here                                     |
| `backend/backend-help-center/src/main/kotlin/com/faire/help_center/chat_bot/`                    | Domain `ChatBot*` services (`Real*` implementations)      |
| `backend/backend-help-center/src/main/kotlin/com/faire/help_center/chat_bot/api/`                | `ChatBot*Fetcher` / `ChatBot*Updater` classes             |
| `protos/src/main/proto/faire/help_center/help_center_chatbot.proto`                              | Add ChatBot order/retailer/brand/payment/insider messages |
| `protos/src/main/proto/faire/help_center/help_center_idv.proto`                                  | Add IDV ChatBot / SelfServeContextIdv messages            |
| `protos/src/main/proto/faire/help_center/help-center.proto`                                      | Messenger / self-serve / contact / article messages       |
| `backend/backend-help-center/src/test/...` / `src/componentTest/...` / `src/integrationTest/...` | Place tests by level (see Phase 4)                        |

## Remember

- All VA endpoints are **JAX-RS Api classes**, not Actions
- Base path is always `/api/help-center/chat-bot/`
- Annotate the API class and tests with `@TagProductArea(ProductArea.HELP_CENTER)`
- Use `ProductArea.VIRTUAL_ASSISTANT` for file-level loggers in `ChatBot*` service classes
- Always extract `retailerToken` or `brandToken` from `userSessionProvider.getOrThrow()`
- Timezone is read from `actionScopedRequestInformation` in `ChatBotApi` (it is injected there, not in the service)
