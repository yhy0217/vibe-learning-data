package com.faire.core.event

/**
 * Marker interface for single and batch event consumers.
 */
sealed interface EventConsumer<out E : Event>
