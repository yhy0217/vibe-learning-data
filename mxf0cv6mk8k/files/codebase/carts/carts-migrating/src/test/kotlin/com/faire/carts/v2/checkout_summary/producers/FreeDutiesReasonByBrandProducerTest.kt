package com.faire.carts.v2.checkout_summary.producers

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.Brand
import com.faire.proto.data.BrandOrder.FreeDutiesReason
import com.faire.proto.data.BrandOrder.FreeDutiesReason.INSIDER_FREE_DUTIES
import com.faire.proto.data.Retailer
import com.faire.proto.retailers.free_shipping.InsiderBrandBenefits
import com.faire.retailers.BrandCountryInfo
import com.faire.retailers.free_duties.FreeDutiesReasonChecker
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.entry
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.DUTIES)
internal class FreeDutiesReasonByBrandProducerTest {

    private val mockFreeDutiesReasonChecker = mockk<FreeDutiesReasonChecker>()

    private val producer = FreeDutiesReasonByBrandProducer(
        freeDutiesReasonChecker = mockFreeDutiesReasonChecker,
    )

    private val retailerToken = Token.generate<RETAILER>()
    private val retailer = Retailer(token = retailerToken.id)

    @Test
    fun `produce returns empty map when retailer token is null`() {
        val result = producer.produce(
            retailer = Retailer(),
            brands = mapOf(),
            destinationCountry = null,
            insiderBenefitsByBrand = mapOf(),
            ddpWhitelistedByBrandToken = mapOf(),
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `produce returns empty map when the destination country is unknown`() {
        val result = producer.produce(
            retailer = retailer,
            brands = mapOf(Token.generate<BRAND>() to createBrand()),
            destinationCountry = null,
            insiderBenefitsByBrand = mapOf(),
            ddpWhitelistedByBrandToken = mapOf(),
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `produce checks free duties from each brand origin to the destination country`() {
        val brandToken = Token.generate<BRAND>()
        val brand = createBrand()
        every {
            mockFreeDutiesReasonChecker.getFreeDutiesReasonByCountries(
                retailerToken = retailerToken,
                sourceCountry = Country.USA,
                destinationCountry = Country.DEU,
                applicableMembershipBenefits = null,
                brandCountryInfo = BrandCountryInfo(
                    token = brandToken,
                    shipsFromCountry = Country.from(brand.shipsFromCountry),
                    basedInCountry = Country.from(brand.basedIn),
                ),
                ddpWhitelisted = false,
            )
        } returns INSIDER_FREE_DUTIES

        val result: Map<Token<BRAND>, FreeDutiesReason?> = producer.produce(
            retailer = retailer,
            brands = mapOf(brandToken to brand),
            destinationCountry = Country.DEU,
            insiderBenefitsByBrand = mapOf(),
            ddpWhitelistedByBrandToken = mapOf(brandToken to false),
        )

        assertThat(result).containsExactly(entry(brandToken, INSIDER_FREE_DUTIES))
    }

    @Test
    fun `produce passes membership benefits per brand to checker`() {
        val brandToken = Token.generate<BRAND>()
        val brand = createBrand()
        val benefits = mockk<ApplicableMembershipBenefits>()
        val insiderBenefits = mockk<InsiderBrandBenefits> {
            every { applicableMembershipBenefits } returns benefits
        }
        every {
            mockFreeDutiesReasonChecker.getFreeDutiesReasonByCountries(
                retailerToken = retailerToken,
                sourceCountry = Country.USA,
                destinationCountry = Country.DEU,
                applicableMembershipBenefits = benefits,
                brandCountryInfo = any(),
                ddpWhitelisted = false,
            )
        } returns INSIDER_FREE_DUTIES

        val result = producer.produce(
            retailer = retailer,
            brands = mapOf(brandToken to brand),
            destinationCountry = Country.DEU,
            insiderBenefitsByBrand = mapOf(brandToken to insiderBenefits),
            ddpWhitelistedByBrandToken = mapOf(brandToken to false),
        )

        assertThat(result).containsExactly(entry(brandToken, INSIDER_FREE_DUTIES))
    }

    @Test
    fun `produce passes the batched DDP whitelist result through to the checker`() {
        val brandToken = Token.generate<BRAND>()
        val brand = createBrand()
        every {
            mockFreeDutiesReasonChecker.getFreeDutiesReasonByCountries(
                retailerToken = retailerToken,
                sourceCountry = Country.USA,
                destinationCountry = Country.DEU,
                applicableMembershipBenefits = null,
                brandCountryInfo = any(),
                ddpWhitelisted = true,
            )
        } returns null

        val result = producer.produce(
            retailer = retailer,
            brands = mapOf(brandToken to brand),
            destinationCountry = Country.DEU,
            insiderBenefitsByBrand = mapOf(),
            ddpWhitelistedByBrandToken = mapOf(brandToken to true),
        )

        assertThat(result).containsExactly(entry(brandToken, null))
    }

    private fun createBrand(): Brand = Brand(
        token = Token.generate<BRAND>().id,
        name = "Test Brand",
        basedIn = Country.USA.name,
        shipsFromCountry = Country.USA.name,
    )
}
