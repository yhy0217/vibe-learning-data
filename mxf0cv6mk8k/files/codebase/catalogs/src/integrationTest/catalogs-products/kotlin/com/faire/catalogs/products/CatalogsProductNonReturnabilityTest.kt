package com.faire.catalogs.products

import com.faire.address.Country
import com.faire.api.isBadRequest
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyTypeTable
import com.faire.catalogs.products.service.ReturnabilityUpdater
import com.faire.catalogs.taxonomy.createTaxonomyType
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.catalogs.test.users.RetailerUserTester
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.moneyOf
import com.faire.core.protos.fieldmask.FieldMaskBuilder
import com.faire.core.protos.fieldmask.FieldMaskTree
import com.faire.core.protos.toBrandProductUpdate
import com.faire.core.time.TestClock
import com.faire.localization.LocaleKey
import com.faire.money.FakeConversionRateRetriever
import com.faire.orders.return_orders.CoreReturnOrderSetting
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.product.InsiderProductsSetting
import com.faire.product.ProductBuilder
import com.faire.product.addOrUpdatePrice
import com.faire.product.buildCanadaPrice
import com.faire.product.buildUkPrice
import com.faire.product.buildUsaPrice
import com.faire.product.getOption
import com.faire.products.taxonomy.createCategoryTreeNode
import com.faire.products.taxonomy.linkCategoryTreeNodeToTaxonomyType
import com.faire.proto.currency.CurrencyUnit.GBP
import com.faire.proto.data.Product
import com.faire.proto.data.Product.NonReturnableReason.CBD
import com.faire.proto.data.Product.NonReturnableReason.FACE_MASK
import com.faire.proto.data.Product.NonReturnableReason.HOLIDAY
import com.faire.proto.data.Product.NonReturnableReason.NOT_RETURNABLE_FOR_BRAND
import com.faire.proto.data.Product.NonReturnableReason.OVER_RETAIL_PRICE_LIMIT
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.product.BrandProductUpdate
import com.faire.settings.ProductSetting.MAX_RETURNABLE_PRODUCT_RETAIL_PRICE
import com.faire.settings.SettingsMutator
import com.faire.settings.types.HolidayConfig
import com.faire.settings.types.HolidayNonReturnableKeywordsConfig
import com.faire.taxonomy.TaxonomyCoreSettings
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit
import org.joda.money.CurrencyUnit.USD
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsProductNonReturnabilityTest {
    @MiskTestModule
    private val module = NonReusableCatalogsAppModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var returnabilityUpdater: ReturnabilityUpdater

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var conversionRateRetriever: FakeConversionRateRetriever

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var clock: TestClock

    private lateinit var adminUserTester: AdminUserTester
    private lateinit var brand: BrandEvent
    private lateinit var nonReturnablePartnerBrand: BrandEvent
    private lateinit var brandUserTester: BrandUserTester
    private lateinit var nonReturnableBrandUserTester: BrandUserTester
    private lateinit var retailerUserTester: RetailerUserTester

    private lateinit var returnableProduct: Product
    private lateinit var holidayProduct: Product
    private lateinit var faceMaskProduct: Product
    private lateinit var cbdProduct: Product
    private lateinit var nonReturnablePartnerBrandProduct: Product

    @BeforeEach
    fun setup() {
        clock.setNow(DateTime(2025, 12, 15, 11, 12, 13))

        retailerUserTester = retailerUserTesterFactory.signUp()
        adminUserTester = adminUserTesterFactory.create()
        brand = brandBuilderProvider.get().build()
        brandUserTester = brandUserTesterFactory.signUp(brand)
        nonReturnablePartnerBrand = brandBuilderProvider.get().build()
        nonReturnableBrandUserTester = brandUserTesterFactory.signUp(nonReturnablePartnerBrand)
        settingsMutator.writeSingleValue(
            InsiderProductsSetting.NON_RETURNABLE_PARTNER_BRANDS,
            setOf(nonReturnablePartnerBrand.token),
        )
        val coffeeBeanTaxonomyType = adminUserTester.createTaxonomyType("Coffee Beans")
        addTaxonomyTypeNameToFaceMaskSetting("Coffee Beans")
        val cbdTaxonomyType = adminUserTester.createTaxonomyType("Blanket")
        addTaxonomyTypeNameToCBDSetting("Blanket")
        val menTreeNodeToken = serviceEventFixture.createCategoryTreeNode(
            englishDisplayName = "Coffee Beans",
            parentNodeToken = null,
            position = 1,
            pathIdentifier = "coffee",
            treeLevel = 1,
        ).token
        serviceEventFixture.linkCategoryTreeNodeToTaxonomyType(
            taxonomyTypeToken = coffeeBeanTaxonomyType.token!!.toToken(),
            treeNodeTokens = listOf(menTreeNodeToken),
        )
        serviceEventFixture.linkCategoryTreeNodeToTaxonomyType(
            taxonomyTypeToken = cbdTaxonomyType.token!!.toToken(),
            treeNodeTokens = listOf(menTreeNodeToken),
        )

        returnableProduct = productBuilderProvider.get()
            .setName("Coffee mug")
            .setProductAndOptionPrice(
                wholesalePriceUsdCents = ProductBuilder.DEFAULT_WHOLESALE_PRICE,
                retailPriceUsdCents = 100_00L,
            )
            .build(brand)
        holidayProduct = productBuilderProvider.get()
            .setName("Christmas Carol")
            .build(brand)
        faceMaskProduct = productBuilderProvider.get()
            .setTaxonomyType("Coffee Beans")
            .setName("Regular Cloth Mask")
            .build(brand)
        cbdProduct = productBuilderProvider.get()
            .setTaxonomyType("Blanket")
            .setName("Green Oil")
            .build(brand)
        nonReturnablePartnerBrandProduct = productBuilderProvider.get().build(nonReturnablePartnerBrand)
    }

    @Test
    fun `holiday product can be edited to returnable`() {
        assertThat(holidayProduct.nonReturnableReason).isEqualTo(HOLIDAY)
        val updatedProduct = brandUserTester.updateProduct(
            holidayProduct.copy(
                name = "Good For You",
            ),
        ).product!!
        assertThat(updatedProduct.nonReturnableReason).isNull()
    }

    @Test
    fun `holiday product is returnable after holiday setting change and editing`() {
        assertThat(holidayProduct.nonReturnableReason).isEqualTo(HOLIDAY)
        settingsMutator.writeSingleValue(
            CoreReturnOrderSetting.NON_RETURNABLE_HOLIDAY_KEYWORD_CONFIGS,
            HolidayNonReturnableKeywordsConfig(
                holidayConfigs = setOf(
                    HolidayConfig(
                        holiday = "Holiday",
                        keywords = setOf("tree"),
                        holidayDate = "12/15",
                        cannotReturnDaysBefore = 3,
                        cannotReturnDaysAfter = 3,
                    ),
                ),
            ),
        )
        val fetchedProduct = retailerUserTester.getProductByToken(holidayProduct.token!!)
        assertThat(fetchedProduct.nonReturnableReason).isEqualTo(HOLIDAY)

        val updatedProduct = brandUserTester.updateProduct(
            holidayProduct.copy(
                name = "Christmas card",
            ),
        ).product!!
        assertThat(updatedProduct.nonReturnableReason).isNull()
    }

    @Test
    fun `returnable product can be edited to non returnable holiday product`() {
        assertThat(returnableProduct.nonReturnableReason).isNull()
        val updatedProduct = brandUserTester.updateProduct(
            returnableProduct.copy(
                name = "Christmas card",
            ),
        ).product!!
        assertThat(updatedProduct.nonReturnableReason).isEqualTo(HOLIDAY)
    }

    @Test
    fun `returnable product is non returnable after holiday setting change and editing`() {
        assertThat(returnableProduct.nonReturnableReason).isNull()
        settingsMutator.writeSingleValue(
            CoreReturnOrderSetting.NON_RETURNABLE_HOLIDAY_KEYWORD_CONFIGS,
            HolidayNonReturnableKeywordsConfig(
                holidayConfigs = setOf(
                    HolidayConfig(
                        holiday = "Holiday",
                        keywords = setOf("coffee"),
                        holidayDate = "12/15",
                        cannotReturnDaysBefore = 3,
                        cannotReturnDaysAfter = 3,
                    ),
                ),
            ),
        )
        val fetchedProduct = retailerUserTester.getProductByToken(returnableProduct.token!!)
        assertThat(fetchedProduct.nonReturnableReason).isNull()

        val updatedProduct = brandUserTester.updateProduct(
            holidayProduct.copy(
                name = "A coffee mug",
            ),
        ).product!!
        assertThat(updatedProduct.nonReturnableReason).isEqualTo(HOLIDAY)

        assertThat(retailerUserTester.getProductByToken(updatedProduct.token!!).nonReturnableReason)
            .isEqualTo(HOLIDAY)
    }

    @Test
    fun `non returnable keywords do not work outside the holiday season`() {
        assertThat(returnableProduct.nonReturnableReason).isNull()
        settingsMutator.writeSingleValue(
            CoreReturnOrderSetting.NON_RETURNABLE_HOLIDAY_KEYWORD_CONFIGS,
            HolidayNonReturnableKeywordsConfig(
                holidayConfigs = setOf(
                    HolidayConfig(
                        holiday = "Holiday",
                        keywords = setOf("coffee"),
                        holidayDate = "12/19",
                        cannotReturnDaysBefore = 3,
                        cannotReturnDaysAfter = 3,
                    ),
                ),
            ),
        )
        val fetchedProduct = retailerUserTester.getProductByToken(returnableProduct.token!!)
        assertThat(fetchedProduct.nonReturnableReason).isNull()

        val updatedProduct = brandUserTester.updateProduct(
            holidayProduct.copy(
                name = "A coffee mug",
            ),
        ).product!!
        assertThat(updatedProduct.nonReturnableReason).isNull()

        assertThat(retailerUserTester.getProductByToken(updatedProduct.token!!).nonReturnableReason)
            .isNull()
    }

    @Test
    fun `non-returnable facemask is keeps non-returnability when other fields are changed`() {
        addTaxonomyTypeNameToFaceMaskSetting("Coffee Beans")

        val product = productBuilderProvider.get()
            .setTaxonomyType("Coffee Beans")
            .setName("Regular Cloth Mask")
            .build(brand)

        brandUserTester.updateProduct(
            product.copy(
                name = "Mostly Regular Cloth Mask",
            ),
        )

        val response = brandUserTester.getProduct(product.token!!)
        assertThat(response.nonReturnableReason).isEqualTo(FACE_MASK)
    }

    @Test
    fun `non-returnable cbd product keeps non-returnability when other fields are changed`() {
        addTaxonomyTypeNameToCBDSetting("Blanket")

        val product = productBuilderProvider.get()
            .setTaxonomyType("Blanket")
            .setName("Green Oil")
            .build(brand)

        brandUserTester.updateProduct(
            product.copy(
                name = "Blue Oil",
            ),
        )

        val response = brandUserTester.getProduct(product.token!!)
        assertThat(response.nonReturnableReason).isEqualTo(CBD)
    }

    @Test
    fun `returnability is calculated from brand currency`() {
        settingsMutator.writeSingleValue(MAX_RETURNABLE_PRODUCT_RETAIL_PRICE, moneyOf(100_00L, USD))
        conversionRateRetriever.configureRate(CurrencyUnit.GBP, USD, 2.0)
        conversionRateRetriever.configureRate(CurrencyUnit.CAD, USD, 1.0)

        val ukBrand = brandBuilderProvider.get()
            .setBasedIn(Country.GBR)
            .setShopCurrency(GBP)
            .build()
        brandUserTester = brandUserTesterFactory.signUp(ukBrand)

        // We use a product with only gbp value lower than our limit
        val cheapProduct = productBuilderProvider.get()
            .setPrices(listOf(buildUkPrice(wholesalePriceMinor = 25_00, retailPriceMinor = 49_00)))
            .build(ukBrand)

        assertThat(cheapProduct.nonReturnableReason).isNull()

        // We use a product with only gbp value
        val expensiveProduct = productBuilderProvider.get()
            .setPrices(listOf(buildUkPrice(wholesalePriceMinor = 25_00, retailPriceMinor = 51_00)))
            .build(ukBrand)

        assertThat(expensiveProduct.nonReturnableReason).isEqualTo(OVER_RETAIL_PRICE_LIMIT)

        // We use a product with both gbp and cad value, but the gbp value exceeds limit
        val mixedPriceProduct = productBuilderProvider.get()
            .setPrices(
                listOf(
                    buildUkPrice(wholesalePriceMinor = 25_00, retailPriceMinor = 51_00),
                    buildCanadaPrice(wholesalePriceMinor = 25_00, retailPriceMinor = 51_00),
                ),
            )
            .build(ukBrand)
        assertThat(mixedPriceProduct.nonReturnableReason).isEqualTo(OVER_RETAIL_PRICE_LIMIT)
    }

    @Test
    fun `returnability uses existing option prices when options are absent from update mask`() {
        settingsMutator.writeSingleValue(MAX_RETURNABLE_PRODUCT_RETAIL_PRICE, moneyOf(100_00L, USD))
        val product = productBuilderProvider.get()
            .setProductAndOptionPrice(
                wholesalePriceUsdCents = 50_00L,
                retailPriceUsdCents = 110_00L,
            )
            .build(brand)

        assertThat(product.nonReturnableReason).isEqualTo(OVER_RETAIL_PRICE_LIMIT)

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token!!)
            returnabilityUpdater.updateNonReturnableReason(
                session = session,
                dbProduct = dbProduct,
                newName = "Updated product name",
                newDescription = null,
                newTaxonomyType = null,
                catalogLocaleKey = LocaleKey.ENGLISH,
                validatedOptions = listOf(),
                updateMask = FieldMaskTree.create(
                    FieldMaskBuilder<BrandProductUpdate>()
                        .add(BrandProductUpdate::name)
                        .build(),
                ),
            )
            session.update(dbProduct)
        }

        assertThat(brandUserTester.getProduct(product.token!!).nonReturnableReason).isEqualTo(OVER_RETAIL_PRICE_LIMIT)
    }

    @Test
    fun `product update preserves price returnability when options are absent from update mask`() {
        settingsMutator.writeSingleValue(MAX_RETURNABLE_PRODUCT_RETAIL_PRICE, moneyOf(100_00L, USD))
        val product = productBuilderProvider.get()
            .setProductAndOptionPrice(
                wholesalePriceUsdCents = 50_00L,
                retailPriceUsdCents = 110_00L,
            )
            .build(brand)

        val updatedProduct = brandUserTester.updateProduct(
            product.toBrandProductUpdate().copy(
                name = "Updated product name",
                options = listOf(),
                updateMask = FieldMaskBuilder<BrandProductUpdate>()
                    .add(BrandProductUpdate::name)
                    .build(),
            ),
        ).product!!

        with(updatedProduct) {
            assertThat(name).isEqualTo("Updated product name")
            assertThat(nonReturnableReason).isEqualTo(OVER_RETAIL_PRICE_LIMIT)
        }
    }

    @Test
    fun `non-returnable product because of OVER_RETAIL_PRICE_LIMIT`() {
        settingsMutator.writeSingleValue(MAX_RETURNABLE_PRODUCT_RETAIL_PRICE, moneyOf(100_00L, USD))

        val product = productBuilderProvider.get()
            .addProductOptions(
                ProductOption(variations = listOf(ProductVariation("letter", "A")))
                    .addOrUpdatePrice(buildUsaPrice(wholesalePriceMinor = 50_00L, retailPriceMinor = 100_00L)),
                ProductOption(
                    variations = listOf(ProductVariation("letter", "B")),
                )
                    .addOrUpdatePrice(buildUsaPrice(wholesalePriceMinor = 45_00L, retailPriceMinor = 90_00L)),
            )
            .build(brand)
        assertThat(product.nonReturnableReason).isNull()

        val optionTokenB = product.getOption("B").token
        var productsResponse = brandUserTester.updateProduct(
            product.copy(
                options = product.options.map { option ->
                    if (option.token == optionTokenB) {
                        option.addOrUpdatePrice(buildUsaPrice(wholesalePriceMinor = 55_00L, retailPriceMinor = 110_00L))
                    } else {
                        option
                    }
                },
            ),
        )

        assertThat(productsResponse.product!!.nonReturnableReason).isEqualTo(OVER_RETAIL_PRICE_LIMIT)

        productsResponse = brandUserTester.updateProduct(
            product.copy(
                options = product.options.map { option ->
                    if (option.token == optionTokenB) {
                        option.addOrUpdatePrice(buildUsaPrice(wholesalePriceMinor = 37_50L, retailPriceMinor = 75_00L))
                    } else {
                        option
                    }
                },
            ),
        )
        assertThat(productsResponse.product!!.nonReturnableReason).isNull()

        brandUserTester.updateProduct(
            product.copy(
                options = listOf(
                    product.getOption("B")
                        .addOrUpdatePrice(buildUsaPrice(wholesalePriceMinor = 100_00L, retailPriceMinor = 200_00L)),
                ),
            ),
        )
        assertThat(brandUserTester.getProduct(product.token!!).nonReturnableReason).isEqualTo(OVER_RETAIL_PRICE_LIMIT)

        settingsMutator.writeSingleValue(MAX_RETURNABLE_PRODUCT_RETAIL_PRICE, moneyOf(200_00L, USD))
        // Changing the setting won't reset the product until edited by the brand.
        assertThat(brandUserTester.getProduct(product.token!!).nonReturnableReason).isEqualTo(OVER_RETAIL_PRICE_LIMIT)

        brandUserTester.updateProduct(
            product.copy(
                options = listOf(
                    product.getOption("A")
                        .addOrUpdatePrice(buildUsaPrice(wholesalePriceMinor = 100_00L, retailPriceMinor = 200_00L)),
                ),
            ),
        )
        assertThat(brandUserTester.getProduct(product.token!!).nonReturnableReason).isNull()
    }

    @Test
    fun `non-returnable products are created with non-returnable reasons`() {
        val nonReturnableProductsAndReasons = getNonReturnableProductsAndReasons()
        assertAllNonReturnableReasons(nonReturnableProductsAndReasons)
    }

    @Test
    fun `non-returnable product because non-returnable-partner-brand`() {
        val product1 = productBuilderProvider.get().build(brand)

        val product2 = productBuilderProvider.get().build(nonReturnablePartnerBrand)

        assertThat(product1.nonReturnableReason).isNull()
        assertThat(product2.nonReturnableReason).isEqualTo(NOT_RETURNABLE_FOR_BRAND)
        assertThat(product1.nonReturnableReasonData).isNull()
        assertThat(product2.nonReturnableReasonData!!.defaultMessage).isEqualTo("Items from this brand are not returnable")
    }

    @Test
    fun `non-returnable product by non-returnable-partner-brand can be updated`() {
        assertThat(nonReturnablePartnerBrandProduct.nonReturnableReason).isEqualTo(NOT_RETURNABLE_FOR_BRAND)

        var updatedProduct = adminUserTester.ignoreProductNonReturnability(
            nonReturnablePartnerBrandProduct.token!!,
            NOT_RETURNABLE_FOR_BRAND,
        )
        assertThat(updatedProduct.nonReturnableReason).isNull()
        updatedProduct = adminUserTester.ignoreProductNonReturnability(
            nonReturnablePartnerBrandProduct.token!!,
            FACE_MASK,
        )
        assertThat(updatedProduct.nonReturnableReason).isEqualTo(NOT_RETURNABLE_FOR_BRAND)
    }

    @Test
    fun `ignoring non-returnability rejects an invalid product token`() {
        val invalidProductToken = "${nonReturnablePartnerBrandProduct.token} "

        assertThatThrownBy {
            adminUserTester.ignoreProductNonReturnability(invalidProductToken, NOT_RETURNABLE_FOR_BRAND)
        }.isBadRequest("$invalidProductToken is not a valid PRODUCT token")
    }

    private fun getNonReturnableProductsAndReasons(): Map<Product, Product.NonReturnableReason> {
        settingsMutator.writeSingleValue(MAX_RETURNABLE_PRODUCT_RETAIL_PRICE, moneyOf(100_00L, USD))
        val overPriceLimitProduct = productBuilderProvider.get()
            .addProductOptions(
                ProductOption(
                    retailPriceCents = 100_00L,
                    wholesalePriceCents = 50_00L,
                    variations = listOf(ProductVariation("letter", "A")),
                ),
                ProductOption(
                    retailPriceCents = 105_00L,
                    wholesalePriceCents = 52_50L,
                    variations = listOf(ProductVariation("letter", "B")),
                ),
            )
            .build(brand)
        val nonReturnableProductsMap = mapOf(
            holidayProduct to HOLIDAY,
            overPriceLimitProduct to OVER_RETAIL_PRICE_LIMIT,
            faceMaskProduct to FACE_MASK,
            cbdProduct to CBD,
            nonReturnablePartnerBrandProduct to NOT_RETURNABLE_FOR_BRAND,
        )

        // Do not check deprecated, UNKNOWN, or DISPLAY_PRODUCT reasons
        val reasonsToCheck = Product.NonReturnableReason.entries
            .filterNot { reason ->
                if (reason == Product.NonReturnableReason.UNKNOWN) return@filterNot true

                // Display products are tested elsewhere because they're created directly into the SOFT_DELETED state
                if (reason == Product.NonReturnableReason.DISPLAY_PRODUCT) return@filterNot true

                // bit of a hack here since the java @Deprecated we use on protos isn't easy to retrieve from kotlin
                return@filterNot reason.javaClass.fields.find { it.name == reason.name }
                    ?.annotations?.firstOrNull()?.annotationClass?.simpleName == "Deprecated"
            }

        assertThat(nonReturnableProductsMap.values).containsAll(reasonsToCheck)
        assertAllNonReturnableReasons(nonReturnableProductsMap)
        return nonReturnableProductsMap
    }

    private fun assertAllNonReturnableReasons(
        nonReturnableProductsAndReasons: Map<Product, Product.NonReturnableReason>,
        allNull: Boolean = false,
    ) {
        for ((product, reason) in nonReturnableProductsAndReasons) {
            val fetchedProduct = retailerUserTester.getProductByToken(product.token!!)

            if (allNull) {
                assertThat(fetchedProduct.nonReturnableReason).isNull()
            } else {
                assertThat(fetchedProduct.nonReturnableReason).isEqualTo(reason)
            }
        }
    }

    private fun addTaxonomyTypeNameToFaceMaskSetting(taxonomyTypeName: String) {
        val maskProductTaxonomyTypeToken = transactor.callPrimaryReadOnly { session ->
            session.createYawnProjectedCriteria(DbCatalogTaxonomyTypeTable) { taxonomyTypes ->
                addEq(taxonomyTypes.name, taxonomyTypeName)
                project(taxonomyTypes.token)
            }.uniqueResult()!!
        }

        settingsMutator.writeSingleValue(
            TaxonomyCoreSettings.TAXONOMY_TYPES_TOKENS_FOR_FACE_MASKS,
            setOf(maskProductTaxonomyTypeToken),
        )
    }

    private fun addTaxonomyTypeNameToCBDSetting(taxonomyTypeName: String) {
        val cbdProductTaxonomyTypeToken = transactor.callPrimaryReadOnly { session ->
            session.createYawnProjectedCriteria(DbCatalogTaxonomyTypeTable) { taxonomyTypes ->
                addEq(taxonomyTypes.name, taxonomyTypeName)
                project(taxonomyTypes.token)
            }.uniqueResult()!!
        }

        settingsMutator.writeSingleValue(
            TaxonomyCoreSettings.TAXONOMY_TYPES_TOKENS_FOR_CBD,
            setOf(cbdProductTaxonomyTypeToken),
        )
    }
}

private object NonReusableCatalogsAppModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}
