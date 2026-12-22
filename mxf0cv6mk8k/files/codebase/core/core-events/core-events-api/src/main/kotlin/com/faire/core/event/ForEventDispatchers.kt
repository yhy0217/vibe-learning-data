package com.faire.core.event

import jakarta.inject.Qualifier

/**
 * Used to qualify event dispatcher multibindings. This avoids injecting these complex maps in positions outside of
 * [AllEventConsumersModule].
 *
 * @see AllEventConsumers
 */
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.FIELD, AnnotationTarget.VALUE_PARAMETER)
@Qualifier
internal annotation class ForEventDispatchers
