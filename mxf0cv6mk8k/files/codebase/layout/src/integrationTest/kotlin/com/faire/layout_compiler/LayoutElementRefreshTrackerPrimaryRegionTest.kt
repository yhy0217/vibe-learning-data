package com.faire.layout_compiler

import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.layout.TestLayoutAppModulePrimaryRegion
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
internal class LayoutElementRefreshTrackerPrimaryRegionTest {
    @MiskTestModule
    val module = TestLayoutAppModulePrimaryRegion()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var layoutElementRefreshTracker: RealLayoutElementRefreshTracker

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var eventBus: TestEventBus

    @Test
    fun `test primary region stores refresh date directly to database without publishing event`() {
        val identifier = "primary-region-identifier"
        val displayPage = DisplayPage.HOMEPAGE
        val currentTime = clock.currentDateTime()

        // Clear any existing events
        eventBus.clearEvents<LayoutElementRefreshEvent>()

        // Store refresh date in primary region
        layoutElementRefreshTracker.storeRefreshDate(identifier, displayPage)

        // Verify data was written directly to database
        val storedRefresh = transactor.callPrimaryReadOnly { session ->
            DbLayoutElementRefreshV2.get(session, identifier, displayPage, "us-east-1")
        }

        assertThat(storedRefresh).isNotNull()
        assertThat(storedRefresh?.lastRefresh).isEqualTo(currentTime)
        assertThat(storedRefresh?.cid?.region).isEqualTo("us-east-1")

        // Verify NO event was published (primary region writes directly to DB)
        val publishedEvents = eventBus.takeEvents<LayoutElementRefreshEvent>()
        assertThat(publishedEvents).isEmpty()
    }
}
