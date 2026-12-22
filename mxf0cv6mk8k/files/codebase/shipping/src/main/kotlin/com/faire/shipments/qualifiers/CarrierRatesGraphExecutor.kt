package com.faire.shipments.qualifiers

import com.faire.producers.api.ProducerGraphExecutorQualifier
import jakarta.inject.Qualifier

@Qualifier
@ProducerGraphExecutorQualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.FUNCTION, AnnotationTarget.CLASS, AnnotationTarget.VALUE_PARAMETER)
internal annotation class CarrierRatesGraphExecutor
