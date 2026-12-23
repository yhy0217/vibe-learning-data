# Upload Local DSL To Databricks Examples

## Example 1

User request:

```text
Build the jar, replace the AIP cluster jar, and verify my new DSL function works.
```

Expected behavior:

- confirm Databricks auth for `datasandbox`
- read the currently attached DSL jar path from the cluster
- run `bazel build --extra_toolchains=//ml-feature-dsl/functions/src/main/kotlin:kotlin_toolchain_java11 //ml-feature-dsl/functions/src/main/kotlin:functions_all_deploy.jar`
- copy the built jar to `/home/owner/<derived-jar-filename>`
- overwrite the exact Databricks jar path already attached to the cluster
- restart or start the cluster only when needed for replacement verification
- detect the new function from the current branch
- register the generated UDF class on the cluster
- execute a simple query and report the observed result

Concrete example using `booleanToDouble2`:

- assume the current branch adds `booleanToDouble2` in `DslBooleanFunctions`
- derive the generated class name as `com.faire.ml_feature_dsl.udfs.boolean.BooleanToDouble2`
- register that class as a Spark SQL UDF on `sandbox-aip-dev-cluster`
- run a simple query such as `SELECT boolean_to_double2_smoke(true) AS value`
- confirm the query succeeds and returns the expected value

Representative smoke test:

```python
from pyspark.sql.types import DoubleType

class_name = "com.faire.ml_feature_dsl.udfs.boolean.BooleanToDouble2"
spark.udf.registerJavaFunction("boolean_to_double2_smoke", class_name, DoubleType())
result = spark.sql("SELECT boolean_to_double2_smoke(true) AS value").collect()[0]["value"]
print({"class_name": class_name, "value": result})
assert result == 0.0
```

What this proves:

- Spark can register the Java UDF successfully
- the function executes end to end instead of only loading by name
- the generated UDF class name was derived correctly
- the uploaded jar is usable by Spark on the cluster

Important note:

- do not require `spark._jvm.java.lang.Class.forName(class_name)` to pass before registration
- on Databricks command execution, `Class.forName(...)` can fail even when `spark.udf.registerJavaFunction(...)` and the query itself succeed
