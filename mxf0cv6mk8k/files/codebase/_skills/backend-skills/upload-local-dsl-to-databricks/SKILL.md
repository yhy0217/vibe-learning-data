---
name: upload-local-dsl-to-databricks
description: Build the ML feature DSL functions fat jar with Bazel, replace the existing jar used by Databricks `sandbox-aip-dev-cluster`, and run a quick smoke test for newly added DSL functions on the current branch. Use when the user asks to build, install, replace, update, or verify the ML feature DSL jar or asks whether a new DSL function can be registered and executed as a Spark UDF.
paths:
  - ml-feature-dsl/**
metadata:
  id: 38c84711-b6d3-4ca0-b93c-7afb4389680f
  version: 3
  product_area: MACHINE_LEARNING
---

# Upload Local DSL To Databricks

## When To Use

Use this skill when the user asks to:

- build or compile the ML feature DSL jar
- install or replace the jar on `sandbox-aip-dev-cluster`
- verify a new DSL function added on the current branch
- check whether a generated UDF class can be registered and executed
- find the output path for `functions-*.jar`

This skill is for local build plus Databricks sandbox replacement and smoke testing. Do not publish to the release bucket unless the user explicitly asks to publish.

## Known Module Details

- Resolve the current repo root first with `git rev-parse --show-toplevel`
- Bazel target: `//ml-feature-dsl/functions/src/main/kotlin:functions_all_deploy.jar`
- Java 11 toolchain: `//ml-feature-dsl/functions/src/main/kotlin:kotlin_toolchain_java11`
- Version source: `ml-feature-dsl/functions/versions.bzl`
- Default deploy jar path: `<repo-root>/bazel-bin/ml-feature-dsl/functions/src/main/kotlin/functions_all_deploy.jar`
- Cluster jars are still named like `functions-<version>-all.jar`; copy the deploy jar to that filename when replacing
- Target Databricks profile: `datasandbox`
- Target cluster: `sandbox-aip-dev-cluster`

Do not hard-code the jar filename. The filename and full Databricks jar path must be derived from the jar currently attached to `sandbox-aip-dev-cluster`, then reused consistently for the local copy path and overwrite target.

Do not hard-code the repository checkout path either. In some environments the repo is rooted somewhere other than `/home/owner/backend`, so all artifact and module paths under the repo must be derived from the current checkout root.

Prefer the Databricks Python SDK through the FDT interpreter:

```bash
/home/owner/.local/share/uv/tools/fdt/bin/python
```

This environment may not have the standalone `databricks` CLI installed.

## Mandatory Workflow

### 1. Check Databricks access and auth first

Before doing anything else, confirm the Databricks tooling is available and the `datasandbox` profile is authenticated.

Do this before reading build outputs, running Bazel, copying jars, or inspecting git diffs.

Use:

```bash
source "$HOME/.local/bin/env" >/dev/null 2>&1 || true
fdt databricks status
```

Confirm that:

- the FDT environment is available
- the `datasandbox` profile is shown
- the profile is authenticated and usable

If `datasandbox` is not authenticated, stop immediately and ask the user to run:

```bash
fdt databricks auth
```

### 2. Resolve the attached jar path from the AIP cluster

Before building anything, inspect the target cluster and determine the exact jar path it is already configured to use.

Use the Databricks SDK to:

- inspect the cluster's configured libraries
- find the attached jar path for the ML feature DSL jar
- record the full Databricks jar path
- derive the jar filename from that path
- derive the local copy path as `/home/owner/<derived-jar-filename>`

The attached cluster jar path is the source of truth for this workflow.

Expect a path shape similar to:

```text
dbfs:/Volumes/datasandbox_ext_integration/default/custom_jars/functions-<version>-all.jar
```

but do not assume a specific version string.

If the cluster does not have exactly one obvious attached `functions-*-all.jar` path, stop and report what was found instead of guessing.

### 3. Validate remaining local prerequisites

Only after Databricks auth succeeds and the attached jar path is resolved, validate the remaining local prerequisites:

- resolve `REPO_ROOT="$(git rev-parse --show-toplevel)"`
- `"$REPO_ROOT/ml-feature-dsl/functions/versions.bzl"`
- confirm `/home/owner` exists

### 4. Build the jar with the correct task

Use the `run-bazel` skill when running Bazel commands.

Build command:

```bash
bazel build \
  --extra_toolchains=//ml-feature-dsl/functions/src/main/kotlin:kotlin_toolchain_java11 \
  //ml-feature-dsl/functions/src/main/kotlin:functions_all_deploy.jar
```

If the build fails:

- do not guess the jar path
- report the first relevant compiler or task failure
- if the user asked only to build, stop and show the failure
- if the user also asked to fix it, inspect the failing file and retry after fixing it

### 5. Verify and normalize the local jar path

After a successful build, verify the artifact:

```bash
REPO_ROOT="$(git rev-parse --show-toplevel)"
JAR="$REPO_ROOT/bazel-bin/ml-feature-dsl/functions/src/main/kotlin/functions_all_deploy.jar"
ls -la "$JAR"
```

Copy the built jar into the derived local path that matches the filename currently used by the cluster:

```bash
cp "$JAR" "/home/owner/<derived-jar-filename>"
ls -lh "/home/owner/<derived-jar-filename>"
```

Do not upload to the built jar's original filename unless it already matches the cluster-attached filename. The purpose of the local copy step is to normalize the local artifact to the exact filename already expected by the cluster.

### 6. Inspect current library state on the target cluster

Use the Databricks SDK to:

- inspect library status for the target jar path

If the cluster is not configured to use the expected jar path and the user did not ask to change attachment paths, stop and report that mismatch instead of inventing a new attachment.

### 7. Replace the existing jar in Databricks

Upload the local jar to the exact persistent path:

```python
from databricks.sdk import WorkspaceClient

w = WorkspaceClient(profile="datasandbox")
with open(local_jar_path, "rb") as f:
    w.dbfs.upload(
        target_dbfs_jar_path,
        f,
        overwrite=True,
    )
```

Always overwrite the existing shared path rather than inventing a new path unless the user explicitly asks for side-by-side versioning.

### 8. Handle restart and wait logic

Immediately after overwrite, re-read cluster state.

- If the cluster is `RUNNING`, restart it and wait until it is `RUNNING` again.
- If the cluster is `PENDING`, `RESTARTING`, or another startup transition state, do not issue another restart. Wait for the current transition to finish.
- If the cluster is `TERMINATED`:
  - if the user asked only to replace the jar, do not start it automatically
  - if the user also asked to verify the new function, start it because smoke testing requires a running cluster

Use SDK cluster waiters rather than ad hoc sleeps where possible.

For restart or start-after-upload waits, wait at least 15 minutes before giving up unless the SDK reports a terminal failure state earlier.

### 9. Detect newly added DSL functions from the current branch

Determine what changed on the current branch relative to `origin/main`:

```bash
git diff --unified=0 origin/main...HEAD -- "ml-feature-dsl/functions/src/main/kotlin/com/faire/ml_feature_dsl/functions/*.kt"
```

Look for newly added public `@JvmStatic fun` declarations inside `Dsl*Functions.kt`.

If no new function is detected, ask the user which function should be smoke-tested.

If multiple new functions are detected:

- prefer testing all simple scalar functions if practical
- otherwise ask the user which one should be verified first

### 10. Derive the generated UDF class name

The code generator uses these rules:

- source object `DslBooleanFunctions` becomes package suffix `boolean`
- generated package is `com.faire.ml_feature_dsl.udfs.<suffix>`
- generated class name is the function name with the first letter capitalized unless `@JvmName` overrides it

Example pattern:

- source function `<function_name>`
- generated class `com.faire.ml_feature_dsl.udfs.<suffix>.<CapitalizedFunctionName>`

### 11. Run a smoke test on the cluster

Use Databricks command execution against the target cluster in a Python context.

Required checks:

- the UDF can be registered with `spark.udf.registerJavaFunction`
- a simple query invoking the UDF runs successfully

Treat successful `spark.udf.registerJavaFunction(...)` registration plus successful query execution as the source of truth for smoke testing.

Do not rely on `spark._jvm.java.lang.Class.forName(...)` as a standalone pre-check. In Databricks command execution contexts it can produce false negatives even when Spark can still register and execute the UDF successfully.

For simple scalar functions, use a happy-path literal invocation and prefer asserting an exact result when it is obvious.

Example smoke test pattern:

```python
from databricks.sdk import WorkspaceClient
from databricks.sdk.service.compute import Language
from pyspark.sql.types import DoubleType

w = WorkspaceClient(profile="datasandbox")
ctx = w.command_execution.create_and_wait(
    cluster_id=cluster_id,
    language=Language.PYTHON,
)

command = """
from pyspark.sql.types import DoubleType

class_name = "<generated_udf_class_name>"
spark.udf.registerJavaFunction("<smoke_udf_name>", class_name, DoubleType())
result = spark.sql("SELECT <smoke_udf_name>(<literal_args>) AS value").collect()[0]["value"]
print({"class_name": class_name, "value": result})
assert result == <expected_value>
"""

resp = w.command_execution.execute_and_wait(
    cluster_id=cluster_id,
    context_id=ctx.id,
    language=Language.PYTHON,
    command=command,
)
```

Success criteria for the command:

- `resp.status` is finished rather than error
- `resp.results.summary` does not report a failure
- the printed output or returned data confirms registration and execution

Always destroy the execution context after the test.

For a concrete worked example, see `EXAMPLES.md`.

### 12. Re-check library and cluster state

After the smoke test:

- confirm the target file still exists at the derived `target_dbfs_jar_path`
- re-check cluster state
- re-check library status for the target jar

If the cluster is `RUNNING` but the library status is still failed, pending forever, or otherwise unhealthy, call that out explicitly instead of assuming success.

## Stop Conditions

Stop and report clearly if:

- Databricks auth is missing
- the jar build fails
- the local jar file does not exist
- the target cluster cannot be found
- the target cluster is attached to a different jar path and the user did not ask to change it
- the cluster reaches `RUNNING` but the smoke test cannot load or register the generated class

## Output Format

Return a concise summary containing:

- Databricks auth/access status
- build status
- local jar path used
- derived jar filename
- target cluster id
- target Databricks jar path
- whether overwrite succeeded
- whether restart or start was executed, skipped, or unnecessary
- current cluster state
- current library status
- function name tested
- generated UDF class name tested
- whether registration succeeded
- whether execution succeeded and what result was observed

## Command Notes

- Build `//ml-feature-dsl/functions/src/main/kotlin:functions_all_deploy.jar` with `--extra_toolchains=//ml-feature-dsl/functions/src/main/kotlin:kotlin_toolchain_java11`
- Use the repo root as the working directory
- Derive repo-local paths from `git rev-parse --show-toplevel` rather than assuming a checkout path such as `/home/owner/backend`
- Prefer the FDT Python interpreter because it already has the Databricks SDK
- Always check Databricks auth/access first and resolve the cluster-attached jar path before local build work
- Wait at least 15 minutes for restart or post-upload cluster startup before treating it as failed, unless Databricks reports a terminal failure state earlier
- Treat the cluster-attached jar path as the source of truth for the filename and DBFS target path
- Always overwrite the existing jar path rather than inventing a new one
- Only skip starting a terminated cluster when the user did not ask for smoke testing

## Examples

See `EXAMPLES.md` in this skill directory for worked examples and expected behavior.
