package com.faire.brand

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.proto.data.Brand
import com.faire.proto.insider.InsiderModalRequest.InsiderModalContext.BRAND_PAGE
import com.faire.proto.insider.InsiderModalRequest.InsiderModalContext.FAIRE_SOURCE_BRAND_PAGE
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PAGE)
internal class BrandPageInsiderModalContextSelectorTest {
    private val faireFulfillmentEligibilityChecker = mockk<FaireFulfillmentEligibilityChecker>()
    private val selector = BrandPageInsiderModalContextSelector(faireFulfillmentEligibilityChecker)
    private val brand = Brand()

    @Test
    fun `is FAIRE_SOURCE_BRAND_PAGE for a Faire Source brand and eligible retailer`() {
        every { faireFulfillmentEligibilityChecker.isFaireSourceBrand(brand) } returns true

        assertThat(selector.getBrandPageInsiderModalContext(brand, isFbfBenefitsRetailer = true))
            .isEqualTo(FAIRE_SOURCE_BRAND_PAGE)
    }

    @Test
    fun `is BRAND_PAGE when the retailer is not Faire Source eligible`() {
        every { faireFulfillmentEligibilityChecker.isFaireSourceBrand(brand) } returns true

        assertThat(selector.getBrandPageInsiderModalContext(brand, isFbfBenefitsRetailer = false)).isEqualTo(BRAND_PAGE)
    }

    @Test
    fun `is BRAND_PAGE for a brand that is not Faire Source`() {
        every { faireFulfillmentEligibilityChecker.isFaireSourceBrand(brand) } returns false

        assertThat(selector.getBrandPageInsiderModalContext(brand, isFbfBenefitsRetailer = true)).isEqualTo(BRAND_PAGE)
    }
}
