package com.faire.carts.v2

import com.faire.producers.api.ProducerGraphExecutorQualifier
import jakarta.inject.Qualifier

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
@ProducerGraphExecutorQualifier
internal annotation class ForCartsDataLoaders
