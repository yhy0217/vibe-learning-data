package com.faire.core.event

import java.lang.annotation.Inherited
import kotlin.annotation.AnnotationTarget.CLASS

/**
 * An annotation that specifies the default [MultiRegionStrategy] for an event consumer
 * and its subclasses.
 *
 * Notes:
 * - This only works on classes, not interfaces.
 * - @Inherited doesn't work in Kotlin, so you have to find it by java's Class<T>.getAnnotation(...)
 */
@Inherited
@Retention(AnnotationRetention.RUNTIME)
@Target(CLASS)
annotation class DefaultMultiRegionStrategy(
    val strategy: MultiRegionStrategy,
)
