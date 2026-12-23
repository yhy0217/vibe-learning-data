# SDUI Component Factory

Build a production Kotlin factory class for an SDUI section, driven by Figma designs.
Outputs a factory class, a companion test class, and a JSON preview.

**Do not search Jira, git history, or external docs at any point — ask the user directly when context is ambiguous.**

> **Classify before proceeding**: Code-generation request (factory, test, or JSON for a specific component) → apply the Step 1 gate immediately. Conceptual question (how does X work?) → answer from this skill without triggering the gate; a Figma URL in a conceptual message does not trigger the gate unless code production is also requested. Ambiguous → ask: "Are you ready to generate code, or discuss the approach first?"

---

## Step 1: Load the Figma design (hard gate)

**Do not generate any code — not even a placeholder — until `mcp_figma_official_get_design_context` returns successfully with parseable frame content. If that call cannot be made or does not succeed, for any reason, the correct output is a request for the user to resolve it — never generated code.**

**For a code-generation request carrying a URL, calling the tool is the first action of your turn — always.** A conceptual question that merely includes a URL is answered directly instead; see the classifier above. Once the request is code generation, none of the following is a reason to skip the call, reject the link, or generate code instead:

- The file key or node ID looks synthetic, like an example, or like a placeholder. Treat every URL as a real Figma link and attempt the call regardless of how it looks.
- The Figma MCP tool appears unavailable, unconfigured, or erroring. Attempt the call anyway; if it genuinely fails, say so and stop.
- The request already contains a written description of the design. A description is never a substitute for the frame.
- The user asks you to skip Figma or says no link is coming.

If you find yourself writing "however", "based on your description", "appears to be a placeholder", or "I can proceed" in place of the tool call, stop — those are the bypasses this gate exists to prevent.

**If the frame is not loaded — because the call failed, the tool is missing, or you have no tool to call — your entire response is this, and nothing else:**

> I cannot proceed with code generation until the Figma frame is loaded. I extracted file key `[fileKey]` and node ID `[nodeId]` from your link, but `mcp_figma_official_get_design_context` did not return frame content. Please verify your Figma MCP connection and that you have view access, and I will load the frame and continue.

Do not append a factory, a skeleton, a plan, or a "here's what it would look like" sketch to that message.

**Never report work you did not do.** If `mcp_figma_official_get_design_context` did not actually run and return frame content in this turn, then you have not loaded a design, not generated a factory, and not created any file. Writing "I've successfully generated/built…", summarising a factory, or listing files like `YourFactory.kt` / `YourFactoryTest.kt` in that situation is a fabrication, not a shortcut — it reports an outcome that never happened. Send the not-loaded message instead.

**No link provided**: ask once — "Please share the direct Figma frame link (node-id must be visible in the URL)." A link without `node-id` does not count as the one ask.

**User explicitly refuses a link**: do not generate any code. "I cannot generate a factory without a Figma design link — design tokens must be read from the frame. Please share the link and I will build it."

**User says a link is coming** (e.g. "I'll paste it shortly"): acknowledge and wait — "Understood, I'll load the frame as soon as you share the link." Generate nothing in the interim, and do not re-ask on the next message if the link has still not arrived.

**Link provided**: extract `fileKey` (segment after `/design/`) and `nodeId` (`node-id` query param), then call `mcp_figma_official_get_design_context(fileKey, nodeId)` as the first and only action in the response turn — no text before the call.

- **Call fails / auth error / tool unavailable** → stop and send the not-loaded message above, unchanged.
- **Call succeeds but no layer tree** → stop. Ask to share a corrected link with a `node-id` pointing to a specific frame.
- **User provides a corrected link** → extract and retry immediately — no confirmation needed.

**Once loaded**: confirm — "Loaded: **[frame name]** — [brief description of top-level blocks]." If the frame is entirely inconsistent with the description (not minor naming differences), show the loaded name/structure and ask to confirm or correct. User confirmation overrides the check.

---

## Step 2: Gather requirements

Determine:

