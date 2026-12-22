package com.faire.layout.shipments

import com.faire.address.Country
import com.faire.catalogs.products.createProductCertification
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.shipments.LayoutImportShipmentInfoGenerator.ShipmentDuties
import com.faire.proto.data.Brand
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.ProductCertificationType
import com.faire.proto.data.Retailer
import com.faire.shipments.BrandShippingPreferenceEvent
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val USA_TARIFFS_HELP_LINK = "https://www.faire.com/support/articles/33595958349979?section=4"
private const val USMCA_HELP_LINK = "https://www.faire.com/support/articles/360031133351?section=8"
private const val USMCA_FREE_DUTIES_ELIGIBILITY_TEXT = "USMCA compliant & may be eligible for free duties."

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class LayoutImportShipmentInfoGeneratorTest {
    @MiskTestModule val module = TestLayoutAppModule()

    @Inject private lateinit var generator: LayoutImportShipmentInfoGenerator
    @Inject private lateinit var serviceEventFixture: ServiceEventFixture
    @Inject private lateinit var testSetupHelper: TestSetupHelper
    @Inject private lateinit var eventBus: TestEventBus

    private fun whitelistBrandForDdp(brandToken: Token<BRAND>) {
        eventBus.simulatePublish(BrandShippingPreferenceEvent(brandToken = brandToken, version = 0L, ddpWhitelisted = true))
    }

    private fun createBrand(shipsFrom: Country): Brand {
        val brandEvent = testSetupHelper.createBrand(
            shipsFromCountry = shipsFrom,
            basedInCountry = shipsFrom,
        )
        return Brand(
            token = brandEvent.token.id,
            shipsFrom = shipsFrom.name,
            shipsFromCountry = shipsFrom.name,
            basedIn = shipsFrom.name,
        )
    }

    private fun retailer(country: Country): Retailer = Retailer(
        token = Token.generate<RETAILER>().id,
        country = country.name,
    )

    private fun usmcaCompliantProduct(): Token<PRODUCT> {
        val productToken = Token.generate<PRODUCT>()
        serviceEventFixture.createProductCertification(
            productToken = productToken,
            certificationType = ProductCertificationType.USMCA,
        )
        return productToken
    }

    private fun dutyStatusFor(
        retailerCountry: Country,
        brandShipsFrom: Country,
        productToken: Token<PRODUCT>? = null,
    ): LayoutImportShipmentInfoGenerator.ProductPageShipsFromInfo = generator.generateForProductPage(
        retailer = retailer(retailerCountry),
        brand = createBrand(shipsFrom = brandShipsFrom),
        productToken = productToken,
        madeInCountry = null,
    )

    @Test
    fun `no shipping and duties messages for a logged out session`() {
        val brand = createBrand(shipsFrom = Country.CHN)

        assertThat(generator.getShippingAndDutiesMessages(retailer = null, brand = brand)).isEmpty()
    }

    @Test
    fun `no shipping and duties messages for north american retailers`() {
        val brand = createBrand(shipsFrom = Country.CHN)

        assertThat(generator.getShippingAndDutiesMessages(retailer(Country.USA), brand)).isEmpty()
        assertThat(generator.getShippingAndDutiesMessages(retailer(Country.CAN), brand)).isEmpty()
    }

    @Test
    fun `domestic shipments report no duties`() {
        val brand = createBrand(shipsFrom = Country.USA)

        val info = generator.generateForProductPage(
            retailer = retailer(Country.USA),
            brand = brand,
            productToken = null,
            madeInCountry = null,
        )

        with(info) {
            assertThat(dutyStatus).isEqualTo(ShipmentDuties.NO_DUTIES)
            assertThat(message.type).isEqualTo(InformationMessage.Type.SHIPS_FROM)
            assertThat(message.text).isEqualTo("Ships from United States")
        }
    }

    @Test
    fun `a logged out session reports no duties`() {
        val brand = createBrand(shipsFrom = Country.CHN)

        val info = generator.generateForProductPage(
            retailer = null,
            brand = brand,
            productToken = null,
            madeInCountry = null,
        )

        assertThat(info.dutyStatus).isEqualTo(ShipmentDuties.NO_DUTIES)
    }

    @Test
    fun `us retailers buying across a border get the tariffs message with a help link`() {
        val brand = createBrand(shipsFrom = Country.CHN)

        val info = generator.generateForProductPage(
            retailer = retailer(Country.USA),
            brand = brand,
            productToken = null,
            madeInCountry = null,
        )

        with(info) {
            assertThat(dutyStatus).isEqualTo(ShipmentDuties.USA_DUTIES)
            assertThat(message.text).isEqualTo("Import duties apply: Ships from China.")
            assertThat(message.ctaText).isEqualTo("Learn more")
            assertThat(message.helpLink).isNotNull()
        }
    }

    @Test
    fun `the duties message names the made-in country when it is known`() {
        val brand = createBrand(shipsFrom = Country.CHN)

        val info = generator.generateForProductPage(
            retailer = retailer(Country.USA),
            brand = brand,
            productToken = null,
            madeInCountry = Country.VNM,
        )

        assertThat(info.message.text).isEqualTo("Import duties apply: Made in Vietnam, ships from China.")
    }

    @Test
    fun `intra eu shipments report no duties`() {
        val brand = createBrand(shipsFrom = Country.DEU)

        val info = generator.generateForProductPage(
            retailer = retailer(Country.FRA),
            brand = brand,
            productToken = null,
            madeInCountry = null,
        )

        assertThat(info.dutyStatus).isEqualTo(ShipmentDuties.NO_DUTIES)
    }

    @Test
    fun `resolves ships from country from the brand replica`() {
        val brandEvent = testSetupHelper.createBrand(
            shipsFromCountry = Country.ITA,
            basedInCountry = Country.USA,
        )
        val brand = Brand(token = brandEvent.token.id, shipsFrom = null, basedIn = Country.USA.name)

        val info = generator.generateForProductPage(
            retailer = retailer(Country.ITA),
            brand = brand,
            productToken = null,
            madeInCountry = null,
        )

        assertThat(info.dutyStatus).isEqualTo(ShipmentDuties.NO_DUTIES)
        assertThat(info.message.text).isEqualTo("Ships from Italy")
    }

    /*
     * The cases below are ported from the monolith's RealImportShipmentInfoGeneratorTest, which asserts on
     * getProductPageShipsFromContext. That indirection isn't part of this port's surface, so each case drives
     * generateForProductPage and asserts the resulting duty status — and, where the monolith checked a
     * LinkedShipsFromContext help link, the rendered message's help link instead.
     */

    @Test
    fun `non-US cross-border shipment resolves to plain duties`() {
        val info = dutyStatusFor(retailerCountry = Country.GBR, brandShipsFrom = Country.CAN)

        assertThat(info.dutyStatus).isEqualTo(ShipmentDuties.DUTIES)
    }

    @Test
    fun `usmca compliant product to a us retailer resolves to usmca duties with the usmca help link`() {
        val info = dutyStatusFor(
            retailerCountry = Country.USA,
            brandShipsFrom = Country.MEX,
            productToken = usmcaCompliantProduct(),
        )

        with(info) {
            assertThat(dutyStatus).isEqualTo(ShipmentDuties.USMCA_DUTIES)
            assertThat(message.text).isEqualTo(USMCA_FREE_DUTIES_ELIGIBILITY_TEXT)
            assertThat(message.ctaText).isEqualTo("Learn more")
            assertThat(message.helpLink).isEqualTo(USMCA_HELP_LINK)
        }
    }

    @Test
    fun `usmca compliant product to a canadian retailer resolves to usmca duties`() {
        val info = dutyStatusFor(
            retailerCountry = Country.CAN,
            brandShipsFrom = Country.USA,
            productToken = usmcaCompliantProduct(),
        )

        assertThat(info.dutyStatus).isEqualTo(ShipmentDuties.USMCA_DUTIES)
    }

    @Test
    fun `usmca compliant product to a mexican retailer resolves to usmca duties`() {
        val info = dutyStatusFor(
            retailerCountry = Country.MEX,
            brandShipsFrom = Country.CAN,
            productToken = usmcaCompliantProduct(),
        )

        assertThat(info.dutyStatus).isEqualTo(ShipmentDuties.USMCA_DUTIES)
    }

    @Test
    fun `non usmca compliant product from a usmca country to a us retailer resolves to usa duties`() {
        val info = dutyStatusFor(
            retailerCountry = Country.USA,
            brandShipsFrom = Country.MEX,
            productToken = Token.generate<PRODUCT>(),
        )

        assertThat(info.dutyStatus).isEqualTo(ShipmentDuties.USA_DUTIES)
    }

    @Test
    fun `usmca compliant product shipping to a non usmca country resolves to plain duties`() {
        val info = dutyStatusFor(
            retailerCountry = Country.FRA,
            brandShipsFrom = Country.MEX,
            productToken = usmcaCompliantProduct(),
        )

        assertThat(info.dutyStatus).isEqualTo(ShipmentDuties.DUTIES)
    }

    @Test
    fun `usmca compliant product from a non usmca country to a us retailer resolves to usa duties`() {
        val info = dutyStatusFor(
            retailerCountry = Country.USA,
            brandShipsFrom = Country.FRA,
            productToken = usmcaCompliantProduct(),
        )

        assertThat(info.dutyStatus).isEqualTo(ShipmentDuties.USA_DUTIES)
    }

    @Test
    fun `usmca compliant product from a usmca country to a non usmca retailer resolves to plain duties`() {
        val info = dutyStatusFor(
            retailerCountry = Country.GBR,
            brandShipsFrom = Country.USA,
            productToken = usmcaCompliantProduct(),
        )

        assertThat(info.dutyStatus).isEqualTo(ShipmentDuties.DUTIES)
    }

    @Test
    fun `a missing product token cannot establish usmca compliance and resolves to usa duties`() {
        val info = dutyStatusFor(retailerCountry = Country.USA, brandShipsFrom = Country.MEX)

        assertThat(info.dutyStatus).isEqualTo(ShipmentDuties.USA_DUTIES)
        assertThat(info.message.helpLink).isEqualTo(USA_TARIFFS_HELP_LINK)
    }

    @Test
    fun `a DDP-whitelisted brand reports no duties even when shipping to the US`() {
        val brandEvent = testSetupHelper.createBrand(shipsFromCountry = Country.CHN, basedInCountry = Country.CHN)
        whitelistBrandForDdp(brandEvent.token)
        val brand = Brand(token = brandEvent.token.id, shipsFrom = Country.CHN.name, shipsFromCountry = Country.CHN.name)

        val info = generator.generateForProductPage(
            retailer = retailer(Country.USA),
            brand = brand,
            productToken = null,
            madeInCountry = null,
        )

        assertThat(info.dutyStatus).isEqualTo(ShipmentDuties.NO_DUTIES)
    }
}
