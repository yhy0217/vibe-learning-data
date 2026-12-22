package com.faire.retailers.insider.producers

import com.faire.carts.CartBrandFixture
import com.faire.carts.InsiderBenefitServiceRetailerFixture
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.retailers.insider.CoreInsiderBenefitService
import com.faire.retailers.insider.CoreInsiderBenefitService.InsiderBenefitsFetcherBrand
import com.faire.test.asserts.containsExactly
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.INSIDER)
internal class CartsBrandInsiderBenefitsProducerTest {
    private val coreInsiderBenefitServiceStub = mockk<CoreInsiderBenefitService>()
    private val producer = CartsBrandInsiderBenefitsProducer(coreInsiderBenefitServiceStub)

    @Test
    fun `produces returns empty map when hasEligibleInsiderMembership is false`() {
        val brandToken = Token.generate<BRAND>()
        val insiderBenefitsFetcherBrandsByToken = mapOf(
            brandToken to createInsiderBenefitsFetcherBrand(brandToken),
        )
        val insiderRetailer = InsiderBenefitServiceRetailerFixture.create()

        val result = producer.produces(
            insiderBenefitsFetcherBrandsByToken = insiderBenefitsFetcherBrandsByToken,
            insiderBenefitServiceRetailer = insiderRetailer,
            hasEligibleInsiderMembership = false,
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `produces returns empty map when hasEligibleInsiderMembership is true but insiderBenefitServiceRetailer is null`() {
        val brandToken = Token.generate<BRAND>()
        val insiderBenefitsFetcherBrandsByToken = mapOf(brandToken to createInsiderBenefitsFetcherBrand(brandToken))

        val result = producer.produces(
            insiderBenefitsFetcherBrandsByToken = insiderBenefitsFetcherBrandsByToken,
            insiderBenefitServiceRetailer = null,
            hasEligibleInsiderMembership = true,
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `produces delegates to brandInsiderBenefitsProducer when hasEligibleInsiderMembership is true and retailer is not null`() {
        val brandToken = Token.generate<BRAND>()
        val insiderBenefitsFetcherBrandsByToken = mapOf(
            brandToken to createInsiderBenefitsFetcherBrand(brandToken),
        )
        val insiderRetailer = InsiderBenefitServiceRetailerFixture.create()
        val expectedBenefits = mapOf(
            brandToken to ApplicableMembershipBenefits(
                benefits = listOf(ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_DUTIES),
            ),
        )

        every {
            coreInsiderBenefitServiceStub.getBenefitsByBrands(
                brands = insiderBenefitsFetcherBrandsByToken.values,
                retailer = insiderRetailer,
            )
        } returns expectedBenefits

        val result = producer.produces(
            insiderBenefitsFetcherBrandsByToken = insiderBenefitsFetcherBrandsByToken,
            insiderBenefitServiceRetailer = insiderRetailer,
            hasEligibleInsiderMembership = true,
        )

        assertThat(result).containsExactly(brandToken to expectedBenefits.getValue(brandToken))
    }

    @Test
    fun `produces returns empty map when hasEligibleInsiderMembership is false even with valid inputs`() {
        val brandToken1 = Token.generate<BRAND>()
        val brandToken2 = Token.generate<BRAND>()
        val insiderBenefitsFetcherBrandsByToken = mapOf(
            brandToken1 to createInsiderBenefitsFetcherBrand(brandToken1),
            brandToken2 to createInsiderBenefitsFetcherBrand(brandToken2),
        )
        val insiderRetailer = InsiderBenefitServiceRetailerFixture.create()

        val result = producer.produces(
            insiderBenefitsFetcherBrandsByToken = insiderBenefitsFetcherBrandsByToken,
            insiderBenefitServiceRetailer = insiderRetailer,
            hasEligibleInsiderMembership = false,
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `produces handles multiple brands when hasEligibleInsiderMembership is true`() {
        val brandToken1 = Token.generate<BRAND>()
        val brandToken2 = Token.generate<BRAND>()
        val insiderBenefitsFetcherBrandsByToken = mapOf(
            brandToken1 to createInsiderBenefitsFetcherBrand(brandToken1),
            brandToken2 to createInsiderBenefitsFetcherBrand(brandToken2),
        )
        val insiderRetailer = InsiderBenefitServiceRetailerFixture.create()
        val expectedBenefits = mapOf(
            brandToken1 to ApplicableMembershipBenefits(
                benefits = listOf(ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_DUTIES),
            ),
            brandToken2 to ApplicableMembershipBenefits(
                benefits = listOf(ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_SHIPPING),
            ),
        )

        every {
            coreInsiderBenefitServiceStub.getBenefitsByBrands(
                brands = insiderBenefitsFetcherBrandsByToken.values,
                retailer = insiderRetailer,
            )
        } returns expectedBenefits

        val result = producer.produces(
            insiderBenefitsFetcherBrandsByToken = insiderBenefitsFetcherBrandsByToken,
            insiderBenefitServiceRetailer = insiderRetailer,
            hasEligibleInsiderMembership = true,
        )

        assertThat(result).containsExactly(
            brandToken1 to expectedBenefits.getValue(brandToken1),
            brandToken2 to expectedBenefits.getValue(brandToken2),
        )
    }

    @Test
    fun `produces handles empty insiderBenefitsFetcherBrandsByToken map`() {
        val insiderRetailer = InsiderBenefitServiceRetailerFixture.create()

        every {
            coreInsiderBenefitServiceStub.getBenefitsByBrands(
                brands = listOf(),
                retailer = insiderRetailer,
            )
        } returns mapOf()

        val result = producer.produces(
            insiderBenefitsFetcherBrandsByToken = mapOf(),
            insiderBenefitServiceRetailer = insiderRetailer,
            hasEligibleInsiderMembership = true,
        )

        assertThat(result).isEmpty()
    }

    private fun createInsiderBenefitsFetcherBrand(brandToken: Token<BRAND>): InsiderBenefitsFetcherBrand {
        val cartBrand = CartBrandFixture.create(token = brandToken)
        return InsiderBenefitsFetcherBrand(
            token = cartBrand.token,
            shipsFromCountry = cartBrand.inferredShipsFrom,
            basedIn = cartBrand.basedIn,
        )
    }
}
