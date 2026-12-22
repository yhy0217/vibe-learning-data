# Setting Usage

## Setting Type Parameters

**IMPORTANT:** All new setting definitions must use **primitive types**, **proto messages**,
or **collections of primitives/protos** only.

**Applies to ALL setting types:**

- `ConfigurationSetting` (long-lived production settings)
- `FeatureToggleSetting` (short-lived feature flags)
- `ExperimentSetting` (A/B test configurations)

### ✅ Allowed Types

```kotlin
// Primitives
object MY_SETTING : ConfigurationSetting<String>()
object MAX_RETRIES : ConfigurationSetting<Int>()
object ENABLED : FeatureToggleSetting<Boolean>()
object VARIANT_CONFIG : ExperimentSetting<String>()

// Proto messages (extends com.squareup.wire.Message)
object MY_SETTING : ConfigurationSetting<MySettingProto>()
object MY_FEATURE : FeatureToggleSetting<MyFeatureProto>()
object MY_EXPERIMENT : ExperimentSetting<MyExperimentProto>()

// Collections of primitives (List, Set, Map with primitive keys/values)
object STRING_LIST : ConfigurationSetting<List<String>>()  // ✅ ALLOWED
object INT_SET : ConfigurationSetting<Set<Int>>()  // ✅ ALLOWED
object STRING_TO_LONG_MAP : ConfigurationSetting<Map<String, Long>>()  // ✅ ALLOWED
object INT_TO_BOOL_MAP : ConfigurationSetting<Map<Int, Boolean>>()  // ✅ ALLOWED

// Collections of protos (List, Set, Map with primitive keys and proto values)
object PROTO_LIST : ConfigurationSetting<List<MyProto>>()  // ✅ ALLOWED
object PROTO_SET : ConfigurationSetting<Set<MyProto>>()  // ✅ ALLOWED
object STRING_TO_PROTO_MAP : ConfigurationSetting<Map<String, MyProto>>()  // ✅ ALLOWED
object LONG_TO_PROTO_MAP : ConfigurationSetting<Map<Long, MyProto>>()  // ✅ ALLOWED
```

### ❌ Prohibited Types

```kotlin
// Concrete collection implementations - FORBIDDEN
object BAD : ConfigurationSetting<ArrayList<String>>()  // ❌ FORBIDDEN - use List<String>
object BAD : ConfigurationSetting<HashSet<Int>>()  // ❌ FORBIDDEN - use Set<Int>
object BAD : ConfigurationSetting<HashMap<String, Long>>()  // ❌ FORBIDDEN - use Map<String, Long>
object BAD : ConfigurationSetting<TreeSet<String>>()  // ❌ FORBIDDEN - use Set<String>
object BAD : ConfigurationSetting<TreeMap<String, Int>>()  // ❌ FORBIDDEN - use Map<String, Int>

// Maps with proto or custom keys - FORBIDDEN (only primitive keys allowed)
object BAD : ConfigurationSetting<Map<MyProto, String>>()  // ❌ FORBIDDEN - proto keys not allowed
object BAD : ConfigurationSetting<Map<MyEnum, Int>>()  // ❌ FORBIDDEN - enum keys not allowed

// Collections with non-primitive, non-proto elements - FORBIDDEN
object BAD : ConfigurationSetting<List<MyDataClass>>()  // ❌ FORBIDDEN
object BAD : ConfigurationSetting<Set<MyEnum>>()  // ❌ FORBIDDEN (unless MyEnum is a proto enum)
object BAD : ConfigurationSetting<Map<String, MyDataClass>>()  // ❌ FORBIDDEN

// Data classes, enums, or other complex types - FORBIDDEN
object BAD : ConfigurationSetting<MyDataClass>()  // ❌ FORBIDDEN
object BAD : ConfigurationSetting<MyEnum>()  // ❌ FORBIDDEN (unless proto enum)
```

### Why This Matters

- **Proto messages** are strongly typed, version-safe, and support schema evolution
- **Collections of primitives/protos** (List, Set, Map) are type-safe when properly parameterized with interface types
- **Concrete implementations** (TreeSet, HashMap, etc.) and **data classes** use GSON serialization, which is:
  - Not type-safe (runtime errors possible)
  - Not version-safe (breaking changes on deploy)

## Region availability

Always use a configuration or feature flag setting rather than hard-coding availability
of any functionality or feature to a particular region. Note that you can always use a
country code as a setting identifier.

```kotlin
// Good
val experimentId = ...
val shouldShowBanner = settings.get(experimentId, InternationalSetting.MY_BANNER_FEATURE)

// Bad
val BANNER_COUNTRIES = setOf(Country.USA, Country.CAN)
val shouldShowBanner = retailer.country in BANNER_COUNTRIES
```
