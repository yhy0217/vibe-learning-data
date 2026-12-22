# Hibernate

## Initialization

Don't perform any work as part of default db entity initialization. This is important
because it slows down fetching existing entities since we end up doing extra work to
initialize the properties and immediately replace the values with the data from the
database.

```kotlin
// Good
class DbPerson : DbExposedEntity<PERSON> {
  override lateinit var token: Token<PERSON>

  // Non-default constructor isn't called by hibernate so this is safe
  internal constructor(name: String) {
    token = Token.generate(PERSON)
    ...
  }
}

// Bad - Property is unnecessarily re-computed prior to being populated by hibernate when fetching an entity
override var token: Token<PERSON> = Token.generate(PERSON)

// Bad - Hibernate calls the default constructor prior to populating the properties when fetching an entity
constructor() {
  token = Token.generate(PERSON)
}

// Bad - Init block is called by all constructors including the default constructor which
//       hibernate uses when fetching an entity
init {
  token = Token.generate(PERSON)
}
```

## Top-level Annotations

When creating a new db entity for a table on the backend, only apply the table name to
the `@Table` annotation. This makes it much more obvious you are working with the ORM
and not performing a direct SQL query.

```kotlin
// Good
@Entity
@Table(name = "census_data")
class DbPerson : DbExposedEntity<PERSON> {
  override lateinit var token: Token<PERSON>

  internal constructor(name: String) { ... }
  ...
}

// Bad - this insinuates that the name alias should be used as a reference to the entity
//       in a JPQL query, rather than the default class name.
@Entity(name = "census_data")
@Table(name = "census_data")
class DbPerson : DbExposedEntity<PERSON> {
  override lateinit var token: Token<PERSON>

  internal constructor(name: String) { ... }
  ...
}
```

## Timestamps

When a table has `created_at` and `updated_at` columns, the entity extends `DbTimestampedEntity`
instead of declaring them itself. `UpdateTimestampListener` sets both on insert and moves
`updatedAt` whenever Hibernate writes the row, so creation and update code never takes a `now`
parameter to set them.

`updatedAt` is row bookkeeping: it moves when any column changes and does not move when nothing
does. When the domain needs a "last changed" value with different rules, such as a marker that
must move on every accepted save even when the value is unchanged, or that only one column's
changes should move, add a dedicated column and set it in the domain method. Do not drop
`DbTimestampedEntity` to repurpose `updatedAt`.

```kotlin
// Good
@Entity
@Table(name = "search_preferences")
class DbSearchPreferences : DbTimestampedEntity {
  internal constructor(...) : super() { ... }

  @Column
  var stickyFiltersUpdatedAt: DateTime? = null
    protected set

  fun saveStickyFiltersEnabled(enabled: Boolean, savedAt: DateTime) {
    stickyFiltersEnabled = enabled
    stickyFiltersUpdatedAt = savedAt
  }
}

// Bad - re-implements the timestamps and overloads updatedAt as a domain marker
@Entity
@Table(name = "sticky_search_filters_preferences")
class DbStickySearchFiltersPreference : DbEntity {
  @Column(updatable = false)
  lateinit var createdAt: DateTime

  @Column
  lateinit var updatedAt: DateTime

  fun update(enabled: Boolean, now: DateTime) {
    stickyFiltersEnabled = enabled
    updatedAt = now
  }
}
```

## Factories

Create new entities through a nested `object Factory`, not a `companion object`. The factory
takes the `WriteSession`, builds the entity through a constructor, and returns `session.save(...)`.

Pass every value known at creation time through an entity constructor, with
required parameters unless a parameter has a meaningful default. Don't construct a bare entity
and then assign its `var`s: a caller can forget a field, the result depends on whether a value is
assigned before or after `session.save`/flush, and insert listeners and events can see property
defaults instead of the real values. Setters remain the way to edit an existing entity.

Declare only that constructor. Don't write a no-argument constructor: the Kotlin no-arg compiler
plugin generates the one Hibernate needs, and Kotlin code can't call it, so no one can build a bare
entity. That generated constructor skips property initializers, so don't rely on an initializer for
a field Hibernate doesn't load, such as a `@Transient` one. When the entity has a `Factory`, make
the constructor `internal`, so other modules create the entity only through the factory.

Detekt enforces both rules for entities that have a `Factory`. `EntityFactoryShouldUseConstructor`
flags a `Factory` that builds a bare entity and then assigns its fields or calls `apply`/`also` on
it. `EntityConstructorsShouldBeInternal` flags a public constructor on a public entity with a
`Factory`. Construction outside the `Factory`, and entities without one, are left to review.

