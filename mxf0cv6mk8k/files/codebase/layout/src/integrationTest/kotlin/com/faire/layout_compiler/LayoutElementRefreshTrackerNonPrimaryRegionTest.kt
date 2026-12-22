package com.faire.layout_compiler

import com.faire.core.env.AwsRegion
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.layout.TestLayoutAppModuleEuWestRegion
import com.faire.layout.persistence.DbLayoutElementRefreshV2
import com.faire.persistence.Transactor
import com.faire.proto.data.LayoutElement.DisplayPage
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class LayoutElementRefreshTrackerNonPrimaryRegionTest {
    @MiskTestModule
    val module = TestLayoutAppModuleEuWestRegion()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var layoutElementRefreshTracker: RealLayoutElementRefreshTracker

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var awsRegion: AwsRegion

    @Test
    fun `test non-primary region publishes event and data appears after event consumption`() {
        val identifier = "non-primary-region-identifier"
        val displayPage = DisplayPage.HOMEPAGE
        val currentTime = clock.currentDateTime()

        // Assert that the test is configured correctly as non-primary region
        assertThat(awsRegion.region).isEqualTo("eu-west-1")
        assertThat(awsRegion.primaryRegion).isEqualTo("us-east-1")
        assertThat(awsRegion.isPrimaryRegion).isFalse()

        // Clear any existing events before the test
        eventBus.clearEvents<LayoutElementRefreshEvent>()

        // Initially, there should be no data in the database
        val beforeStore = transactor.callPrimaryReadOnly { session ->
            DbLayoutElementRefreshV2.get(session, identifier, displayPage, "eu-west-1")
        }
        assertThat(beforeStore).isNull()

        // Store refresh date in non-primary region
        // This should publish an event (not write to DB directly)
        // However, TestEventBus will auto-consume the event synchronously, so data will appear immediately
        layoutElementRefreshTracker.storeRefreshDate(identifier, displayPage)

        // Verify that an event WAS published (this confirms non-primary region behavior)
        val publishedEvents = eventBus.takeEvents<LayoutElementRefreshEvent>()
        assertThat(publishedEvents).hasSize(1)

        val publishedEvent = publishedEvents.first()
        assertThat(publishedEvent.identifier).isEqualTo(identifier)
        assertThat(publishedEvent.displayPage).isEqualTo(displayPage)
        assertThat(publishedEvent.region).isEqualTo("eu-west-1")
        assertThat(publishedEvent.lastRefresh).isEqualTo(currentTime)

        // Verify data IS in the database (TestEventBus auto-consumed the event and wrote to DB)
        // In production, there would be a delay between event publication and consumption,
        // but in tests, TestEventBus consumes events synchronously
        val storedRefresh = transactor.callPrimaryReadOnly { session ->
            DbLayoutElementRefreshV2.get(session, identifier, displayPage, "eu-west-1")
        }

        assertThat(storedRefresh).isNotNull()
        assertThat(storedRefresh?.lastRefresh).isEqualTo(currentTime)
        assertThat(storedRefresh?.cid?.region).isEqualTo("eu-west-1")
    }
}
