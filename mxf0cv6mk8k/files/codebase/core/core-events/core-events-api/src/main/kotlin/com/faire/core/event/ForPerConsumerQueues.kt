package com.faire.core.event

import jakarta.inject.Qualifier

@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.FIELD, AnnotationTarget.VALUE_PARAMETER)
@Qualifier
annotation class ForPerConsumerQueues
