package com.faire.core.event

/**
 * Events represent facts at a point in time.
 * Some examples are: a user changes their name, an email is delivered, an order is charged.
 * Events should indicate what action was taken, rather than simply the current state of the world.
 *
 * Events are useful for communicating such facts from one service to another, without having a direct dependency.
 * Event streams handle routing, retries, and are tolerant to outages in either the producer or consumer.
 *
 * Install an [EventPublisherModule] in the producing service, and an [SingleEventConsumerModule] or
 * [BatchEventConsumerModule] in the consuming service. All events must be annotated with a globally unique
 * [EventStreamName].
 *
 * Considerations for when to use events:
 * - Jobs and events are both means to trigger asynchronous work in a downstream consumer.
 * - Event streams can be consumed by many services, fanning out a copy to each consuming service.
 * - Jobs are published and consumed only within the same service.
 */
interface Event {
    /**
     * A string that will be hashed to pick a shard for distributing load in this event stream.
     *
     * Since ordering is guaranteed on a per shard level, not on a per stream level, the sharding key used between two
     * events must be identical when ordering must be maintained.
     *
     * Typically, this is the token of the entity that is involved in the event.
     */
    fun shardingKey(): String
}
