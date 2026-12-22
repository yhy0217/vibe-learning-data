# Dependency Injection (Guice)

## Constructor vs field injection

### Constructor Injection

```kotlin
@Singleton
internal class ConstructorInjectionExample @Inject constructor(
    private val settings: Settings,
) {
  // rest of class
}
```

### Field Injection

```kotlin
@Singleton
internal class FieldInjectionExample {
  @Inject
  private lateinit var settings: Settings
  // rest of class
}
```

We prefer constructor injection in all cases except the following:

1. **Test classes**: All tests classes should use field injection

```kotlin
internal class ExampleTest {
  @get:Rule
  val rule = FaireBackendTestRule()

  @Inject
  private lateinit var clock: TestClock
}
```

Historically we also preferred field injection in abstract classes so that sub-classes
wouldn't need to explicitly inject members that only the super class used, keeping
sub-class constructors cleaner.

However, we found that this made constructing classes for unit tests more difficult so we
now prefer constructor injection for abstract classes too. You may still encounter
abstract classes in the codebase that utilize field injection. These should be
considered legacy and new classes should adhere to the updated guidance of using
constructor injection.

## Refactoring injected classes

When removing dependencies from an existing `@Singleton` class, keep the class and its `@Inject`
constructor even if the constructor becomes empty. Convert it to an `object` only if changing how
callers obtain it is part of the refactor.

## Typed bindings over `@Named` string markers

Prefer `@Qualifier` annotations, typed bindings, or Guice multibindings (`multibind<T>()`) over
`@Named("...")` / `Names.named("...")` string keys — especially never bind a `@Named("SomeModule")`
`Boolean` or `String` marker just so a test or caller can check whether a module was installed.
Assert on the real typed binding or multibinding entry the module contributes instead (for example,
checking `Set<AccessAnnotationEntry>` or `Set<NetworkInterceptor.Factory>`).
