package com.faire.core.event

import java.lang.annotation.Inherited
import kotlin.annotation.AnnotationTarget.CLASS

/**
 * Sets the default [BackfillChunkSplitPolicy] for a batch event consumer and its subclasses.
 */
@Inherited
@Retention(AnnotationRetention.RUNTIME)
@Target(CLASS)
annotation class DefaultBackfillChunkSplitPolicy(
    val policy: BackfillChunkSplitPolicy,
    val reason: String,
)
