package com.faire.core.event

/**
 * Defines how events are distributed to consumers across pods.
 */
enum class EventConsumptionStrategy {
    /**
     * Each event is consumed once by the service (default).
     * Only one pod in the service will receive each event.
     */
    PER_SERVICE,

    /**
     * Each event is consumed once by each pod in the service.
     * Every pod receives and processes every event.
     */
    PER_POD,
}
