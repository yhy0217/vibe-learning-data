package com.faire.carts.emulator

import com.squareup.wire.GrpcException
import com.squareup.wire.GrpcStatus

internal object CartClientExceptions {
    fun badRequest(message: String): GrpcException {
        return GrpcException(GrpcStatus.INVALID_ARGUMENT, message)
    }

    fun notFound(message: String): GrpcException {
        return GrpcException(GrpcStatus.NOT_FOUND, message)
    }
}
