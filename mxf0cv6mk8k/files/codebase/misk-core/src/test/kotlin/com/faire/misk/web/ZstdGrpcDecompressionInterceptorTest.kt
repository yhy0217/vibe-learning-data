package com.faire.misk.web

import com.faire.core.encode.Zstd
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import misk.web.HttpCall
import misk.web.NetworkChain
import okhttp3.Headers
import okio.Buffer
import okio.BufferedSource
import org.assertj.core.api.Assertions.assertThat
import org.eclipse.jetty.io.EofException
import org.junit.jupiter.api.Test
import java.io.IOException
import java.nio.ByteBuffer

@TagProductArea(ProductArea.WEBSERVER)
internal class ZstdGrpcDecompressionInterceptorTest {

    private val interceptor = ZstdGrpcDecompressionInterceptor()

    @Test
    fun `decompresses zstd-encoded gRPC body`() {
        val messageBytes = "hello world grpc message".toByteArray()
        val compressedBytes = Zstd().encode(messageBytes)
        val grpcFrame = buildGrpcFrame(compressed = true, message = compressedBytes)

        val bodySlot = slot<BufferedSource>()
        val httpCall = buildZstdHttpCall(Buffer().write(grpcFrame))
        every { httpCall.putRequestBody(capture(bodySlot)) } returns Unit
        val chain = buildChain(httpCall)

        interceptor.intercept(chain)

        verify { chain.proceed(httpCall) }
        verify { httpCall.computeRequestHeader("grpc-encoding", any()) }
        verify { httpCall.computeRequestHeader("Content-Length", any()) }

        val resultBody = bodySlot.captured.buffer.readByteArray()
        val resultBuffer = ByteBuffer.wrap(resultBody)
        val flag = resultBuffer.get()
        val length = resultBuffer.int
        val decompressedPayload = ByteArray(length)
        resultBuffer.get(decompressedPayload)

        assertThat(flag.toInt()).isEqualTo(0)
        assertThat(decompressedPayload).isEqualTo(messageBytes)
    }

    @Test
    fun `passes through when grpc-encoding header is absent`() {
        val httpCall = mockk<HttpCall>(relaxed = true) {
            every { requestHeaders } returns Headers.Builder().build()
        }

        val chain = buildChain(httpCall)

        interceptor.intercept(chain)

        verify { chain.proceed(httpCall) }
        verify(exactly = 0) { httpCall.takeRequestBody() }
    }

    @Test
    fun `passes through when grpc-encoding is not zstd`() {
        val httpCall = mockk<HttpCall>(relaxed = true) {
            every { requestHeaders } returns Headers.Builder()
                .add("grpc-encoding", "gzip")
                .build()
        }

        val chain = buildChain(httpCall)

        interceptor.intercept(chain)

        verify { chain.proceed(httpCall) }
        verify(exactly = 0) { httpCall.takeRequestBody() }
    }

    @Test
    fun `stops processing when peer resets stream`() {
        val requestBody = mockk<BufferedSource> {
            every { readByteArray() } throws EofException("Reset cancel_stream_error")
        }
        val httpCall = buildZstdHttpCall(requestBody)
        val chain = buildChain(httpCall)

        interceptor.intercept(chain)

        verify { httpCall.statusCode = 499 }
        verify(exactly = 0) { httpCall.putRequestBody(any()) }
        verify(exactly = 0) { chain.proceed(any()) }
    }

    @Test
    fun `stops processing when peer reset is wrapped`() {
        val requestBody = mockk<BufferedSource> {
            every { readByteArray() } throws RuntimeException("wrapper", EofException("Reset cancel_stream_error"))
        }
        val httpCall = buildZstdHttpCall(requestBody)
        val chain = buildChain(httpCall)

        interceptor.intercept(chain)

        verify { httpCall.statusCode = 499 }
        verify(exactly = 0) { httpCall.putRequestBody(any()) }
        verify(exactly = 0) { chain.proceed(any()) }
    }

    @Test
    fun `proceeds with empty body when read fails without quiet cause`() {
        val requestBody = mockk<BufferedSource> {
            every { readByteArray() } throws IOException("read failed")
        }
        val bodySlot = slot<BufferedSource>()
        val httpCall = buildZstdHttpCall(requestBody)
        every { httpCall.putRequestBody(capture(bodySlot)) } returns Unit
        val chain = buildChain(httpCall)

        interceptor.intercept(chain)

        assertThat(bodySlot.captured.buffer.readByteArray()).isEmpty()
        verify { chain.proceed(httpCall) }
    }

    @Test
    fun `proceeds with empty body when zstd decoding fails`() {
        val grpcFrame = buildGrpcFrame(compressed = true, message = "not zstd".toByteArray())
        val bodySlot = slot<BufferedSource>()
        val httpCall = buildZstdHttpCall(Buffer().write(grpcFrame))
        every { httpCall.putRequestBody(capture(bodySlot)) } returns Unit
        val chain = buildChain(httpCall)

        interceptor.intercept(chain)

        assertThat(bodySlot.captured.buffer.readByteArray()).isEmpty()
        verify { chain.proceed(httpCall) }
    }

    @Test
    fun `passes through original body when grpc frame is truncated`() {
        val grpcFrame = buildGrpcFrame(compressed = true, message = "truncated".toByteArray())
        val truncatedGrpcFrame = grpcFrame.copyOf(grpcFrame.size - 1)

        assertGrpcFramePassesThrough(truncatedGrpcFrame)
    }

    @Test
    fun `passes through original body when grpc message length is negative`() {
        val grpcFrame = buildGrpcFrame(
            compressed = true,
            message = "invalid".toByteArray(),
            declaredMessageLength = -1,
        )

        assertGrpcFramePassesThrough(grpcFrame)
    }

    @Test
    fun `passes through original body when grpc message length exceeds limit`() {
        val grpcFrame = buildGrpcFrame(
            compressed = true,
            message = "invalid".toByteArray(),
            declaredMessageLength = Int.MAX_VALUE,
        )

        assertGrpcFramePassesThrough(grpcFrame)
    }

    private fun assertGrpcFramePassesThrough(grpcFrame: ByteArray) {
        val bodySlot = slot<BufferedSource>()
        val httpCall = buildZstdHttpCall(Buffer().write(grpcFrame))
        every { httpCall.putRequestBody(capture(bodySlot)) } returns Unit
        val chain = buildChain(httpCall)

        interceptor.intercept(chain)

        assertThat(bodySlot.captured.buffer.readByteArray()).isEqualTo(grpcFrame)
        verify { chain.proceed(httpCall) }
    }

    private fun buildZstdHttpCall(requestBody: BufferedSource): HttpCall =
        mockk(relaxed = true) {
            every { requestHeaders } returns Headers.Builder()
                .add("grpc-encoding", "zstd")
                .build()
            every { takeRequestBody() } returns requestBody
        }

    private fun buildChain(httpCall: HttpCall): NetworkChain =
        mockk(relaxed = true) {
            every { this@mockk.httpCall } returns httpCall
        }

    private fun buildGrpcFrame(
        compressed: Boolean,
        message: ByteArray,
        declaredMessageLength: Int = message.size,
    ): ByteArray {
        val buffer = ByteBuffer.allocate(GRPC_FRAME_HEADER_SIZE + message.size)
        buffer.put(if (compressed) 1.toByte() else 0.toByte())
        buffer.putInt(declaredMessageLength)
        buffer.put(message)
        return buffer.array()
    }
}

private const val GRPC_FRAME_HEADER_SIZE = 5
