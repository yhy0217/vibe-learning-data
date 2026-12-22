package com.faire.core.event

/**
 * In a multi-region world, events are sent to the same consumer in all regions.
 *
 * However, we don't always want to consume the same event multiple times. For example, if we're replicating DB
 * entities to a multi-region service that's using CockroachDB, we only need to consume the event in one region,
 * and the CockroachDB will take care of the data replication.
 *
 * This class defines how an event consumer should work based on [EventWrapper.publisher_region].
 * The default behaviour is [MultiRegionStrategy.CONSUME_IN_ALL_REGIONS] to ensure we don't miss any events.
 *
 * Exception: If [EventWrapper.publisher_region] is null, [MultiRegionStrategy.CONSUME_IN_ALL_REGIONS] will be
 *  used regardless of the configuration.
 */
enum class MultiRegionStrategy {
    /**
     * Consumes events in the same region where they were published.
     *
     * Assuming we have an event A published in US and an event B published in EU:
     * - The consumer in US will consume A and ignore B.
     * - The consumer in EU will consume B and ignore A.
     *
     * Caution: If a consumer is only deployed in one region, it won't consume any subscribed events from other regions.
     *
     * Use cases:
     * - A consumer that inserts data into a multi-region database.
     */
    CONSUME_IN_SAME_REGION,

    /**
     * Consumes all events in the primary region and ignores events in other regions.
     *
     * Assuming we have an event A published in US and an event B published in EU, and US is the primary region:
     * - The consumer in US will consume both A and B.
     * - The consumer in EU will ignore both A and B.
     *
     * Use cases:
     * - A consumer that requires some services only available in the primary region.
     */
    CONSUME_IN_PRIMARY_REGION,

    /**
     * Consumes events in regions other than the one where they were published.
     *
     * Assuming we have an event A published in US and an event B published in EU:
     * - The consumer in US will consume B and ignore A.
     * - The consumer in EU will consume A and ignore B.
     *
     * Use cases:
     * - A consumer that handles cache invalidation (because Redis is a regional service).
     */
    CONSUME_IN_OTHER_REGIONS,

    /**
     * Consumes all events in all regions.
     *
     * Assuming we have an event A published in US and an event B published in EU:
     * - The consumer in US will consume both A and B.
     * - The consumer in EU will consume both A and B.
     *
     * Use cases:
     * - A consumer that doesn't want to miss any events.
     */
    CONSUME_IN_ALL_REGIONS,
}
