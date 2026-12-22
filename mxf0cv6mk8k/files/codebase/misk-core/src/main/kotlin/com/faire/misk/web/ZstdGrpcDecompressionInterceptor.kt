package com.faire.misk.web

import com.faire.core.encode.Decoder
import com.faire.core.encode.Zstd
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.web.RequestBodyFailure.DECODE_FAILED
import com.faire.misk.web.RequestBodyFailure.PEER_DISCONNECTED
import com.faire.misk.web.RequestBodyFailureClassifier.classify
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.Action
import misk.web.HttpCall
import misk.web.NetworkChain
import misk.web.NetworkInterceptor
import okio.Buffer
import java.nio.ByteBuffer

private val logger = Logger.getLogger(ProductArea.WEBSERVER)
private val slowLogger = SlowLogger(logger)
private val zstdDecoder: Decoder = Zstd()

private const val GRPC_ENCODING_HEADER = "grpc-encoding"
private const val ZSTD_ENCODING = "zstd"
private const val CONTENT_LENGTH = "Content-Length"
private const val INVALID_GRPC_MESSAGE_LENGTH_LOG_KEY = "invalid-grpc-message-length"
private const val TRUNCATED_GRPC_REQUEST_BODY_LOG_KEY = "truncated-grpc-request-body"

// 1-byte compressed flag + 4-byte big-endian message length.
private const val GRPC_FRAME_HEADER_SIZE = 5
private const val MAX_GRPC_MESSAGE_SIZE = 16 * 1024 * 1024
private const val CLIENT_CLOSED_REQUEST = 499

/**
 * Misk NetworkInterceptor that decompresses zstd-encoded gRPC request bodies.
 *
 * Only activates when the `grpc-encoding: zstd` request header is present.
 * After decompression, removes the encoding and content-length headers so
 * downstream interceptors and Misk's built-in content encoding handling are
 * unaffected.
 *
 * Modeled after misk's [misk.web.interceptors.GunzipRequestBodyInterceptor].
 */
internal class ZstdGrpcDecompressionInterceptor : NetworkInterceptor {

    override fun intercept(chain: NetworkChain) {
        val httpCall = chain.httpCall
        val encoding = httpCall.requestHeaders[GRPC_ENCODING_HEADER]
        if (encoding != ZSTD_ENCODING) {
            chain.proceed(httpCall)
            return
        }

        val requestBody = httpCall.takeRequestBody()
        if (requestBody == null) {
            chain.proceed(httpCall)
            return
        }

        try {
            val bodyBytes = requestBody.readByteArray()
            if (bodyBytes.size < GRPC_FRAME_HEADER_SIZE) {
                httpCall.putRequestBody(Buffer().write(bodyBytes))
                chain.proceed(httpCall)
                return
            }

            val frameBuffer = ByteBuffer.wrap(bodyBytes)
            val compressedFlag = frameBuffer.get()
            val messageLength = frameBuffer.int
            val remaining = bodyBytes.size - GRPC_FRAME_HEADER_SIZE
            if (messageLength < 0 || messageLength > MAX_GRPC_MESSAGE_SIZE) {
                slowLogger.warn(
                    key = INVALID_GRPC_MESSAGE_LENGTH_LOG_KEY,
                    messageSupplier = { "Invalid gRPC message length" },
                    metadataSupplier = {
                        CustomLogDetails.metadata(
                            "messageLength" to messageLength,
                            "maximumMessageLength" to MAX_GRPC_MESSAGE_SIZE,
                            "remaining" to remaining,
                        )
                    },
                )
                httpCall.putRequestBody(Buffer().write(bodyBytes))
                chain.proceed(httpCall)
                return
            }
            if (messageLength > remaining) {
                slowLogger.warn(
                    key = TRUNCATED_GRPC_REQUEST_BODY_LOG_KEY,
                    messageSupplier = { "Truncated gRPC request body" },
                    metadataSupplier = {
                        CustomLogDetails.metadata(
                            "messageLength" to messageLength,
                            "remaining" to remaining,
                        )
                    },
                )
                httpCall.putRequestBody(Buffer().write(bodyBytes))
                chain.proceed(httpCall)
                return
            }
            val messageBytes = ByteArray(messageLength)
            frameBuffer.get(messageBytes)

            val decompressedBytes = if (compressedFlag.toInt() == 1) {
                zstdDecoder.decode(messageBytes)
            } else {
                messageBytes
            }

            val outputBuffer = Buffer()
            outputBuffer.writeByte(0)
            outputBuffer.writeInt(decompressedBytes.size)
            outputBuffer.write(decompressedBytes)
            httpCall.putRequestBody(outputBuffer)

            modifyRequestHeaders(httpCall)
        } catch (e: Exception) {
            when (classify(e)) {
                PEER_DISCONNECTED -> {
                    httpCall.statusCode = CLIENT_CLOSED_REQUEST
                    return
                }

                DECODE_FAILED -> {
                    logger.error(e, "Failed to decompress zstd gRPC request body")
                    httpCall.putRequestBody(Buffer())
                }
            }
        }

        chain.proceed(httpCall)
    }

    private fun modifyRequestHeaders(httpCall: HttpCall) {
        httpCall.computeRequestHeader(GRPC_ENCODING_HEADER) { null }
        httpCall.computeRequestHeader(CONTENT_LENGTH) { value ->
            if (value == null) null else Pair(X_CONTENT_LENGTH, value)
        }
    }

    @Singleton
    internal class Factory @Inject constructor() : NetworkInterceptor.Factory {
        override fun create(action: Action): NetworkInterceptor = ZstdGrpcDecompressionInterceptor()
    }
}

private const val X_CONTENT_LENGTH = "X-Content-Length"
