package com.faire.shipping.persistence

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.UserMilestone.BrandMilestone.BRAND_SEEN_GLOBAL_INSURANCE_OPT_IN_BANNER
import com.faire.shipments.shipping_profile.ShippingBrandMilestoneService
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.backend_views.ShippingBrandMilestoneSeeder
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class ShippingMilestonePersistenceTest {

    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var shippingBrandMilestoneSeeder: ShippingBrandMilestoneSeeder

    @Inject
    private lateinit var shippingBrandMilestoneService: ShippingBrandMilestoneService

    @Test
    fun `shipping service test code can create and fetch brand milestones`() {
        val brandToken = shippingBrandMilestoneSeeder.create(
            milestone = BRAND_SEEN_GLOBAL_INSURANCE_OPT_IN_BANNER,
        )

        assertThat(
            shippingBrandMilestoneService.getBrandMilestone(
                brandToken = brandToken,
                milestone = BRAND_SEEN_GLOBAL_INSURANCE_OPT_IN_BANNER,
            ),
        ).isEqualTo(1L)
    }
}
