package com.faire.brand.about

import com.faire.producers.api.ProducerGraphExecutorQualifier
import jakarta.inject.Qualifier
import kotlin.annotation.AnnotationRetention.RUNTIME

@Qualifier
@ProducerGraphExecutorQualifier
@Retention(RUNTIME)
annotation class BrandViewAboutProducerGraphExecutor
