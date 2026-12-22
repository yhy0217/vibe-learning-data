# Collection Operations

## Side-effects with streaming functions

When using a collection operations such as `filter`, `map`, `flatMap`, etc., there should not be any side-effects.

```kotlin
// Good. The transformation creates new objects and does not modify the state of the system.
val brandProtos = dbBrands.map { it.toWire(wireAdapter) }

// Bad. The database is being modified inside the map statement. It would be better to use a loop.
val updatedBrandProtos = dbBrands.map { dbBrand ->
    dbBrand.name = "Foo"
    session.update(dbBrand)
    wireAdapter.toWire(dbBrand)
}
```

## asSequence

Whenever you chain three or more sequence-compatible operations (such as `filter`, `map`,
or `flatMap`) on a collection, convert it to a `Sequence` first. Collection operations
create a new copied collection for each operation, which is much less efficient than using
a `Sequence` that applies the changes into a single result collection.

```kotlin
// Good. Three or more operations on a collection are converted to a Sequence first.
val filteredDinosaurAncestorNames = dinosaurs.asSequence()
    .filter { it.diet == HUMAN }
    .flatMap { it.subSpecies }
    .map { it.name }
    .toList()

// Bad. Three chained operations create a new collection at each step.
val filteredDinosaurAncestorNames = dinosaurs
    .filter { it.diet == HUMAN }
    .flatMap { it.subSpecies }
    .map { it.name }

// Okay. Two operations do not require converting to a Sequence.
val manEatingDinosaurNames = dinosaurs
    .filter { it.diet == HUMAN }
    .map { it.name }

// Okay. Each operation is stateful for Sequences so there is no benefit to using a Sequence.
val distinctSortedDinosaurs = dinosaurs
    .distinct()
    .sortedBy { it.name }
```
