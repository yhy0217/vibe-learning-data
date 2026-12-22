package com.faire.layout_compiler

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.layout.TestLayoutAppModule
import com.faire.proto.data.LayoutElement.DisplayPage
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class LayoutElementRefreshTrackerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var layoutElementRefreshTracker: RealLayoutElementRefreshTracker

    @Test
    fun `test store and get refresh date`() {
        val identifier = "test-identifier"
        val displayPage = DisplayPage.HOMEPAGE
        val currentTime = clock.currentDateTime()

        // Initially there should be no refresh date
        assertThat(layoutElementRefreshTracker.getRefreshDate(identifier, displayPage)).isNull()

        // Store a refresh date
        layoutElementRefreshTracker.storeRefreshDate(identifier, displayPage)

        // Verify the stored refresh date matches the current time
        assertThat(layoutElementRefreshTracker.getRefreshDate(identifier, displayPage)).isEqualTo(currentTime)
    }

    @Test
    fun `test update existing refresh date`() {
        val identifier = "test-identifier"
        val displayPage = DisplayPage.HOMEPAGE

        // Store initial refresh date
        val initialTime = clock.currentDateTime()
        layoutElementRefreshTracker.storeRefreshDate(identifier, displayPage)
        assertThat(layoutElementRefreshTracker.getRefreshDate(identifier, displayPage)).isEqualTo(initialTime)

        // Update with new refresh date
        clock.advance(1, TimeUnit.HOURS)
        val newTime = clock.currentDateTime()
        layoutElementRefreshTracker.storeRefreshDate(identifier, displayPage)
        assertThat(layoutElementRefreshTracker.getRefreshDate(identifier, displayPage)).isEqualTo(newTime)
    }

    @Test
    fun `test different identifiers and display pages have separate refresh dates`() {
        val identifier1 = "test-identifier-1"
        val identifier2 = "test-identifier-2"
        val displayPage1 = DisplayPage.HOMEPAGE
        val displayPage2 = DisplayPage.CATEGORY_PAGE

        val time1 = clock.currentDateTime()
        layoutElementRefreshTracker.storeRefreshDate(identifier1, displayPage1)

        clock.advance(1, TimeUnit.HOURS)
        val time2 = clock.currentDateTime()
        layoutElementRefreshTracker.storeRefreshDate(identifier2, displayPage2)

        // Verify each combination has its correct time
        assertThat(layoutElementRefreshTracker.getRefreshDate(identifier1, displayPage1)).isEqualTo(time1)
        assertThat(layoutElementRefreshTracker.getRefreshDate(identifier2, displayPage2)).isEqualTo(time2)

        // Verify other combinations are null
        assertThat(layoutElementRefreshTracker.getRefreshDate(identifier1, displayPage2)).isNull()
        assertThat(layoutElementRefreshTracker.getRefreshDate(identifier2, displayPage1)).isNull()
    }
}
