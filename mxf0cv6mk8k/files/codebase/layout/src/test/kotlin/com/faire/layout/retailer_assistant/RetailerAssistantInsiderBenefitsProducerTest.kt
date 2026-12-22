package com.faire.layout.retailer_assistant

import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.retailers.insider.CoreInsiderBenefitService
import com.faire.retailers.insider.CoreInsiderBenefitService.InsiderBenefitServiceRetailer
import com.faire.retailers.insider.CoreInsiderBenefitService.InsiderBenefitsFetcherBrand
import com.faire.retailers.insider.InsiderBenefitsEligibilityResolver
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.AI_TOOLS)
internal class RetailerAssistantInsiderBenefitsProducerTest {
    private val brandToken = "b_brand".toToken<BRAND>()
    private val brand = InsiderBenefitsFetcherBrand(token = brandToken, shipsFromCountry = null, basedIn = null)
    private val brandsByToken = mapOf(brandToken to brand)
    private val retailer = InsiderBenefitServiceRetailer(
        token = "r_retailer".toToken<RETAILER>(),
        stateForInsider = null,
        latestMembershipState = null,
        latestMembershipVersion = null,
        latestMembershipFreeShippingAll = false,
        country = "USA",
        shippingCountry = "USA",
    )
    private val benefits = ApplicableMembershipBenefits(discountPercentage = 10)

    private val coreInsiderBenefitService = mockk<CoreInsiderBenefitService>()
    private val insiderBenefitsEligibilityResolver = mockk<InsiderBenefitsEligibilityResolver>()
    private val producer = RetailerAssistantInsiderBenefitsProducer(
        coreInsiderBenefitService = coreInsiderBenefitService,
        insiderBenefitsEligibilityResolver = insiderBenefitsEligibilityResolver,
    )

    @Test
    fun `returns no benefits without a lookup when there is no retailer`() {
        assertThat(producer.produces(retailer = null, brandsByToken = brandsByToken)).isEmpty()
        verify(exactly = 0) { insiderBenefitsEligibilityResolver.canHaveBenefits(any()) }
        verify(exactly = 0) { coreInsiderBenefitService.getBenefitsByBrands(any(), any()) }
    }

    @Test
    fun `returns no benefits without a lookup when there are no brands`() {
        assertThat(producer.produces(retailer = retailer, brandsByToken = mapOf())).isEmpty()
        verify(exactly = 0) { insiderBenefitsEligibilityResolver.canHaveBenefits(any()) }
        verify(exactly = 0) { coreInsiderBenefitService.getBenefitsByBrands(any(), any()) }
    }

    @Test
    fun `returns no benefits without a lookup for a retailer who cannot have Insider benefits`() {
        every { insiderBenefitsEligibilityResolver.canHaveBenefits(retailer) } returns false

        assertThat(producer.produces(retailer = retailer, brandsByToken = brandsByToken)).isEmpty()
        verify(exactly = 0) { coreInsiderBenefitService.getBenefitsByBrands(any(), any()) }
    }

    @Test
    fun `looks up the benefits once for a retailer who can have Insider benefits`() {
        every { insiderBenefitsEligibilityResolver.canHaveBenefits(retailer) } returns true
        every {
            coreInsiderBenefitService.getBenefitsByBrands(
                retailer = retailer,
                brands = match { it.toList() == listOf(brand) },
            )
        } returns mapOf(brandToken to benefits)

        assertThat(producer.produces(retailer = retailer, brandsByToken = brandsByToken))
            .isEqualTo(mapOf(brandToken to benefits))
        verify(exactly = 1) { coreInsiderBenefitService.getBenefitsByBrands(any(), any()) }
    }
}
