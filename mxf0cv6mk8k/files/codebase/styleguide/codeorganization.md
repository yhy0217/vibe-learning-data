# Faire Backend Code Organization Guidelines

We recognize that not all of the current code conforms to these guidelines, and we do not
plan to rewrite code simply to conform to these guidelines unless there is another
benefit to doing so, but we do recommend following the "boy scout rule" (leave the
code in a better state than how you found it) for areas that you touch (as long as
you follow best practices for code review to keep refactoring without functionality
changes separate from functionality changes). We also recognize that these guidelines
may evolve as new use cases emerge.

Throughout the codebase, there should be “layers” of code:

1. Interface (REST API endpoints, job handlers, tasks, RPC services, command-line)
1. Service layer (or business logic layer)
1. Data fetching layer (query classes & DB entities)

Injecting should mostly happen in one direction. Classes should not inject other classes
from "higher layers." Even if a particular layer might start out "very small," we
still want to maintain this layer structure across the codebase.

Utility functions that can be reused across any layer of the codebase for string
manipulation or arithmetic are not strictly part of this layer structure and can be
excluded from the discussion that follows.

![Diagram showing the layered architecture with Interface layer at the top, Service layer in the middle, and Data fetching layer at the bottom](https://user-images.githubusercontent.com/41875385/115913984-2ddb6e80-a426-11eb-9e51-5b00d5a31c6c.png)

## Interface (REST API endpoints, job handlers, tasks)

- In general terms, interfaces should:

  - Deal with protocol specific details, such as authorization authentication
    accounting (AAA) and collecting input
  - Delegate functionality to the service layer
  - Transform output based on the interface type

- API classes should contain no business logic. Most API endpoints should have a fairly
  basic structure that consists of some or all of these parts:

  - validate permissions
  - validate fields on the request protos and assign defaults where missing. Prefer
    using the input validation framework (`@EnableInputValidation`) with
    proto field annotations (see `styleguide/kotlin/protos.md`) over manual validation
    for standard checks like required fields, string length, collection size, and
    format validation. Note that some validation requires a database transaction so
    that part of the validation will be performed by the service layer.
  - delegate functionality to the service layer
  - adapt data into response protos

- Other classes should not inject API classes or call functions from API classes.

- API classes should never start database transactions as those should be created in the service layer.

- Similarly, job handler or task functions should not be called from outside job handlers or tasks.

- Job handlers or tasks are a middle ground between API endpoints and services. Ideally,
  the task or handler would select the entities to be operated on and then call
  services to perform an action on those entities. If the action being performed is
  both simple and unique (only needed by this task) then feel free to perform that
  directly inside the task. Tasks & handlers don't have the same requirements as API
  endpoints; otherwise, we would create unnecessary extra layers where the work of the
  task becomes a one-liner which delegates to a unique service per task so that
  effectively takes the place of the task.

- Request protos should only exist in the API layer. For example, the API endpoint
  should be responsible for unpacking a proto like `UpdateProductRequest` into
  `Product` and other fields. (The reason we do not say the same about response
  protos is that it's often just more practical to assemble the response in the
  service layer rather than introducing a somewhat duplicative data class to represent
  the same fields.)

- Let the client opt in to new behavior. When a feature only applies to clients that support it, the
  supporting client signals it by sending a new request field, and the server acts only when that field is
  present. Older clients never send it and keep today's behavior, so the feature needs no minimum-app-version
  setting. This also covers new server-sent output, such as an SDUI action older apps cannot handle: return
  it only in response to a request that carried the opt-in signal. Reserve minimum-app-version settings for
  behavior that the server must change without any signal from the client.

- Do not add an endpoint whose only job is to prepare data that the client then sends on its next request.
  Accept the data on the request that uses it and apply it there; the extra endpoint adds a round trip, a
  proto contract, and client code for no gain.

- Classes such as `RequestInformationProvider` and `JsonSubmittedFields` which reference
  constructs specific to API requests should not be used outside of the API layer.
  (See note about `SessionDataProvider` in "Other Notes" section below.) Any values
  needed from the requests should be unwrapped and passed to the service layer.

## Service Layer

- The service layer is the largest part of the codebase because it is the "everything
  in between layer."

- Specifically, any code that aggregates entities, performs calculations on top of
  fields, calls external services, applies large blocks of rules to determine
  behavior, and more are all part of the service layer.

- Functions parameters in the service layer should:

  - Never be request protos
  - Use non-null types for values that should always be specified
  - Be as strongly typed as possible (`Token<BRAND>` instead of `String`)
  - Use a data class with strong types when the request contains nested protos (eg.
    request proto contains nested messages)

- Function return types should be as strongly typed as possible (`Token<BRAND>` instead
  of `String`), this includes using types with strongly typed fields. That is,
  service layer functions should not return protos because they are not strongly typed
  as our protos must use `optional` and nullalble fields.

- Avoid overly vague names. Avoid massive classes that become a dumping ground for all
  of the logic related to a feature.

- Services should have singular (not plural) names (e.g. `RetailerService` not
  `RetailersService`).

- Use descriptive names (e.g. `*Adapter` or `*Validator`).

  - `*Validator`: only validates an object
  - `*Adapter`: adapts from one interface to another ([Adapter pattern](https://en.wikipedia.org/wiki/Adapter_pattern))
  - `*Converter`: We also use a standard of Converter when converting from one data
    model to another in our integrations.
  - `*Provider`: Guice provider or external data provider (DataProvider,
    EmailDataProvider)
  - `*Factory`: used mostly for DbEntities, eg DbProductFactory. Creates a DbProduct
    given the fields provided (see [Factory Method Pattern](https://en.wikipedia.org/wiki/Factory_method_pattern))
  - `*Generator`: takes in some instructions and creates (normally a sequence) of
    elements. It can create a single element as well, for example, each
    DiscountGenerator creates a single discount.

- Make sure the English meaning of the word accurately represents the entity. For
  example, a `Validator` should only be validating and not generating discounts
  otherwise it would be a `Generator` instead.

- Classes ending in `*Service` or `*Utils` or `*Manager` should be split to have public
  functions with classes describing the one action verby thing they do. The only
  exception is the new `*CRUDService` pattern (see next point). For example,
  `RetailerCustomerService` should be split into:

  - `RetailerCustomerInviter`
  - `RetailerCustomerInvitationSender`
  - `RetailerCustomerRemover`

- If a service is only doing create, read, update, and delete (CRUD) operations, you
  should name it with `*CRUDService`, e.g. `RetailerBoardCRUDService`. However, it
  should not be expanded to contain anything beyond CRUD functions.

- The name should only end in `Manager` if it actually manages the lifecycle of an
  entity. For example, If you request a connection and it decides to either re-use an
  existing one or create a new connection then that would be a `ConnectionManager`.
  However, if you tell it to create an entity then it no longer controls the life
  cycle since you're telling it exactly what to do so that would NOT be a `Manager`.

- DB entity factories (which create DB entities) are part of the service layer.
  Functions that update or delete DB entities are also part of the service layer.

- Caches should be managed in the service layer.

- `WireCache` is part of the service layer, so it's fine to use it directly from the API layer.

## Data Fetching Layer

### Query Classes

- The names for these classes usually end in `*Queries`

- Query classes fetch, filter, and sort data from MySQL.

- Query classes should not contain caching logic. Caches should be managed in the
  service layer.

- Query classes should only fetch data or answer questions about the data. They should
  not update data. You should have your functions accept a `ReadOnlyTypedSession` to
  help enforce this. They should never have any side-effects (e.g. never create /
  update / send notifications, publish jobs, etc).

- Queries should not contain business logic.

  - For example, having a condition like "30 days ago" built into a query is having
    business logic in a query.
  - Instead, values from sessions or datetimes should be provided by the call site
    and passed as query parameters
  - The values returned by queries should only depend on the parameters and not
    aspects of changing state (like the current user session or current clock time).

- Query classes should not inject any other classes. They should be `object` classes
  to enforce this.

- For entities with a **token primary key**, extend `EntityWithTokenQueries<Entity, TokenType>` so that `findByToken`,
  `findByTokenOrNull`, `findByTokens`, and related token methods are inherited.
  Do not implement these methods manually in the Queries object.

### DB Factories

- DB factories can either reside at the bottom of the DB entity class as a nested
  `Factory` class or in a separate class that is named with the convention
  `DbEntityFactory`.

- If a DB Entity is immutable, a Factory or constructor must be in the DB entity
  class. It should set all the immutable fields, and those fields should also have
  protected setters (`protected set`).

- Factories should only reside in the `persistence` module if they are needed by
  multiple modules and do not inject classes that are unavailable within the
  `persistence` module. Otherwise, they should reside in the module where they are
  used.

- DB factories are used to create DB entities.

### DB Entities

- DB entities belong in the `persistence` module (or a more specific module like
  `salesforce` or `retailers-pos`) rather than the general `backend` module.

- DB entities should contain very little business logic.

- Although setters are not strictly just for "data fetching," they are part of this
  layer because they reside in DB entities.

- Immutable Db Entities should have all immutable fields be `protected set` and all
  collection fields should have a custom getter returning an immutable copy of the
  collection. Ideally, the setters would be `private` but this is not permitted by
  `JPA`.

- Getters and setters should only get and set data.
  - When a property dictates the value of a second property (as a bad example,
    `brand` and `brandId` properties on a DB entity), then you should create a custom
    setter on the first property to also set the second property accordingly so that
    they are guaranteed to remain in sync and also make the setter of the second
    property protected.
  - If complex business logic is involved in updating multiple fields together, you
    should move it into the service layer. For example, the `taxonomyType` of
    `DbProduct` changes its `nonReturnableReason` and `nonResellableReason` because
    we use a product's type to determine whether it can be resold or returned. That
    is business logic that shouldn't be in the DB class. You should make an update
    function that sets both fields (such as `updateTaxonomyTypeAndNonReturnableReason`),
    make the setters of both properties protected, and call the update function from
    the service layer. The update function should accept values for each field, but
    the logic that connects the values should reside in the service layer.

### Extension functions for \*UserTesters

- When we write test code, in particular test code that calls APIs we structure those
  as extension functions on BrandUserTester, RetailerUserTester, \*UserTester, etc
- These extension functions should live in the `testFixtures` source set within the
  project the API belongs to.
- By Convention we name the files that contain these extensions
  `{ApiName}{UserTesterClass}Extensions.kt`
- [See here for example](https://github.com/Faire/backend/blob/main/backend/backend-brand-analytics/src/testFixtures/kotlin/com/faire/brand/analytics/BrandAnalyticsApiBrandUserTesterExtensions.kt)

### Configuration Override objects

- Many services, internal or external, often feature a "default" behaviour set. This
  behaviour is also often extended by optional arguments that instruct it to behave a
  specific way. A good example of this is `CaffeineProvider`, where a developer may
  want to control the `cacheName` or its invalidation behaviour

  - In `CaffeineProvider`'s case, these overrides are exposed via
    `CaffeineConfigOverride` class, where all arguments are set to `default` values
  - Any call that requires augmented functionality must pass in a
    `CaffeineConfigOverride` instance with those parameters tuned

- While writing/working with a complex system you encounter instances where there are
  more than 2-3 defaulted parameters, consider using this overrides approach so it
  becomes explicitly clear that these parameters are optional and should only be used
  if deliberately required

  - This changes the signature of the call to be: `<set of required parameters>, <optional override object>`

- The same applies to method signatures of high complexity. In this case, it may may
  make sense to break the method up or apply the same pattern. Each case should be
  evaluated independently here.

## Other Notes

- We currently throw `ApiException` from many places in the code that are not part of
  the API layer. We should rename `ApiException` to make it clear that these
  exceptions are not API-specific. Only the mapping of exceptions to HTTP status
  codes is API specific. We might extend this mapping for different types of
  transports in the future.

- We currently reference `SessionDataProvider` in many places, though the concept of a
  "user session" is specific to the API and web. We should break up and rename
  `SessionDataProvider` so that it can be used to scope a request for a
  user/retailer/brand but is not strictly tied to a session.

- Fakes go in the `testFixtures` source set of the module that owns the interface,
  never in a production module's `src/main`. See
  [modularization-conventions.md](modularization-conventions.md#naming-conventions).
