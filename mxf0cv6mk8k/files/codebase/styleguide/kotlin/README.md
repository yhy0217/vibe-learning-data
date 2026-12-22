# Faire Kotlin Style Guide

Unless otherwise specified, we are following the JetBrains Kotlin style guide:

[https://kotlinlang.org/docs/reference/coding-conventions.html](https://kotlinlang.org/docs/reference/coding-conventions.html)

## Navigation

This style guide is organized into focused topics for easier navigation:

### Language Features

- **[Language](language-basics.md)** - Experimental features, null handling, default/named arguments
- **[Types](types.md)** - Stronger types over primitives, typealias, Pair/Triple, casting
- **[Collections](collections.md)** - Collection operations, side-effects, sequences
- **[Scope Functions](scope-functions.md)** - `apply`, `with`, `let` - when and how to use each
- **[Functions and Lambdas](functions-and-lambdas.md)** - forEach, vararg parameters, extension functions, lambda patterns
- **[Formatting](formatting.md)** - Function signatures, trailing commas, long strings, if-statements, takeIf
- **[Control Flow](control-flow.md)** - Early exits, `when` guards, boolean expressions, destructuring, class vs object

### Code Organization

- **[Code Structure](code-structure.md)** - File organization, class/method ordering, parameter ordering
- **[Naming](naming.md)** - Naming conventions for classes, variables, parameters
- **[Comments](../comments.md)** - When and how to write comments

### Framework-Specific

- **[Protos](protos.md)** - Proto definitions, creating instances, enums
- **[Tests](testing.md)** - AssertJ, translations, cache invalidation, test patterns
- **[Jobs and Handlers](jobs-and-handlers.md)** - Job and handler separation, naming, publishing and handling
- **[Logging](logging.md)** - Logging levels and best practices
- **[Dependency Injection (Guice)](dependency-injection.md)** - Guice: constructor vs field injection, typed bindings
- **[Hibernate](hibernate.md)** - Initialization, shadow IDs, equality, editing entities
- **[Emails](emails.md)** - Email template changes and versioning
- **[Setting Usage](settings.md)** - Region availability, feature flags

## Quick Reference

Looking for something specific? Common topics:

- How to handle null values? → [Language](language-basics.md#handling-missing-values)
- When to use `apply`, `with`, or `let`? → [Scope Functions](scope-functions.md)
- How to write extension functions? → [Functions and Lambdas](functions-and-lambdas.md#extension-functions)
- Proto enum best practices? → [Protos](protos.md#proto-enums)
- Test assertion style? → [Testing](testing.md#assertj)
- Hibernate entity patterns? → [Hibernate](hibernate.md)
