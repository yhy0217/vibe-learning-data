package com.faire.misk

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.events.EventRecord
import com.faire.events.EventRecordKinesisRecorder
import com.faire.misk.TestMiskWebActionsModule.Companion.EVENTS_DELIVERY_STREAM_NAME
import com.faire.misk.TestMiskWebActionsModule.Companion.STRING_PATH
import com.faire.vendor.amazon.FakeKinesisFirehoseClient
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

// TODO(Sean Benoit): We're using a misk caller that thinks all calls are s2s calls from ingress (even in prod). We should fix this.
@MiskTest(startService = true)
@TagProductArea(ProductArea.WEBSERVER)
internal class KinesisEventRecordingInterceptorTest {
    @MiskTestModule
    private val module = TestMiskWebActionsModule()

    @Inject
    private lateinit var eventRecordKinesisRecorder: EventRecordKinesisRecorder

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Inject
    private lateinit var kinesisFirehoseClient: FakeKinesisFirehoseClient

    @Test
    fun `records an event to kinesis when an endpoint is hit`() {
        val response = endpointInvoker.invoke(STRING_PATH)
        val expectedStatusCode = 200
        assertThat(response.code).isEqualTo(expectedStatusCode)
        assertThat(response.body.string()).isEqualTo("foo")

        // Manually flush to ensure we get all records
        eventRecordKinesisRecorder.flush()

        val kinesisRecords = kinesisFirehoseClient.getRecords(EVENTS_DELIVERY_STREAM_NAME)
        assertThat(kinesisRecords).hasSize(1)
        with(kinesisRecords!!.single() as EventRecord) {
            assertThat(path).isEqualTo(STRING_PATH)
            assertThat(normalizedPath).isEqualTo(STRING_PATH)
            assertThat(clientInitiated).isFalse()
            assertThat(responseStatusCode).isEqualTo(expectedStatusCode)
        }
    }
}
