package com.faire.layout_compiler.rendering

import com.faire.producers.api.ProducerGraphExecutorQualifier
import jakarta.inject.Qualifier

@Qualifier
@ProducerGraphExecutorQualifier
@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION, AnnotationTarget.VALUE_PARAMETER)
@Retention(AnnotationRetention.RUNTIME)
internal annotation class LayoutRenderingExecutor
