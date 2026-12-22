package com.faire.retailers

import com.faire.common.toToken
import com.faire.core.cache.WireCache
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.DbRetailer.Companion.getRetailer
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.RETAILERS)
internal class LayoutRetailerWireCacheTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var wireCache: WireCache

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `given a non-existent retailer token returns null`() {
        assertThat(wireCache.getRetailer("r_123".toToken())).isNull()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `wire cache will be updated for layout retailer`() {
        val retailer = testSetupHelper.createRetailer(name = "Test Retailer")

        val original = wireCache.getRetailer(retailer.token)
        assertThat(original?.token).isEqualTo(retailer.token.id)
        assertThat(original?.name).isEqualTo("Test Retailer")

        testSetupHelper.updateRetailer(retailer.token) {
            it.copy(name = "Updated Retailer")
        }

        val updated = wireCache.getRetailer(retailer.token)
        assertThat(updated?.name).isEqualTo("Updated Retailer")
    }
}
