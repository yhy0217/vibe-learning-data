---
name: languages-python
description: >
  Python development conventions for type safety, structured logging, error handling, and code
  clarity. Use this skill (not just built-in Python knowledge) whenever the task involves
  Faire-specific Python patterns. Trigger for phrases like "review my Python code", "add type
  hints", "set up Python logging", "should I use dataclass or TypedDict", "how should I handle
  this error", "what logging library should I use", "write a Python class for", or any request to
  write, refactor, or review Python code in a Faire repo.
metadata:
  product_area: AI_PLATFORM
  default_install: true
---

# Python Development Conventions

Durable Python conventions for type safety, structured logging, error handling, and code clarity.
These apply broadly across all Python codebases at Faire (Python 3.11+).

## Type Safety

### Prefer strong types over `dict`

- Use `dataclass`, `@dataclass(frozen=True)`, or `TypedDict` for structured data instead of raw
  `dict`.
- Use Pydantic `BaseModel` when you need runtime validation (config, API models, external input).
- Use `TypedDict` for structured output shapes used in one place — you don't need a full `dataclass`
  for a single-use output definition.
- Reserve `dict` for truly dynamic or unknown key sets.

### Use modern type annotation syntax

- Prefer `str | None` over `Optional[str]`, `list[str]` over `List[str]`, `dict[str, str]` over
  `Dict`.
- Always annotate return types on functions and methods.
- Avoid `Any` unless the data is genuinely arbitrary (e.g., raw JSON blobs). Use specific types
  everywhere else.

### Use `Enum` for categorical values

- Prefer `enum.Enum` or `enum.StrEnum` over raw strings for fixed sets of values.
- This enables static analysis and prevents typo bugs.

### Avoid `getattr()` and redundant checks after type narrowing

- After `isinstance()` or another type check, access attributes directly on the narrowed type.
- Using `getattr()` after narrowing defeats the purpose of the type check.
- Don't re-check `isinstance()` on a value already known to be the correct type from a prior check.

## Logging

### Use structured logging — avoid `print()`

- Always use the `logging` module (or `faire_logging` in services), never `print()` for log output.
- With `faire_logging`: pass context as keyword arguments — `logger.info("message", key=value)`.
- With stdlib `logging`: use the `extra` parameter —
  `logger.info("message", extra={"key": value})`.
- Never use positional `%`-style formatting: `logger.info("message %s", value)`.
- Services sending logs to Datadog should configure JSON-formatted output. Scripts may use
  plaintext.

### Capture stack traces with the right log method

- In `except` blocks: use `logger.exception("message")` — logs at ERROR with the full stack trace
  automatically.
- For non-error flows where a trace is still useful: use
  `logger.warning("message", exc_info=True)`.
- Do not use `logger.error()` with manual traceback formatting.

### Truncate large text content in logs and records

- Truncate free-text blobs to a reasonable limit (e.g., 1024 chars) before logging or recording.
- Record structured data (JSON/dict blobs) in full — truncation applies to unstructured text only.

## Error Handling

### Validate early, fail fast

- Verify access, permissions, and preconditions at construction time (e.g., in `__init__`).
- Do not defer validation to the end of execution or inside methods called much later.

### Propagate errors — don't silently swallow exceptions

- If an operation fails and the caller depends on its result, re-raise or return an error.
- Bare `except: pass` and `except Exception as e: logger.error(...)` without re-raise are
  anti-patterns.
- Use `logger.exception()` to log the trace, then re-raise if the caller needs to know.

## Code Clarity

### Inject dependencies, don't recompute

- Pass values (e.g., `sys.argv`, config objects) into constructors rather than re-reading them
  inside methods.
- Methods should operate on already-resolved values.

### Remove unnecessary defaults

- If a parameter is always specified at every call site, remove its default value.
- Defaults should only exist when callers genuinely omit the argument.

### Remove unnecessary conditionals

- Do not guard code paths that will always execute.
- Dead conditionals obscure intent without providing value.

### Write comments for complex logic, not obvious steps

- Inline comments that narrate straightforward code are noise — they add maintenance burden without
  clarity benefit.
- Inline comments are valuable for genuinely complex logic (e.g., non-obvious algorithmic
  decisions, subtle edge cases).
- Prefer docstrings that document inputs, outputs, and behavior over step-by-step narration of the
  implementation.

## Project Structure

### Use `uv` for package management — not Poetry

- Prefer `uv` over `poetry` for all new Python projects. `uv` is significantly faster, fully
  PEP-compliant, and is the direction newer Faire repos (e.g., backend ai-tools, flare-host) have
  already adopted.
- Use `pyproject.toml` with `hatchling` as the build backend:

  ```toml
  [build-system]
  requires = ["hatchling"]
  build-backend = "hatchling.build"
  ```

- Common `uv` commands:
  - `uv venv` — create a virtual environment
  - `uv sync` — install all dependencies from the lockfile
  - `uv add <package>` — add a dependency and update `uv.lock`
  - `uv run <script>` — run a script inside the managed environment
- Existing repos that still use Poetry should migrate to `uv` when it's practical to do so; do
  not introduce Poetry into new projects.

### Use `pathlib.Path` over `os.path`

- Prefer `from pathlib import Path` for all file system operations.
- Use `/` operator for path joining: `base_dir / "subdir" / "file.py"`.

### Use absolute imports

- Prefer `from mypackage.module import thing` over relative `from ..module import thing`.

### Always import at the file level — no local imports

- Place all `import` statements at the top of the file, not inside functions, methods, or
  conditionals.
- Local imports (imports inside a function body) hide dependencies, slow down call sites on
  repeated invocation, and make refactoring harder.
- Conditional imports are acceptable **only** when a dependency is genuinely optional (i.e., the
  package may not be installed at all in some deployment contexts). Do not use a conditional import
  to paper over a misconfigured test environment or to avoid circular imports that should be
  resolved structurally.

  ```python
  # Good — optional dependency that may not be installed
  try:
      import boto3
  except ImportError:
      boto3 = None  # type: ignore[assignment]

  # Bad — hiding a required import inside a function
  def process():
      import json  # noqa: PLC0415 — don't do this
      return json.dumps({})
  ```

### Use `faire_api` for protobuf types

- Always import protobuf-generated message types from `faire_api` — never reference raw generated
  proto files directly or vendor proto outputs into your own package.
- `faire_api` is the canonical, versioned source for all internal Faire protobuf definitions.

  ```python
  # Good
  from faire_api.brand.v1 import brand_pb2

  # Bad — referencing generated files directly
  from generated.brand_pb2 import Brand
  ```

### Follow Google docstring convention

- Use Google-style docstrings with `Args:`, `Returns:`, `Raises:` sections.
- Include module-level docstrings describing the module's purpose.

## Testing

### Use pytest with fixtures

- Use `@pytest.fixture` for test setup/teardown, not `setUp`/`tearDown` methods.
- Use `@pytest.mark.asyncio` (or `asyncio_mode = "auto"`) for async tests.
- Name test files `test_*.py` and test functions `test_*`.

### Add integration tests for critical happy paths

- Unit tests alone are not sufficient for critical workflows. Add integration tests for the key
  happy paths of important features.
- Integration tests should be narrow in scope — test one happy path end-to-end, not every edge
  case.
- Mark integration tests with `@pytest.mark.integration` and keep them runnable locally before
  adding to CI.

### Prefer existing libraries over new code

- Before writing a new utility, check if an internal Faire library or well-known package already
  solves the problem.
- Common internal libraries: `faire_logging`, `faire_ds_vendor`, `faire_snowflake_client`,
  `faire_api`.
