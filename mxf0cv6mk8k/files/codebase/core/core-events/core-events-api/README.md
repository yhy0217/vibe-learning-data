# Faire Events API

This module provides the foundational event-driven architecture for the Faire
platform. Events enable services to communicate asynchronously without direct
dependencies, supporting distributed system patterns like fan-out, decoupling,
and eventual consistency.

## Table of Contents

- [Overview](#overview)
- [Core Concepts](#core-concepts)
- [Event Definition](#event-definition)
- [Event Publishing](#event-publishing)
- [Event Consumption](#event-consumption)
- [Multi-Region Support](#multi-region-support)
- [Configuration](#configuration)
- [Best Practices](#best-practices)
- [Examples](#examples)

## Overview

Events at Faire represent **facts at a point in time** - things that have
already happened in the system. Examples include:

- A user changes their name
- An email is delivered
- An order is charged
- A product is updated

Events enable:

- **Decoupling**: Services communicate without direct dependencies
- **Fan-out**: One event can trigger multiple downstream actions
- **Resilience**: Built-in retries and tolerance to outages
- **Scalability**: Asynchronous processing with load distribution
- **Auditability**: Permanent record of system changes
- **Multi-region awareness**: Flexible strategies for different use cases

### Events vs Jobs

- **Events**: Cross-service, cross-region communication, fan-out to multiple
  consumers
- **Jobs**: Single-service, single-region async work, cheaper alternative

## Core Concepts

### Event Interface

All events must implement the `Event` interface:

```kotlin
interface Event {
  /**
   * A string that will be hashed to pick a shard for distributing load.
   * Since ordering is guaranteed per shard, use identical sharding keys
   * when ordering must be maintained between events.
   * Typically, this is the token of the entity involved in the event.
   */
  fun shardingKey(): String
}
```

### Event Stream Names

Every event must be annotated with a globally unique stream name. They should be
plural and use hyphens ('-') to separate words:

```kotlin
@EventStreamName("my-events")
data class MyEvent(...) : Event
```

**Important**: Streams are automatically created during deployment. They can be
fine-tuned via terraform later, though there are restrictions about what can be
done. For full control over a new stream, use terraform to create it first
before the auto-creation process kicks in.

### Sharding and Ordering

- Events are distributed across shards based on `shardingKey()`
- Ordering is guaranteed **within a shard**, not across the entire stream
- Use identical sharding keys for events that must maintain order

## Event Definition

### Basic Event

```kotlin
@EventStreamName("user-updates")
data class UserUpdatedEvent(
    val userToken: Token<USER>,
    val name: String,
    val email: String
) : Event {
    override fun shardingKey(): String = userToken.id
}
```

### Versioned Entity Event

For entities with optimistic locking:

```kotlin
@EventStreamName("products")
data class ProductEvent(
    val productId: Long,
    val name: String,
    override val version: Long // Used by the framework for optimistic locking
) : VersionedEntityEvent {
    override fun shardingKey(): String = productId.toString()
}
```

### Migrating Event

For entities being migrated between services:

```kotlin
@EventStreamName("migrating-brands")
data class BrandMigratingEvent(
    val brandId: Long,
    val name: String,
    override val emittingService: ServiceName? // Populated by [EntityChangedEventJobHandler]
) : MigratingEvent {
    override fun shardingKey(): String = brandId.toString()
}
```

### Auto-Publishing Entity

Database entities can automatically publish events:

```kotlin
@Entity
class DbProduct : PublishableEntity<ProductEvent> {
    override val version: Long = 0

    override fun getEvent(wireAdapter: WireAdapter): ProductEvent {
        return ProductEvent(
            productId = id,
            name = name,
            version = version
        )
    }
}
```

## Event Publishing

### Publisher Setup

Register event publishers in your service module:

```kotlin
class MyServiceModule : KAbstractModule() {
    override fun configure() {
        install(EventPublisherModule.create<UserUpdatedEvent>())
        install(EventPublisherModule.create<ProductEvent>())
    }
}
```

### Publishing Events

Inject `EventPublisher` and publish events. There are two different approaches
to publishing: async (`publish*Async`) and sync (`publish*`). Both use the
same underlying infrastructure.

The only difference between the two is that the sync methods will block until
the published events have been acknowledged as received by the event broker.
The async versions are "fire and forget" - they enqueue the message for sending
and immediately return.

Most code at Faire uses the synchronous versions and does not incur any severe
latency penalties: they are fast compared to things like database access and
other forms of gRPC. They make a good default choice.

The aync versions _are_ faster, and can be used in latency-senstive or write-
heavy workflows. Transmission errors still get reported by the framework, and
queued messages are flushed before shutting down, so they are safe to call in
most cases. The only difference will be that callers won't be interrupted if a
message fails to send.

```kotlin
@Singleton
class UserService @Inject constructor(
    private val eventPublisher: EventPublisher
) {
    fun updateUser(userId: Long, name: String) {
        // Synchronous publishing
        eventPublisher.publish(UserUpdatedEvent(userId, name))

        // Asynchronous publishing (preferred for performance)
        eventPublisher.publishAsync(UserUpdatedEvent(userId, name))
    }

    fun updateMultipleUsers(users: List<User>) {
        val events = users.map { UserUpdatedEvent(it.id, it.name) }

        // Batch publishing with custom timestamp
        eventPublisher.publishBatch(events, DateTime.now())

        // Async batch publishing
        eventPublisher.publishBatchAsync(events, DateTime.now())
    }
}
```

## Event Consumption

When implementing event consumers, design them to be idempotent since events are
guaranteed to be delivered at least once. Failed event processing is automatically
handled through retry jobs: plain `BatchEventConsumer` implementations retry every
event in a failed batch, whereas `CollapsingBatchEventConsumer` implementations
(such as `BatchReplicatedEntityEventConsumer`) retry only the collapsed events
returned by `collapse`. You should still implement comprehensive monitoring to
track processing metrics and failures. When deploying new consumers, take a
careful, gradual approach to testing in production to ensure stability.

### Moving or Renaming Event Consumers

Retry jobs persist the fully-qualified class name of the failed consumer. A retry resolves its consumer as follows:

- A job without a consumer name (deserialization failures) retries every consumer of the stream.
- A job whose name equals a registered consumer's class name retries that consumer.
- Otherwise, if exactly one registered consumer class has the same simple name, that consumer is retried. This keeps
  retries queued before a consumer moved to another package working after the deploy.
- Otherwise the executor logs an error and retries every consumer of that stream.

Consequently, renaming a consumer class (not just moving it) or giving two consumers of the same stream the same
simple name makes in-flight retries for that consumer re-run every consumer of the stream, including ones that
already succeeded. Keep those consumers idempotent, or let retries drain before such a change.

### Batch Event Consumer (Recommended)

Processes events in batches for better performance:

```kotlin
@Singleton
@TagProductArea(ProductArea.SEARCH)
internal class UserEventBatchConsumer @Inject constructor(
    private val searchIndexService: SearchIndexService
) : BatchEventConsumer<UserUpdatedEvent> {

    override fun consumeBatch(events: List<UserUpdatedEvent>) {
        // Process events in batch for efficiency
        val userIds = events.map { it.userId }
        searchIndexService.updateUsersInBatch(userIds)

        // Group by some criteria if needed
        events.groupBy { it.userId }
            .forEach { (userId, userEvents) ->
                // Process events for same user together
                handleUserEvents(userId, userEvents)
            }
    }
}
```

### Single Event Consumer (Deprecated)

Processes one event at a time:

```kotlin
@Deprecated("Prefer BatchEventConsumer")
@Singleton
internal class UserEventConsumer @Inject constructor(
    private val cacheService: CacheService
) : SingleEventConsumer<UserUpdatedEvent> {

    override fun consume(event: UserUpdatedEvent) {
        cacheService.invalidateUser(event.userId)
    }
}
```

### Consumer Registration

Register consumers in your service module:

```kotlin
class MyServiceModule : KAbstractModule() {
    override fun configure() {
        // Batch consumer (preferred)
        install(BatchEventConsumerModule.create<UserEventBatchConsumer>(
            batchSize = 100,
            multiRegionStrategy = MultiRegionStrategy.CONSUME_IN_PRIMARY_REGION,
            productArea = ProductArea.SEARCH
        ))

        // Single event consumer (deprecated)
        install(SingleEventConsumerModule.create<UserEventConsumer>(
            multiRegionStrategy = MultiRegionStrategy.CONSUME_IN_ALL_REGIONS,
            productArea = ProductArea.CACHE
        ))
    }
}
```

## Multi-Region Support

Events support different consumption strategies across regions. There are two
methods to configure multi-region strategy for event consumers:

1. **Annotation-based Configuration (Preferred)**
   Use the `@DefaultMultiRegionStrategy` annotation on abstract classes to define
   a default strategy that can be inherited. This approach is preferred as it
   provides a clear, centralized way to define the strategy for a group of
   related consumers:

   ```kotlin
   @DefaultMultiRegionStrategy(MultiRegionStrategy.CONSUME_IN_PRIMARY_REGION)
   abstract class BatchReplicatedEntityEventConsumer<T, E, K> : CollapsingBatchEventConsumer<E>(),
       ReplicatedEntityEventConsumerContracts<T, E>
       where E : VersionedEntityEvent,
             E : Event,
             T : DbReplicatedEntity<E>
   ```

   `BatchReplicatedEntityEventConsumer` extends `CollapsingBatchEventConsumer`, so `consumeBatch` is `final`:
   `collapse` runs `preFilter`, `shouldConsume`, the emitting-service filter, and groups by `toEntityKey` to select a
   winner per key via `pickWinner` (defaulting to the highest `version`). `consumeCollapsed` then runs `warmup`,
   `beforeUpdate`, `updateEntities`, and `afterCommit` on the winning events, and only those winners are retried if
   consumption fails. Subclasses that genuinely need every raw event in the batch (including non-winners) can extend
   `RawBatchReplicatedEntityEventConsumer` (or `RawBatchReplicatedExposedEntityEventConsumer`), which extends
   `BatchEventConsumer` directly and retries all events on failure.

2. **Module-based Configuration**
   Provide the strategy directly when creating the consumer module:

   ```kotlin
   BatchEventConsumerModule.create<MyConsumer>(
       multiRegionStrategy = MultiRegionStrategy.CONSUME_IN_PRIMARY_REGION
   )
   ```

   The module-based configuration takes precedence over the annotation-based
   configuration.

### MultiRegionStrategy Options

#### CONSUME_IN_ALL_REGIONS (Default)

Consumes all events in all regions:

```kotlin
// Event A published in US, Event B published in EU
// US consumer: processes both A and B
// EU consumer: processes both A and B
```

#### CONSUME_IN_PRIMARY_REGION

Consumes all events only in the primary region:

```kotlin
// Event A published in US, Event B published in EU, US is primary
// US consumer: processes both A and B
// EU consumer: ignores both A and B
```

**Use case**: Database writes that only happen in primary region

#### CONSUME_IN_SAME_REGION

Consumes events only in the region where they were published:

```kotlin
// Event A published in US, Event B published in EU
// US consumer: processes A, ignores B
// EU consumer: processes B, ignores A
```

**Use case**: Multi-region database inserts

#### CONSUME_IN_OTHER_REGIONS

Consumes events in regions other than where they were published:

```kotlin
// Event A published in US, Event B published in EU
// US consumer: processes B, ignores A
// EU consumer: processes A, ignores B
```

**Use case**: Replicate nexus messages or jobs to other regions.

## Configuration

### EventConsumerConfig

Configures how events are consumed. This is automatically created when the
consumers are registered:

```kotlin
EventConsumerConfig(
    streamName = StreamName("my-events"),
    eventClass = MyEvent::class.java,
    isExternalEventStream = false,
    batchSize = 100, // Events per batch
    multiRegionStrategy = MultiRegionStrategy.CONSUME_IN_PRIMARY_REGION,
    priority = Priority.NORMAL,
    productArea = ProductArea.MY_AREA
)
```

### Configuration Parameters

- **batchSize**: Number of events to process in a single batch
  (BatchEventConsumer only)
- **multiRegionStrategy**: How to handle events across regions
- **priority**: Processing priority (NORMAL, HIGH, LOW)
- **productArea**: Required for tracking and monitoring

## Best Practices

### Event Design

1. **Past tense naming**: Events represent facts that already happened
2. **Immutable**: Events should never change once published
3. **Include context**: Add enough information for consumers to act
4. **Version compatibility**: Design events to be backward/forward compatible
5. **Meaningful sharding keys**: Use entity tokens or other logical groupings

### Performance

1. **Prefer BatchEventConsumer**: Much higher throughput than single event
   processing
2. **Batch operations**: Group database operations within batch consumers
3. **Async publishing**: Use `publishAsync()` for better performance

### Reliability

1. **Idempotent consumers**: Events are delivered at least once
2. **Error handling**: Failed events are retried via jobs (all events for `BatchEventConsumer`, or only the collapsed
   subset for `CollapsingBatchEventConsumer`)
3. **Monitoring**: Track event processing metrics and failures
4. **Gradual rollout**: Test new consumers carefully in production

### Multi-Region

1. **Choose appropriate strategy**: Consider data consistency requirements
2. **Test cross-region**: Verify behavior across all deployed regions
3. **Monitor regional lag**: Watch for delays in event processing

## Examples

### Complete Event Flow Example

```kotlin
// 1. Define the event
@TagProductArea(ProductArea.ORDERS)
@EventStreamName("order-updates")
data class OrderStatusChangedEvent(
    val orderId: Long,
    val newStatus: OrderStatus,
    val changedAt: DateTime,
    override val version: Long
) : VersionedEntityEvent {
    override fun shardingKey(): String = orderId.toString()
}

// 2. Setup publisher
class OrderServiceModule : KAbstractModule() {
    override fun configure() {
        install(EventPublisherModule.create<OrderStatusChangedEvent>())
    }
}

// 3. Publish events
@Singleton
class OrderService @Inject constructor(
    private val eventPublisher: EventPublisher
) {
    fun updateOrderStatus(orderId: Long, newStatus: OrderStatus) {
        // Business logic here...

        eventPublisher.publishAsync(OrderStatusChangedEvent(
            orderId = orderId,
            newStatus = newStatus,
            changedAt = DateTime.now(),
            version = order.version
        ))
    }
}

// 4. Consume events for notifications
@Singleton
internal class OrderNotificationConsumer @Inject constructor(
    private val notificationService: NotificationService
) : BatchEventConsumer<OrderStatusChangedEvent> {

    override fun consumeBatch(events: List<OrderStatusChangedEvent>) {
        val notifications = events
            .filter { it.newStatus == OrderStatus.SHIPPED }
            .map { createShippingNotification(it) }

        notificationService.sendBatch(notifications)
    }
}

// 5. Setup consumer
class NotificationServiceModule : KAbstractModule() {
    override fun configure() {
        install(BatchEventConsumerModule.create<OrderNotificationConsumer>(
            batchSize = 50,
            multiRegionStrategy = MultiRegionStrategy.CONSUME_IN_ALL_REGIONS,
            productArea = ProductArea.NOTIFICATIONS
        ))
    }
}

// 6. Consume events for search indexing
@Singleton
internal class OrderSearchConsumer @Inject constructor(
    private val searchService: SearchService
) : BatchEventConsumer<OrderStatusChangedEvent> {

    override fun consumeBatch(events: List<OrderStatusChangedEvent>) {
        // Group by order ID to handle multiple status changes
        events.groupBy { it.orderId }
            .forEach { (orderId, orderEvents) ->
                val latestEvent = orderEvents.maxByOrNull { it.version }
                latestEvent?.let { searchService.updateOrderIndex(it) }
            }
    }
}

// 7. Setup search consumer
class SearchServiceModule : KAbstractModule() {
    override fun configure() {
        install(BatchEventConsumerModule.create<OrderSearchConsumer>(
            batchSize = 200,
            multiRegionStrategy = MultiRegionStrategy.CONSUME_IN_PRIMARY_REGION,
            productArea = ProductArea.SEARCH
        ))
    }
}
```

### Auto-Publishing Entity Example

```kotlin
@Entity
@Table(name = "brands")
class DbBrand : PublishableEntity<BrandEvent> {
    @Id
    var id: Long = 0

    var name: String = ""
    var active: Boolean = true

    @Version
    override var version: Long = 0

    override fun getEvent(wireAdapter: WireAdapter): BrandEvent {
        return BrandEvent(
            brandId = id,
            name = name,
            active = active,
            version = version
        )
    }
}
```

This auto-publishes `BrandEvent` whenever the entity changes in the database.
