package com.faire.vendor.easypost.webhooks

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.proto.easypost.AdminCreateAndHandleEasyPostTrackerEventRequest
import com.faire.proto.easypost.EasyPostTracker
import com.faire.proto.easypost.EasyPostTrackerEvent
import com.faire.shipping.TestShippingAppModule
import com.faire.vendor.easypost.jobs.EasyPostTrackerEventJob
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val TRACKER_EVENT = EasyPostTrackerEvent(
    description = "tracker.created",
    result = EasyPostTracker(
        id = "trk_847cbac2b9fc42538afd838604e78a61",
        tracking_code = "390633522069",
        status = EasyPostTracker.Status.unknown,
        carrier = "FedEx",
        shipment_id = "shp_7a1970f3153242f49cd96cc74b1a8dc1",
    ),
)

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class AdminEasyPostWebhookActionIntegrationTest {
    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var adminWebhookAction: AdminEasyPostWebhookAction

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @BeforeEach
    fun setUp() {
        jobPublisher.clearAllJobs()
    }

    @Test
    fun `valid tracker event publishes EasyPostTrackerEventJob`() {
        val response = adminWebhookAction.createAndHandleTrackerEvent(
            AdminCreateAndHandleEasyPostTrackerEventRequest(easyPostTrackerEvent = TRACKER_EVENT),
        )

        assertThat(response.isSuccess).isTrue()
        val publishedJobs = jobPublisher.publishedJobs<EasyPostTrackerEventJob>()
        assertThat(publishedJobs).hasSize(1)
        assertThat(publishedJobs.single().trackerEvent.result?.id).isEqualTo("trk_847cbac2b9fc42538afd838604e78a61")
    }

    @Test
    fun `null tracker event is rejected and no job is published`() {
        assertThatThrownBy {
            adminWebhookAction.createAndHandleTrackerEvent(
                AdminCreateAndHandleEasyPostTrackerEventRequest(easyPostTrackerEvent = null),
            )
        }.isInstanceOf(IllegalArgumentException::class.java)
            .hasMessage("easyPostTrackerEvent is required")

        assertThat(jobPublisher.publishedJobs<EasyPostTrackerEventJob>()).isEmpty()
    }
}