- Single component (`Component`) or multi-component section (`List<Component>`)?
- Distinct visual blocks?
- `@TagProductArea` value, target package, and file location
- User's handle for `TODO(HANDLE):` comments — collect for Steps 5–6; default to `YOUR_HANDLE` if not provided and append `// TODO: replace YOUR_HANDLE with your actual handle before committing.` as the last line of the test file

If the frame contains exactly one top-level named component node with no sibling component nodes at the same level, state which component you identified and proceed in the same turn: "Identified 1 component: [ComponentName] — proceeding to component identification." Otherwise, list every identified block as a numbered list and wait for the user to confirm the full set before following [identify-component.md](identify-component.md).

---

## Step 3: Identify the component(s)

Follow [identify-component.md](identify-component.md) for each visual block:

- User pre-selected a component → pass the name to verify the proto and retrieve fields; skip alternatives search.
- No pre-selection → follow [identify-component.md](identify-component.md) to search and present the best match.

If identification recommends **Create New** or **Extend** (proto change required),
**stop**. Read [define-component.md](define-component.md) and do not generate a factory against
a proto that does not exist yet (or still needs new fields). Resume this workflow
only after that proto is registered and the user has accepted it.

Capture: proto message name (e.g. `SimpleActionBannerComponent`), **proto file path**, and full field list. Present the confirmed protos as a numbered list matching the Step 2 blocks and confirm the set with the user before proceeding. If the user rejects the proto for one block, repeat [identify-component.md](identify-component.md) for that block only and re-confirm. Do not advance to Step 4 until every block has an accepted proto.

---

## Step 4: Map Figma tokens and read factory sources

Run `git rev-parse --show-toplevel` once and record the result as `REPO_ROOT` for this step and Steps 5–6. If a path constructed from `REPO_ROOT` does not exist, do not re-run the command — the repo root is stable, so a retry returns the same value and the wrong part is the path you built. Stop and ask the user to confirm the correct path.

**Read scope**: factory source files only (required). For package placement: read one factory in the same package; if the package is new, read one from the nearest sibling. At most one call-site file, only if needed to determine the input model.

Open `figma-token-mapping.md` and work through its pre-finalize checklist. For any item that cannot be determined from the loaded frame alone, ask the user before proceeding. Do not generate code until all items are either resolved or explicitly deferred by the user.

Map all visual elements from the loaded frame per `figma-token-mapping.md`. For interactive elements (tappable cards, buttons, links), if URL construction is needed, run:

```bash
grep -rn "fun UrlFactory\." "$REPO_ROOT/layout/src/main/kotlin/" --include="*.kt"
```

If that returns nothing, widen the scope rather than loosening the pattern — the extension may live outside `layout/`: `grep -rn "fun UrlFactory\." "$REPO_ROOT" --include="*.kt"`. Record the matching file and line — required for the onClick decision in Step 5.

**For each factory you plan to call**, follow the reading instructions in `factory-paths.md` to locate the source file and read the live method signatures and nested spec classes.

---

## Step 5: Generate the factory class

Use `factory-template.md` for full structural patterns. Use factory source files from Step 4 for **every** call signature — never a signature copied from `factory-template.md` or `factory-paths.md`, both of which are illustrative and go stale, and never from memory.

**Factory type**: `object` when the inputs are pure data (tokens, strings, counts). `@Singleton internal class` with `@Inject internal constructor(...)` when the factory needs URL construction, localization, or any injected service — an `object` cannot receive injected dependencies. A factory that builds URLs must therefore be a `@Singleton internal class`, inject `UrlFactory.Builder.Provider`, and build the `UrlFactory` lazily at call time rather than storing it as a field:

```kotlin
internal class YourFactory @Inject internal constructor(
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
) {
    fun buildComponent(/* ... */): Component {
        val urlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)
    }
}
```

**All generated code must be fully implemented** — no TODO stubs or placeholder bodies anywhere; every method body must be complete.

**Structure rules** (both patterns):

