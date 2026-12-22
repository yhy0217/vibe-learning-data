package com.faire.brand.header

import com.faire.brand.promos.CondensedNoActionDisplayInfo
import com.faire.brand.seams.BrandPageShippingDetailsFactory
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_SHIPPING
import com.faire.proto.data.Brand
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.PromoDisplayText.PromoType.INSIDER_ELIGIBLE
import com.faire.proto.data.Retailer
import com.faire.proto.data.ShippingDetails
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class BrandViewHeaderShippingDetailsProducerTest {
    private val shippingDetailsFactory = mockk<BrandPageShippingDetailsFactory>()
    private val faireFulfillmentEligibilityChecker = mockk<FaireFulfillmentEligibilityChecker>()

    private val producer = BrandViewHeaderShippingDetailsProducer(
        shippingDetailsFactory = shippingDetailsFactory,
        faireFulfillmentEligibilityChecker = faireFulfillmentEligibilityChecker,
    )

    private val brandToken: Token<BRAND> = Token.generate()
    private val brand = Brand(token = brandToken.id, name = "Candle City")
    private val expectedShippingDetails = ShippingDetails(text = "Delivers by Jan 5-15")

    @Test
    fun `passes an empty insiderBrandBenefits map when applicableMembershipBenefits is null`() {
        every { faireFulfillmentEligibilityChecker.isFaireSourceBrand(brand) } returns false
        every {
            shippingDetailsFactory.build(
                brand = brand,
                retailer = null,
                insiderBrandBenefits = mapOf(),
                freeShippingDisplayText = null,
                isForFbfBenefits = false,
            )
        } returns expectedShippingDetails

        val result = producer.produce(
            brand = brand,
            retailer = null,
            evergreenFreeShippingDisplayInfo = null,
            applicableMembershipBenefits = null,
            isFaireSourceEligibleRetailer = false,
        )

        assertThat(result).isEqualTo(expectedShippingDetails)
    }

    @Test
    fun `keys insiderBrandBenefits by the brand token when applicableMembershipBenefits is present`() {
        val applicableMembershipBenefits = ApplicableMembershipBenefits(benefits = listOf(INSIDER_FREE_SHIPPING))
        val retailer = Retailer(token = Token.generate<RETAILER>().id)
        val freeShippingDisplayText = CondensedNoActionDisplayInfo(
            title = "Free shipping with Insider",
            type = INSIDER_ELIGIBLE,
            icon = FaireIcon(type = FaireIcon.Type.INSIDER_KEY),
        )
        every { faireFulfillmentEligibilityChecker.isFaireSourceBrand(brand) } returns false
        every {
            shippingDetailsFactory.build(
                brand = brand,
                retailer = retailer,
                insiderBrandBenefits = mapOf(brandToken to applicableMembershipBenefits),
                freeShippingDisplayText = freeShippingDisplayText,
                isForFbfBenefits = false,
            )
        } returns expectedShippingDetails

        val result = producer.produce(
            brand = brand,
            retailer = retailer,
            evergreenFreeShippingDisplayInfo = freeShippingDisplayText,
            applicableMembershipBenefits = applicableMembershipBenefits,
            isFaireSourceEligibleRetailer = false,
        )

        assertThat(result).isEqualTo(expectedShippingDetails)
    }

    @Test
    fun `isForFbfBenefits is true only when the retailer is Faire Source eligible and the brand is a Faire Source brand`() {
        every { faireFulfillmentEligibilityChecker.isFaireSourceBrand(brand) } returns true
        every {
            shippingDetailsFactory.build(
                brand = brand,
                retailer = null,
                insiderBrandBenefits = mapOf(),
                freeShippingDisplayText = null,
                isForFbfBenefits = true,
            )
        } returns expectedShippingDetails

        val result = producer.produce(
            brand = brand,
            retailer = null,
            evergreenFreeShippingDisplayInfo = null,
            applicableMembershipBenefits = null,
            isFaireSourceEligibleRetailer = true,
        )

        assertThat(result).isEqualTo(expectedShippingDetails)
    }

    @Test
    fun `isForFbfBenefits is false when the retailer is Faire Source eligible but the brand is not a Faire Source brand`() {
        every { faireFulfillmentEligibilityChecker.isFaireSourceBrand(brand) } returns false
        every {
            shippingDetailsFactory.build(
                brand = brand,
                retailer = null,
                insiderBrandBenefits = mapOf(),
                freeShippingDisplayText = null,
                isForFbfBenefits = false,
            )
        } returns expectedShippingDetails

        val result = producer.produce(
            brand = brand,
            retailer = null,
            evergreenFreeShippingDisplayInfo = null,
            applicableMembershipBenefits = null,
            isFaireSourceEligibleRetailer = true,
        )

        assertThat(result).isEqualTo(expectedShippingDetails)
    }
}
