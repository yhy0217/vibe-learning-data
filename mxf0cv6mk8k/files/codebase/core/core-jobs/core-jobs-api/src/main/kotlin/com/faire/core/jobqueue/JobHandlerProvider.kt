package com.faire.core.jobqueue

import com.google.inject.Provider
import com.google.inject.TypeLiteral
import java.util.Objects

/**
 * Provides a wrapper of [provider] that includes the [jobHandlerType] to be used as a key and for metadata lookups.
 */
class JobHandlerProvider<J : MqJob>(
    val jobHandlerType: TypeLiteral<out JobHandler<J>>,
    provider: Provider<JobHandler<J>>,
) : Provider<JobHandler<J>> by provider {
    val jobHandlerKlass = jobHandlerType.rawType.kotlin

    val jobHandlerName = jobHandlerKlass.qualifiedName!!
    val jobHandlerSimpleName = jobHandlerKlass.simpleName!!

    override fun hashCode(): Int = Objects.hash(jobHandlerType)

    override fun equals(other: Any?): Boolean {
        return other is JobHandlerProvider<*> && other.jobHandlerType == jobHandlerType
    }
}