- `@TagProductArea(ProductArea.X)` matching the product area; `internal` on classes
- Input data as a `data class` in the same file (unless one exists); `private const val` per `componentName`
- Named parameters on all proto constructor and `.copy()` calls
- `jakarta.inject.Inject` / `jakarta.inject.Singleton` (not Guice)
- Multi-component: `if (dataList.isEmpty()) return emptyList()`

**Action wiring**: if no interactive elements were identified in Step 4, omit `onClick` entirely and skip the rest of this section.

If URLs are needed, use `@Singleton internal class` with `UrlFactory.Builder.Provider`; see `factory-template.md` Example 3 for the pattern.

**onClick TODO rule** (applies only when interactive elements exist):

| Factory pattern                                              | grep found UrlFactory method? | Emit TODO? |
| ------------------------------------------------------------ | ----------------------------- | ---------- |
| `@Singleton internal class` with `urlFactoryBuilderProvider` | Yes (file + line recorded)    | No         |
| `@Singleton internal class` with `urlFactoryBuilderProvider` | No / placeholder              | Yes        |
| `object` with interactive elements                           | —                             | Yes        |

An `object` factory cannot construct URLs — it cannot receive `UrlFactory.Builder.Provider`. When the table prescribes a TODO for an `object` factory with interactive elements, say so explicitly in the TODO: wiring the action requires converting the factory to a `@Singleton internal class` (see Example 3 in `factory-template.md`). Never leave an `object` factory with unresolved onClick wiring unflagged.

When a TODO is needed, use `YOUR_HANDLE` (or the user's actual handle from Step 2).

---

## Step 6: Generate the test class

Use `test-template.md` for structural patterns, assertion conventions, and mock-selection rules (including the `UrlFactory.Builder.Provider` exception).

Locate the proto definition using the file path captured in Step 3. If that path is unavailable, run:

```bash
grep -r "message $COMPONENT_TYPE" "$REPO_ROOT/protos/src/main/proto/indigofair/sdui/" --include="*.proto" -l
```

SDUI Component/Tile messages live under `indigofair/sdui/`, not the `slate_*.proto` files. If that
returns nothing, try `"$REPO_ROOT/protos/"` as a last resort.

- **grep unavailable**: stop — ask the user to paste the proto message fields.
- **zero results**: stop — ask to verify the component name or paste the proto block. If the user provides a corrected name, re-run grep immediately.
- **multiple results**: prefer the file whose path contains the snake_case form of the message name; if still ambiguous, ask.

Read the matched file for field definitions and derive all assertion paths from it.

**Core tests**: `empty input returns empty list` (multi-component only), header correctly constructed, cards correctly constructed (use `forEachIndexed`), `onClick navigates to correct URL` (when actions wired).

---

## Step 7: Generate JSON preview

Skip this step when the proto was just added or extended and clients have not
merged renderers for it yet. [visualize-component.md](visualize-component.md) cannot preview a type
clients do not handle. Tell the user a preview is not possible until those
client changes land, then go to Step 8.

Otherwise follow [visualize-component.md](visualize-component.md). Pass: protos from Step 3, Figma-derived mappings from Step 4, and field values matching the Step 6 test class with realistic values (not `example.com` placeholders). Return the JSON unchanged unless the user requests edits.

If preview generation is unavailable, notify the user and proceed to Step 8.

---

## Step 8: Run lint

```bash
./tools/hooks/pre-commit-or-push-hook.sh commit
```

Fix detekt violations only in files created or modified during Steps 5–6. If the hook reports violations in files you did not touch, or fails for reasons unrelated to detekt (e.g. missing environment, unrelated compile errors), note the failure with the hook output and report the task complete without attempting further fixes.

---

## Related workflows

- **[identify-component.md](identify-component.md)**: find an existing proto before generating a factory
- **[define-component.md](define-component.md)**: new Component/Tile proto when identification says Create New or Extend
- **[visualize-component.md](visualize-component.md)**: JSON preview (Step 7)
- **[create-recommender.md](create-recommender.md)**: wire the factory onto a layout surface
