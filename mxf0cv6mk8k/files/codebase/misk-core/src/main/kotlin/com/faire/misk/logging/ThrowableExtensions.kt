package com.faire.misk.logging

import com.google.common.util.concurrent.UncheckedExecutionException
import com.squareup.wire.GrpcStatus
import misk.exceptions.UnauthenticatedException
import misk.exceptions.UnauthorizedException
import misk.web.exceptions.ExceptionMapperResolver
import misk.web.exceptions.toGrpcStatus
import org.eclipse.jetty.http.HttpStatus
import java.lang.reflect.InvocationTargetException

/**
 * Replicates the behaviour of [misk.web.exceptions.ExceptionHandlingInterceptor].
 *
 * Misk doesn't run ExceptionMappers until after all our network interceptors have run. At this point unless we've
 * manually set it, the chain httpCall status code will always be a 200.
 */
internal fun Throwable.toStatusCodes(exceptionMapperResolver: ExceptionMapperResolver): StatusCodes {
    val thrown = when (this) {
        is UnauthenticatedException -> return StatusCodes(
            http = HttpStatus.UNAUTHORIZED_401,
            grpc = GrpcStatus.UNAUTHENTICATED.code,
            unwrapped = this,
        )
        is UnauthorizedException -> return StatusCodes(
            http = HttpStatus.FORBIDDEN_403,
            grpc = GrpcStatus.PERMISSION_DENIED.code,
            unwrapped = this,
        )
        is InvocationTargetException -> targetException
        is UncheckedExecutionException -> cause!!
        else -> this
    }
    val exceptionMapper = exceptionMapperResolver.mapperFor(thrown) ?: return StatusCodes(
        http = HttpStatus.INTERNAL_SERVER_ERROR_500,
        grpc = GrpcStatus.UNKNOWN.code,
        unwrapped = thrown,
    )
    val httpStatus = exceptionMapper.toResponse(thrown).statusCode
    return StatusCodes(
        http = httpStatus,
        grpc = (exceptionMapper.toGrpcResponse(thrown)?.status ?: toGrpcStatus(httpStatus)).code,
        unwrapped = thrown,
    )
}

internal data class StatusCodes(
    val http: Int,
    val grpc: Int,
    val unwrapped: Throwable,
)
