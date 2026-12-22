package com.faire.carts.actions

import com.faire.address.Country
import com.faire.address.GeoConstraints.EU_GEOCONSTRAINT
import com.faire.brands.BrandEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.TestSetupProduct
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.common.SupportArticle
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.proto.data.CountryGroup
import com.faire.proto.data.Disclaimer.Icon.CAUTION
import com.faire.proto.data.ProductOption
import com.faire.restricted_products.RestrictedProductType
import com.faire.restricted_products.TaxonomyRestrictionFixtures
import com.faire.settings.SettingsMutator
import com.faire.shipments.CoreShipmentSetting.GUARANTEED_DUTIES_TAXES_AND_FEES_ENABLED_251112
import com.faire.shipments.CoreUpfrontDtfSetting.ENABLE_STREAMLINED_DTF_IN_CARTS_AND_ORDER_CREATION_260910
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import com.faire.proto.currency.CurrencyUnit as ProtoCurrencyUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class UpdateCartApiTaxonomyRestrictionDisclaimersTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var taxonomyRestrictionFixtures: TaxonomyRestrictionFixtures

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var brand1: BrandEvent
    private lateinit var brand2: BrandEvent
    private lateinit var productCoffee: ProductEvent
    private lateinit var productOptionCoffee: ProductOptionEvent
    private lateinit var coffeeRestriction: String
    private lateinit var productTreeNuts: ProductEvent
    private lateinit var productOptionTreeNuts: ProductOptionEvent
    private lateinit var treeNutsRestriction: String
    private lateinit var productBabyOil: ProductEvent
    private lateinit var productOptionBabyOil: ProductOptionEvent
    private lateinit var babyOilRestriction: String

    @BeforeEach
    fun setup() {
        brand1 = testSetupHelper.createBrand()
        brand2 = testSetupHelper.createBrand()
        retailerUser = retailerUserTesterFactory.create(country = Country.ITA, currency = CurrencyUnit.EUR)
        val coffeeBeansTaxonomyType = testSetupHelper.createTaxonomyType("Coffee Beans")
        val treeNutsTaxonomyType = testSetupHelper.createTaxonomyType("Tree Nuts")
        val babyOilTaxonomyType = testSetupHelper.createTaxonomyType("Baby Oil")

        productCoffee = testSetupHelper.publishProduct(
            taxonomyTypeToken = coffeeBeansTaxonomyType.token,
            brandToken = brand1.token,
            minOrderQuantity = 6L,
        )
        productOptionCoffee = testSetupHelper.createProductOption(
            productToken = productCoffee.token,
            prices = listOf(
                ProductOption.Price(
                    geoConstraint = EU_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(20_00L, ProtoCurrencyUnit.USD),
                    retailPrice = moneyOf(40_00L, ProtoCurrencyUnit.USD),
                ),
            ),
        )
        productTreeNuts = testSetupHelper.publishProduct(
            taxonomyTypeToken = treeNutsTaxonomyType.token,
            brandToken = brand2.token,
        )
        productOptionTreeNuts = testSetupHelper.createProductOption(productTreeNuts.token)
        productBabyOil = testSetupHelper.publishProduct(
            taxonomyTypeToken = babyOilTaxonomyType.token,
            brandToken = brand1.token,
        )
        productOptionBabyOil = testSetupHelper.createProductOption(productBabyOil.token)

        coffeeRestriction = taxonomyRestrictionFixtures.getRestrictionLine(
            taxonomyToken = coffeeBeansTaxonomyType.token.id,
            taxonomyName = "Coffee Beans",
            country = Country.ITA,
            feeMinor = 85_00L,
            feeCurrency = ProtoCurrencyUnit.EUR,
            restrictedProductType = RestrictedProductType.FOOD,
            exemptedCountryGroup = CountryGroup.EUROPEAN_UNION,
            isBlocked = false,
        )
        treeNutsRestriction = taxonomyRestrictionFixtures.getRestrictionLine(
            taxonomyToken = treeNutsTaxonomyType.token.id,
            taxonomyName = "Tree Nuts",
            country = Country.ITA,
            feeMinor = 140_00L,
            feeCurrency = ProtoCurrencyUnit.EUR,
            restrictedProductType = RestrictedProductType.FOOD,
            exemptedCountryGroup = CountryGroup.EUROPEAN_UNION,
            isBlocked = false,
        )
        babyOilRestriction = taxonomyRestrictionFixtures.getRestrictionLine(
            taxonomyToken = babyOilTaxonomyType.token.id,
            taxonomyName = "Baby Oil",
            country = Country.ITA,
            feeMinor = 140_00L,
            feeCurrency = ProtoCurrencyUnit.EUR,
            restrictedProductType = RestrictedProductType.COSMETICS,
            exemptedCountryGroup = CountryGroup.EUROPEAN_UNION,
            isBlocked = false,
        )
        taxonomyRestrictionFixtures.uploadTaxonomyRestrictions(
            fileContent = babyOilRestriction + coffeeRestriction + treeNutsRestriction,
        )
    }

    @Test
    fun `cart response contains correct taxonomy restriction disclaimer`() {
        val cartResponse = retailerUser.addToCart(productCoffee, productOptionCoffee)
        // Taxonomy restriction disclaimer has "CAUTION" icon
        with(
            cartResponse.brandCarts.single { it.brandToken == productCoffee.brandToken.id }
                .disclaimers.single { it.icon?.name == "CAUTION" },
        ) {
            assertThat(message).isEqualTo(
                "Additional regulations and fees of approximately €85 may apply to imported products in the category: food " +
                    "(Italy).",
            )
            assertThat(icon).isEqualTo(CAUTION)
            assertThat(helpLink).contains(SupportArticle.IMPORTING_CONTROLLED_GOODS.id.toString())
        }
    }

    @Test
    fun `cart response with full block restriction auto-resolves blocked items`() {
        settingsMutator.writeSingleValue(GUARANTEED_DUTIES_TAXES_AND_FEES_ENABLED_251112, false)
        settingsMutator.writeSingleValue(ENABLE_STREAMLINED_DTF_IN_CARTS_AND_ORDER_CREATION_260910, false)
        setupITAFullBlock()

        val cartResponse = retailerUser.addToCart(productCoffee, productOptionCoffee, 6)
        val brandCart = cartResponse.brandCarts.single { it.brandToken == productCoffee.brandToken.id }
        assertThat(brandCart.disclaimers).isEmpty()
        assertThat(brandCart.checkoutDisclaimers).isEmpty()
    }

    @Test
    fun `cart response contains correct taxonomy restriction disclaimer with multiple restricted items`() {
        val cartResponse = retailerUser.addToCart(
            TestSetupProduct(productCoffee, listOf(productOptionCoffee)),
            TestSetupProduct(productBabyOil, listOf(productOptionBabyOil)),
        )

        assertThat(productCoffee.brandToken).isEqualTo(productBabyOil.brandToken)
        // Taxonomy restriction disclaimer has "CAUTION" icon
        with(cartResponse.brandCarts.single { it.brandToken == productCoffee.brandToken.id }.disclaimers.single { it.icon?.name == "CAUTION" }) {
            assertThat(message).startsWith(
                "Additional regulations and fees of approximately €225 may apply to imported products in the category:",
            )
            assertThat(message).contains("food").contains("cosmetics").endsWith("(Italy).")
            assertThat(icon).isEqualTo(CAUTION)
            assertThat(helpLink).contains(SupportArticle.IMPORTING_CONTROLLED_GOODS.id.toString())
        }
    }

    @Test
    fun `cart response contains correct taxonomy restriction disclaimer with products of different brands`() {
        val cartResponse = retailerUser.addToCart(
            TestSetupProduct(productCoffee, listOf(productOptionCoffee)),
            TestSetupProduct(productTreeNuts, listOf(productOptionTreeNuts)),
        )

        assertThat(productCoffee.brandToken).isNotEqualTo(productTreeNuts.brandToken)

        // Taxonomy restriction disclaimer has "CAUTION" icon
        with(cartResponse.brandCarts.single { it.brandToken == productCoffee.brandToken.id }.disclaimers.single { it.icon?.name == "CAUTION" }) {
            assertThat(message).isEqualTo(
                "Additional regulations and fees of approximately €85 may apply to imported products in the category: food " +
                    "(Italy).",
            )
            assertThat(icon).isEqualTo(CAUTION)
            assertThat(helpLink).contains(SupportArticle.IMPORTING_CONTROLLED_GOODS.id.toString())
        }

        // Taxonomy restriction disclaimer has "CAUTION" icon
        with(cartResponse.brandCarts.single { it.brandToken == productTreeNuts.brandToken.id }.disclaimers.single { it.icon?.name == "CAUTION" }) {
            assertThat(message).isEqualTo(
                "Additional regulations and fees of approximately €140 may apply to imported products in the category: " +
                    "food (Italy).",
            )
            assertThat(icon).isEqualTo(CAUTION)
            assertThat(helpLink).contains(SupportArticle.IMPORTING_CONTROLLED_GOODS.id.toString())
        }
    }

    private fun setupITAFullBlock() {
        val restrictionLine = taxonomyRestrictionFixtures.getRestrictionLine(
            taxonomyToken = productCoffee.taxonomyTypeToken!!.id,
            taxonomyName = "Coffee Beans",
            country = Country.ITA,
            feeMinor = 85_00L,
            feeCurrency = ProtoCurrencyUnit.EUR,
            restrictedProductType = RestrictedProductType.FOOD,
            exemptedCountryGroup = CountryGroup.EUROPEAN_UNION,
            isBlocked = true,
        )
        taxonomyRestrictionFixtures.uploadTaxonomyRestrictions(
            fileContent = restrictionLine,
        )
    }
}
