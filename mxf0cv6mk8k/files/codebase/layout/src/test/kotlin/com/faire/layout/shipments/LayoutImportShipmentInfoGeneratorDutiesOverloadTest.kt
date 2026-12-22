package com.faire.layout.shipments

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.shipments.LayoutImportShipmentInfoGenerator.ShipmentDuties
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_DUTIES
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_SHIPPING
import com.faire.proto.data.Brand
import com.faire.proto.data.Retailer
import com.faire.retailers.free_duties.FreeDutiesReasonChecker
import com.faire.retailers.insider.CoreInsiderBenefitService
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
internal class LayoutImportShipmentInfoGeneratorDutiesOverloadTest {
    private val freeDutiesReasonChecker = mockk<FreeDutiesReasonChecker>()
    private val insiderBenefitService = mockk<CoreInsiderBenefitService>()

    private val generator = LayoutImportShipmentInfoGenerator(
        actionScopedRequestInformation = mockk(),
        ddpBrandEligibilityChecker = mockk(),
        freeDutiesReasonChecker = freeDutiesReasonChecker,
        insiderBenefitService = insiderBenefitService,
        insiderEligibilityService = mockk(),
        internationalFreeShippingChecker = mockk(),
        productCertificationMapFetcher = mockk(),
        retailerHasInternationalOrdersCache = mockk(),
        settings = mockk(),
        shipFromCountryResolver = mockk(),
        stringTranslator = mockk(),
        transactor = mockk(),
        urlFactoryBuilderProvider = mockk(),
    )

    private val brandToken = Token.generate<BRAND>()
    private val brand = Brand(
        token = brandToken.id,
        shipsFrom = Country.CAN.name,
        shipsFromCountry = Country.CAN.name,
        basedIn = Country.CAN.name,
    )
    private val retailer = Retailer(token = Token.generate<RETAILER>().id, country = Country.GBR.name)
    private var ownLookups = 0

    @BeforeEach
    fun setUp() {
        every { freeDutiesReasonChecker.getFreeDutiesReason(any(), any(), any(), any(), any(), any()) } returns null
        every { freeDutiesReasonChecker.isPromoEnabled(any()) } returns false
        every { insiderBenefitService.getBenefitsByBrand(any(), any()) } answers {
            ownLookups++
            mapOf()
        }
    }

    @Test
    fun `a passed map with free duties is used instead of the generator's own insider lookup`() {
        val benefits = mapOf(brandToken to ApplicableMembershipBenefits(benefits = listOf(INSIDER_FREE_DUTIES)))

        val status = generator.getShipmentDutiesStatus(retailer, brand, Country.CAN, benefits, productToken = null)

        assertThat(status).isEqualTo(ShipmentDuties.INSIDER_ELIGIBLE_DUTIES)
        assertThat(ownLookups).isEqualTo(0)
    }

    @Test
    fun `a passed map without free duties resolves to plain duties without the own lookup`() {
        val benefits = mapOf(brandToken to ApplicableMembershipBenefits(benefits = listOf(INSIDER_FREE_SHIPPING)))

        val status = generator.getShipmentDutiesStatus(retailer, brand, Country.CAN, benefits, productToken = null)

        assertThat(status).isEqualTo(ShipmentDuties.DUTIES)
        assertThat(ownLookups).isEqualTo(0)
    }

    @Test
    fun `an empty passed map is not treated as missing`() {
        val status = generator.getShipmentDutiesStatus(retailer, brand, Country.CAN, mapOf(), productToken = null)

        assertThat(status).isEqualTo(ShipmentDuties.DUTIES)
        assertThat(ownLookups).isEqualTo(0)
    }

    @Test
    fun `a null map falls back to the own insider lookup`() {
        every { insiderBenefitService.getBenefitsByBrand(retailer, listOf(brand)) } returns
            mapOf(brandToken to ApplicableMembershipBenefits(benefits = listOf(INSIDER_FREE_DUTIES)))

        val status = generator.getShipmentDutiesStatus(
            retailer = retailer,
            brand = brand,
            shipsFromCountry = Country.CAN,
            insiderBrandBenefits = null,
            productToken = null,
        )

        assertThat(status).isEqualTo(ShipmentDuties.INSIDER_ELIGIBLE_DUTIES)
    }

    @Test
    fun `the PDP entry point still does its own insider lookup`() {
        every { insiderBenefitService.getBenefitsByBrand(retailer, listOf(brand)) } answers {
            ownLookups++
            mapOf(brandToken to ApplicableMembershipBenefits(benefits = listOf(INSIDER_FREE_DUTIES)))
        }

        val status = generator.getShipmentDutiesStatus(retailer, brand, Country.CAN, productToken = null)

        assertThat(status).isEqualTo(ShipmentDuties.INSIDER_ELIGIBLE_DUTIES)
        assertThat(ownLookups).isEqualTo(1)
    }

    @Test
    fun `the PDP entry point does not swallow insider lookup failures`() {
        every { insiderBenefitService.getBenefitsByBrand(any(), any()) } throws IllegalStateException("retailers down")

        assertThatThrownBy {
            generator.getShipmentDutiesStatus(retailer, brand, Country.CAN, productToken = null)
        }.isInstanceOf(IllegalStateException::class.java).hasMessage("retailers down")
    }

    @Test
    fun `both entry points agree on the cases that never reach the insider lookup`() {
        val sameCountryRetailer = Retailer(token = retailer.token, country = Country.CAN.name)
        val usRetailer = Retailer(token = retailer.token, country = Country.USA.name)

        assertThat(listOf(null, sameCountryRetailer, usRetailer)).allSatisfy { candidate ->
            assertThat(generator.getShipmentDutiesStatus(candidate, brand, Country.CAN, productToken = null))
                .`as`("retailer country %s", candidate?.country)
                .isEqualTo(generator.getShipmentDutiesStatus(candidate, brand, Country.CAN, mapOf(), productToken = null))
        }
        assertThat(generator.getShipmentDutiesStatus(null, brand, Country.CAN, productToken = null))
            .isEqualTo(ShipmentDuties.NO_DUTIES)
        assertThat(generator.getShipmentDutiesStatus(sameCountryRetailer, brand, Country.CAN, productToken = null))
            .isEqualTo(ShipmentDuties.NO_DUTIES)
        assertThat(generator.getShipmentDutiesStatus(usRetailer, brand, Country.CAN, productToken = null))
            .isEqualTo(ShipmentDuties.USA_DUTIES)
    }
}
