package com.faire.vendor.easypost.webhooks

import com.faire.core.env.Env
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.easypost.AdminCreateAndHandleEasyPostTrackerEventRequest
import com.faire.proto.easypost.EasyPostTracker
import com.faire.proto.easypost.EasyPostTrackerEvent
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
internal class AdminEasyPostWebhookActionTest {
    private val easyPostWebhookService = mockk<EasyPostWebhookService>()
    private val trackerEvent = EasyPostTrackerEvent(
        description = "tracker.updated",
        result = EasyPostTracker(
            id = "trk_123",
            shipment_id = "shp_123",
        ),
    )

    @Test
    fun `createAndHandleTrackerEvent should reject unsupported environments`() {
        val action = AdminEasyPostWebhookAction(
            easyPostWebhookService = easyPostWebhookService,
            env = env(name = Env.PRODUCTION),
        )

        assertThatThrownBy {
            action.createAndHandleTrackerEvent(
                AdminCreateAndHandleEasyPostTrackerEventRequest(
                    easyPostTrackerEvent = trackerEvent,
                ),
            )
        }.isInstanceOf(IllegalArgumentException::class.java)
            .hasMessage("This endpoint is only available in staging, prerelease, or test environments.")
    }

    @Test
    fun `createAndHandleTrackerEvent should require tracker event`() {
        val action = AdminEasyPostWebhookAction(
            easyPostWebhookService = easyPostWebhookService,
            env = env(name = Env.STAGING2),
        )

        assertThatThrownBy {
            action.createAndHandleTrackerEvent(
                AdminCreateAndHandleEasyPostTrackerEventRequest(
                    easyPostTrackerEvent = null,
                ),
            )
        }.isInstanceOf(IllegalArgumentException::class.java)
            .hasMessage("easyPostTrackerEvent is required")
    }

    @Test
    fun `createAndHandleTrackerEvent should handle tracker events in allowed environments`() {
        every { easyPostWebhookService.handleTrackerEvent(trackerEvent) } returns true
        val action = AdminEasyPostWebhookAction(
            easyPostWebhookService = easyPostWebhookService,
            env = env(name = Env.STAGING2),
        )

        val response = action.createAndHandleTrackerEvent(
            AdminCreateAndHandleEasyPostTrackerEventRequest(
                easyPostTrackerEvent = trackerEvent,
            ),
        )

        assertThat(response.isSuccess).isTrue()
    }

    private fun env(name: String): Env {
        return object : Env() {
            override val name: String = name
            override val infrastructureName: String = name
        }
    }
}
