package com.faire.core.jobqueue

import com.faire.common.abbreviate
import com.google.inject.Key

interface MqJob {
    fun description(): String = toString().abbreviate(1000)

    /** Allows the job to seed the request scope when being handled. https://github.com/google/guice/wiki/Scopes */
    fun seedMap(): Map<Key<*>, Any> = mapOf()

    /** Returns a map of key/values that should be added to the logging context (MDC) for this job. */
    val loggingMdcContext: Map<String, String>
        get() = mapOf()
}
