package com.faire.misk

import com.faire.core.session.UserSession
import com.faire.core.time.Clock
import com.faire.events.EventPath
import com.faire.events.EventRecord
import com.faire.events.EventRecordFactory
import com.faire.events.EventRecordKinesisRecorder
import com.faire.misk.logging.StatusCodes
import com.faire.misk.logging.toStatusCodes
import com.google.common.base.Stopwatch
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.Action
import misk.ApplicationInterceptor
import misk.Chain
import misk.scope.ActionScoped
import misk.web.exceptions.ExceptionMapperResolver
import java.util.concurrent.TimeUnit
import javax.servlet.http.HttpServletRequest
import kotlin.reflect.full.findAnnotation

internal class KinesisEventRecordingInterceptor private constructor(
    private val clock: Clock,
    private val currentRequest: ActionScoped<HttpServletRequest>,
    private val eventRecordKinesisRecorder: EventRecordKinesisRecorder,
    private val eventRecordFactory: EventRecordFactory,
    private val exceptionMapperResolver: ExceptionMapperResolver,
) : ApplicationInterceptor {
    override fun intercept(chain: Chain): Any {
        val stopwatch = Stopwatch.createStarted()
        var statusCodes: StatusCodes? = null
        try {
            return chain.proceed(chain.args)
        } catch (e: Exception) {
            statusCodes = e.toStatusCodes(exceptionMapperResolver)
            throw e
        } finally {
            val statusCode = statusCodes?.http ?: chain.httpCall.statusCode
            recordEvent(statusCode, stopwatch.elapsed(TimeUnit.MILLISECONDS))
        }
    }

    private fun recordEvent(statusCode: Int, duration: Long) {
        val record = makeRecord(statusCode, duration)
        eventRecordKinesisRecorder.addRecord(record)
    }

    private fun makeRecord(statusCode: Int, duration: Long): EventRecord {
        val request = currentRequest.get()
        val path = getPathWithQueryParams(request)

        return eventRecordFactory.create(
            clientInitiated = false,
            createdAt = clock.currentInstant(),
            eventPath = EventPath.of(path),
            handleDurationMillis = duration,
            responseStatusCode = statusCode,
        )
    }

    private fun getPathWithQueryParams(request: HttpServletRequest): String {
        return String.format(
            "%s%s",
            request.pathInfo,
            if (request.queryString != null) "?" + request.queryString else "",
        )
    }

    @Singleton
    internal class Factory @Inject constructor(
        private val clock: Clock,
        private val currentRequest: @JvmSuppressWildcards ActionScoped<HttpServletRequest>,
        private val eventRecordKinesisRecorder: EventRecordKinesisRecorder,
        private val eventRecordFactory: EventRecordFactory,
        private val exceptionMapperResolver: ExceptionMapperResolver,
    ) : ApplicationInterceptor.Factory {
        override fun create(action: Action): KinesisEventRecordingInterceptor? {
            if (action.function.findAnnotation<UserSession>() == null) {
                return null
            }
            return KinesisEventRecordingInterceptor(
                clock,
                currentRequest,
                eventRecordKinesisRecorder,
                eventRecordFactory,
                exceptionMapperResolver,
            )
        }
    }
}
