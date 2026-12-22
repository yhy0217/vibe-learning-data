package com.faire.core.jobqueue

import java.lang.annotation.Inherited
import kotlin.annotation.AnnotationTarget.CLASS

/**
 * When applied to a [MqJob] implementation, this tells our test framework to *always* execute the job in tests.
 *
 * This should be applied *very specifically* to jobs that are functionally required and fast. For example, we always
 * want to run [com.faire.core.event.EntityChangedEventJob] in tests because service-to-service replication is so
 * prevalent.
 */
@Inherited
@MustBeDocumented
@Target(CLASS)
annotation class AlwaysRunInTests(
    /**
     * Why this annotation is applied.
     */
    val reason: String,
)
