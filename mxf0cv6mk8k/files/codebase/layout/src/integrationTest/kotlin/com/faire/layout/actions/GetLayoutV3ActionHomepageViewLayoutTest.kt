package com.faire.layout.actions

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.time.TestClock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.getComponents
import com.faire.layout.users.RetailerUserTester
import com.faire.layout_compiler.LayoutElementCounterMetric
import com.faire.proto.data.DisplayPageType
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Disabled
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class GetLayoutV3ActionHomepageViewLayoutTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var clock: TestClock

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun beforeEach() {
        retailerUser = retailerUserTesterFactory.create()
    }

    @Test
    fun `retailer user returns non null ViewLayout`() {
        val viewLayout = retailerUser.getHomepageSDUIViewLayout()
        assertThat(viewLayout).isNotNull()
    }

    @Disabled("This test is ignored until all the recommenders are migrated")
    @Test
    fun `returns ViewLayout with correct logging data`() {
        val viewLayout = retailerUser.getHomepageSDUIViewLayout()
        with(viewLayout.loggingData!!) {
            assertThat(viewDisplayPage).isEqualTo(DisplayPageType.HOMEPAGE)
        }
    }

    @Disabled("This test is ignored until all the recommenders are migrated")
    @Test
    fun `homepage api will log layout element counter metrics`() {
        val homepageComponents = retailerUser.getHomepageSDUIViewLayout().getComponents()
        assertThat(homepageComponents).isNotEmpty()
        assertThatMetric(LayoutElementCounterMetric)
            .withAnyLabels()
            .hasCountOf(homepageComponents.size)
    }

    @Test
    fun `layout home marks feed section required for interactivity when feed is eligible`() {
        val feedEligibleRetailer = retailerUserTesterFactory.create(lastOrderAt = clock.currentDateTime())

        val homepageLayout = feedEligibleRetailer.getHomepageSDUIViewLayout()
        val filterablePaginatedSection = homepageLayout.content.singleOrNull {
            it.filterablePaginatedSection != null
        }

        assertThat(filterablePaginatedSection).isNotNull()
        assertThat(filterablePaginatedSection!!.isRequiredForInteractivity).isTrue()
    }
}
