package com.faire.misk.web

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.web.RequestBodyFailure.DECODE_FAILED
import com.faire.misk.web.RequestBodyFailure.PEER_DISCONNECTED
import com.faire.misk.web.RequestBodyFailureClassifier.classify
import org.assertj.core.api.Assertions.assertThat
import org.eclipse.jetty.io.EofException
import org.eclipse.jetty.io.QuietException
import org.junit.jupiter.api.Test
import java.io.IOException

@TagProductArea(ProductArea.WEBSERVER)
internal class RequestBodyFailureClassifierTest {

    @Test
    fun `classifies bare EOF as peer disconnected`() {
        assertThat(classify(EofException("Reset cancel_stream_error"))).isEqualTo(PEER_DISCONNECTED)
    }

    @Test
    fun `classifies wrapped EOF as peer disconnected`() {
        val throwable = RuntimeException("wrapper", EofException("Reset cancel_stream_error"))

        assertThat(classify(throwable)).isEqualTo(PEER_DISCONNECTED)
    }

    @Test
    fun `classifies deeply nested EOF as peer disconnected`() {
        val throwable = RuntimeException(
            "outer wrapper",
            IllegalStateException("inner wrapper", EofException("Reset cancel_stream_error")),
        )

        assertThat(classify(throwable)).isEqualTo(PEER_DISCONNECTED)
    }

    @Test
    fun `classifies QuietException implementation as peer disconnected`() {
        assertThat(classify(TestQuietException())).isEqualTo(PEER_DISCONNECTED)
    }

    @Test
    fun `classifies plain IOException as decode failed`() {
        assertThat(classify(IOException("read failed"))).isEqualTo(DECODE_FAILED)
    }

    @Test
    fun `classifies IllegalArgumentException as decode failed`() {
        assertThat(classify(IllegalArgumentException("decode failed"))).isEqualTo(DECODE_FAILED)
    }
}

private class TestQuietException : RuntimeException(), QuietException
