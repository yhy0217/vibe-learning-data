package com.faire.layout_compiler.producers

import com.faire.producers.api.ProducerGraphExecutorQualifier
import jakarta.inject.Qualifier

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
@ProducerGraphExecutorQualifier
annotation class LayoutCompilerExecutor
