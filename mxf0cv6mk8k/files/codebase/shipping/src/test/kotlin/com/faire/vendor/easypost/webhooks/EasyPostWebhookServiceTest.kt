package com.faire.vendor.easypost.webhooks

import com.faire.common.fromJson
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.easypost.EasyPostTracker
import com.faire.proto.easypost.EasyPostTrackerEvent
import com.faire.vendor.easypost.jobs.EasyPostTrackerEventJob
import com.google.gson.Gson
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
internal class EasyPostWebhookServiceTest {
    private val jobPublisher = mockk<JobPublisher>(relaxed = true)

    private val service = EasyPostWebhookService(jobPublisher = jobPublisher)

    private var publishedJob: EasyPostTrackerEventJob? = null

    @BeforeEach
    fun setUp() {
        publishedJob = null
        every { jobPublisher.publish(any<EasyPostTrackerEventJob>()) } answers {
            publishedJob = firstArg()
        }
    }

    @Test
    fun `example event can be deserialized into an EasyPostWebhookEvent`() {
        // Tracker inside this event was obtained from https://docs.easypost.com/docs/trackers#retrieve-a-tracker
        val exampleEvent = """{
      "id": "evt_...",
      "object": "Event",
      "mode": "test",
      "description": "tracker.updated",
      "previous_attributes": {"status": "unknown"},
      "pending_urls": ["example.com/easypost-webhook"],
      "completed_urls": [],
      "created_at": "2022-10-17T17:18:08Z",
      "updated_at": "2022-10-17T17:18:08Z",
      "result": {
        "id": "trk_f7ed99b497a944fb84f99bf6a9a5f8ea",
        "object": "Tracker",
        "mode": "test",
        "tracking_code": "9461200106068143633117",
        "status": "pre_transit",
        "status_detail": "status_update",
        "created_at": "2022-10-17T17:18:08Z",
        "updated_at": "2022-10-17T17:18:08Z",
        "signed_by": null,
        "weight": null,
        "est_delivery_date": "2022-10-17T17:18:08Z",
        "shipment_id": "shp_b3b2b84b0ad14a2ca926ab8fddd02ef2",
        "carrier": "USPS",
        "tracking_details": [
          {
            "object": "TrackingDetail",
            "message": "Pre-Shipment Info Sent to USPS",
            "description": null,
            "status": "pre_transit",
            "status_detail": "status_update",
            "datetime": "2022-09-17T17:18:08Z",
            "source": "USPS",
            "carrier_code": null,
            "tracking_location": {
              "object": "TrackingLocation",
              "city": null,
              "state": null,
              "country": null,
              "zip": null
            }
          },
          {
            "object": "TrackingDetail",
            "message": "Shipping Label Created",
            "description": null,
            "status": "pre_transit",
            "status_detail": "status_update",
            "datetime": "2022-09-18T05:55:08Z",
            "source": "USPS",
            "carrier_code": null,
            "tracking_location": {
              "object": "TrackingLocation",
              "city": "HOUSTON",
              "state": "TX",
              "country": null,
              "zip": "77063"
            }
          }
        ],
        "fees": [],
        "carrier_detail": {
          "object": "CarrierDetail",
          "service": "First-Class Package Service",
          "container_type": null,
          "est_delivery_date_local": null,
          "est_delivery_time_local": null,
          "origin_location": "HOUSTON TX, 77001",
          "origin_tracking_location": {
            "object": "TrackingLocation",
            "city": "HOUSTON",
            "state": "TX",
            "country": null,
            "zip": "77063"
          },
          "destination_location": "CHARLESTON SC, 29401",
          "destination_tracking_location": null,
          "guaranteed_delivery_date": null,
          "alternate_identifier": null,
          "initial_delivery_attempt": null
        },
        "public_url": "https://track.easypost.com/djE6dHJrX2Y3ZWQ5OWI0OTdhOTQ0ZmI4NGY5OWJmNmE5YTVmOGVh"
      }
    }
        """.trimIndent()

        val event = Gson().fromJson<EasyPostTrackerEvent>(exampleEvent)

        assertThat(event.description).isEqualTo("tracker.updated")
        assertThat(event.result).isNotNull()

        with(event.result!!) {
            assertThat(id).isEqualTo("trk_f7ed99b497a944fb84f99bf6a9a5f8ea")
            assertThat(tracking_code).isEqualTo("9461200106068143633117")
            assertThat(status).isEqualTo(EasyPostTracker.Status.pre_transit)
            assertThat(shipment_id).isEqualTo("shp_b3b2b84b0ad14a2ca926ab8fddd02ef2")
        }
    }

    @Test
    fun `should skip non-tracker events`() {
        val event = trackerEvent(description = "batch.created")

        val isSuccess = service.handleTrackerEvent(event)

        assertThat(isSuccess).isTrue()
        assertThat(publishedJob).isNull()
    }

    @Test
    fun `should skip tracker events without a result payload`() {
        val event = EasyPostTrackerEvent(description = "tracker.updated", result = null)

        val isSuccess = service.handleTrackerEvent(event)

        assertThat(isSuccess).isTrue()
        assertThat(publishedJob).isNull()
    }

    @Test
    fun `should publish a tracker job for valid tracker events`() {
        val event = trackerEvent(description = "tracker.updated")

        val isSuccess = service.handleTrackerEvent(event)

        assertThat(isSuccess).isTrue()
        assertThat(publishedJob).isEqualTo(EasyPostTrackerEventJob(event))
    }

    private fun trackerEvent(description: String): EasyPostTrackerEvent {
        return EasyPostTrackerEvent(
            description = description,
            result = EasyPostTracker(
                id = "trk_123",
                shipment_id = "shp_123",
                tracking_code = "123456789",
            ),
        )
    }
}