```kotlin
// Good
class DbWidget : DbTimestampedEntity {
  internal constructor(dbOwner: DbOwner, name: String, orderIndex: Int) : super() {
    id = Id.generate()
    owner = dbOwner
    this.name = name
    this.orderIndex = orderIndex
  }

  object Factory {
    fun create(session: WriteSession, dbOwner: DbOwner, name: String): DbWidget {
      return session.save(
        DbWidget(
          dbOwner = dbOwner,
          name = name,
          orderIndex = nextOrderIndex(session, dbOwner),
        ),
      )
    }
  }
}

// Bad - fields assigned around save are easy to miss, and `name` is still its default at insert
object Factory {
  fun create(session: WriteSession, dbOwner: DbOwner, name: String): DbWidget {
    val dbWidget = DbWidget()
    dbWidget.owner = dbOwner
    dbWidget.orderIndex = nextOrderIndex(session, dbOwner)
    session.save(dbWidget)
    dbWidget.name = name
    return dbWidget
  }
}

// Bad - public constructors let callers skip the factory, and the no-argument one builds a bare entity
class DbWidget() : DbTimestampedEntity() {
  constructor(dbOwner: DbOwner, name: String, orderIndex: Int) : this() { ... }

  object Factory { ... }
}

// Bad - companion factory
class DbWidget : DbTimestampedEntity {
  internal constructor(name: String) : super() {
    this.name = name
  }

  companion object {
    fun create(name: String): DbWidget = DbWidget(name = name)
  }
}
```

Existing entities with companion factories do not need to be migrated.

## Avoid the "Shadow Id" anti-pattern

Hibernate accepts two ways of mapping relationships between entities: via Id, or via a reference to the entity itself:

```kotlin
  // via id (bad)
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn
  var retailerId: Id<DbRetailer>? = null

  // via entity (good)
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn
  var retailer: DbRetailer? = null
```

Both will create the same column `retailer_id`; Hibernate allows you to declare either or both.

However, declaring the `Id<DbEntity>` is useless, because:

- in Kotlin code, you can always do `retailer.id`. This will not trigger a proxy fetch for
  lazy entities because the `id` is always present.
- in Hibernate queries, you can do `retailer.id` (instead of `retailerId`) without creating
  an alias. If you do not create an alias, the extra join will not be added.

So always map relationships via entity, and via entity only (do not add the "shadow" id).

## Equality Checking

When checking if two dbEntities reference the same database entity, we must always check their primary keys for equality:

```kotlin
// Good
if (dbEntity1.id == dbEntity2.id) return

// Bad - Always check id for consistent style.  This can also cause unnecessary database
//       trips if these are referenced entities that are lazily loaded (or become lazy in the future)
if (dbEntity1.token == dbEntity2.token) return

// Bad - This should never be used as it can fail in complex scenarios that are difficult
//       to spot and debug (eg. cache refresh, composite keys, multiple sessions, etc.)
if (dbEntity1 == dbEntity2) return
```

## Editing Entities

When editing a db entity, always explicitly call session.update(...) after you're done
making changes so that the parent entities get updated. This prevents caches that
store parent entities from becoming stale. This also applies when editing entities
that don't have parent entities as it's possible for the structure to be updated to
have parent entities in the future and that would introduce defects that are
difficult to track down.

```kotlin
// Good
val person = transactor.callPrimary { session ->
  val dbPerson = PersonQueries.findByToken(session, personToken)
  dbPerson.name = updatedName
  dbPerson.salary = updatedSalary

  session.update(dbPerson) // Required even if DbPerson doesn't currently have parent entities
  wireAdapter.toWire(dbPerson)
}

// Bad - Always explicitly call session.update so that parent entities get updated
val person = transactor.callPrimary { session ->
  val dbPerson = PersonQueries.findByToken(session, personToken)
  dbPerson.name = updatedName

  wireAdapter.toWire(dbPerson)
}
```

## Do not generate ids in the default constructor

When hibernate is loading a bunch of entities from the database, it'll instantiate empty
instances of the class to hold the data loaded from the database. If during the
default construction of those empty instances we call functions that have locking
(like Id.generate's use of the random number generator), we end up with a bunch of
contention. Typically the answer is to just init the id in a non-default
constructor or a factory.create method, since hibernate won't use those. However,
for DbReplicatedEntity, the framework (ReplicatedEntityEventConsumer, etc) will
also instantiate an instance when storing a new row for a replicated entity, so
overriding the init method lets us do extra, non-default, work when initializing a
new object.

```kotlin
// Bad - direct initialization
class DbA: DbEntity {
  @javax.persistence.Id
  override lateinit var id: Id<DbA> = Id.generate()
    protected set
}

// Bad - init block
init {
  this.id = generate()
}

// Bad - default constructor
constructor() {
  this.foo = Id.generate()
}

// Good -- for non-replicated entities, generate the id in the non-default constructor
// (see Factories)
internal constructor(name: String) {
  id = Id.generate()
  this.name = name
}

// Good -- replicated entities
// Override DbReplicatedEntity.initialize
override fun initialize(session: WriteSession, event: FooEvent) {
  id = Id.generate()
}
```
