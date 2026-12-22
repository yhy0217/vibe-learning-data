package com.faire.shop_integration.converters

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.ProductOption.OrderabilityType.PREORDER
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Measurements
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.retailers.internal_service.CreateInternalProduct
import com.faire.retailers.internal_service.CreateInternalProductOption
import com.faire.retailers.internal_service.InternalProductOption
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_BRAND_SHOPIFY_DEFAULT_MOQ_261116
import com.faire.settings.ShopIntegrationSetting.ENABLE_BRAND_SHOPIFY_MOQ_IMPORT_261109
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState.DRAFT
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState.PUBLISHED
import com.faire.shop_integration.CoreShopIntegrationSetting.ENABLE_SHOPIFY_PREORDER_SYNC_PREFERENCES_261117
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType
import com.faire.shop_integration.converters.ShopifyToFaireProductConverter.ConversionResult
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.FaireBrandQueries
import com.faire.shop_integration.faire.brand.catalog.DbPriceConversionSetting
import com.faire.shop_integration.faire.brand.catalog.FaireProductImagePusher.ImagePushResult
import com.faire.shop_integration.faire.brand.catalog.import_rules.DbPosBrandImportRule
import com.faire.shop_integration.faire.brand.catalog.import_rules.ImportRuleConditionType
import com.faire.shop_integration.faire.brand.catalog.import_rules.ImportRuleField
import com.faire.shop_integration.faire.brand.sync.content_sync.BrandProductContentSyncService.MatchedPosProductOptionToProductOptionToken
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.link.brand.DbBrandLink.ShopifySellingMethod
import com.faire.shop_integration.link.brand.preorder_sync.PreorderMissingShipWindowHandling
import com.faire.shop_integration.link.brand.preorder_sync.PreorderMissingShipWindowHandling.DEFAULT_SHIP_WINDOW
import com.faire.shop_integration.link.brand.preorder_sync.PreorderMissingShipWindowHandling.IMPORT_AS_DRAFT
import com.faire.shop_integration.link.brand.preorder_sync.PreorderOptionFields
import com.faire.shop_integration.link.brand.preorder_sync.PreorderOrderDeadline
import com.faire.shop_integration.link.brand.preorder_sync.PreorderOrderDeadline.UNPUBLISH_DAYS_BEFORE_SHIP_WINDOW_START
import com.faire.shop_integration.link.brand.preorder_sync.PreorderProductSyncMode
import com.faire.shop_integration.link.brand.preorder_sync.PreorderSignalSource
import com.faire.shop_integration.syncpos.common.persistence.DbInventoryCount
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosLocation
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOptionPrice
import com.faire.shop_integration.syncpos.common.persistence.DbPosTag
import com.faire.shop_integration.util.TestSetupHelper
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.brands_shopify.PreorderProductSeeder
import com.faire.test.shop_integration.brands_shopify.PreorderSyncSettingSeeder
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.params.provider.ValueSource
import java.time.Instant
import java.util.UUID

private const val BRAND_CURRENCY = "USD"
private const val INVENTORY_LOCATION_EXTERNAL_ID = "location-1"
private const val SEEDED_PRODUCT_NAME = "Test Product"
private const val PREORDER_TITLE_KEYWORD = "preorder"

/**
 * Covers [ShopifyToFaireProductConverter]'s weight / tariff code / taxonomy type mapping directly against a
 * manually seeded `DbPosProduct` / `DbPosProductOption`, instead of a full Shopify-to-Faire catalog import. Whether
 * the catalog import as a whole succeeds and reaches the right product counts stays covered by
 * `BrandCatalogImportSuccessTest`.
 */
@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class ShopifyToFaireProductConverterTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifyToFaireProductConverter: ShopifyToFaireProductConverter

    @Inject
    private lateinit var brandLinkScoping: BrandLinkScoping

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var databaseResetter: TestDatabaseResetter

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var posLinkFactory: DbPosLink.Factory

    @Inject
    private lateinit var brandLinkFactory: DbBrandLink.Factory

    @Inject
    private lateinit var posProductOptionFactory: DbPosProductOption.Factory

    @Inject
    private lateinit var inventoryCountFactory: DbInventoryCount.Factory

    @Inject
    private lateinit var importRuleFactory: DbPosBrandImportRule.Factory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var preorderSyncSettingSeeder: PreorderSyncSettingSeeder

    @Inject
    private lateinit var preorderProductSeeder: PreorderProductSeeder

    private lateinit var posLinkId: Id<DbPosLink>
    private lateinit var brandLinkId: Id<DbBrandLink>
    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setup() {
        // With startService = false, Misk's service lifecycle (and thus TestMigratorService) never runs, so the
        // schema must be migrated explicitly before any query touches these tables.
        databaseResetter.resetDatabase()

        brandToken = Token.generate()
        testSetupHelper.createBrand(brandToken = brandToken)

        transactor.callPrimary { session ->
            val dbPosLink = posLinkFactory.create(session, posType = RetailerPosType.SHOPIFY, linkingData = null)
            brandLinkId = brandLinkFactory.create(
                session = session,
                dbPosLink = dbPosLink,
                dbFaireBrand = FaireBrandQueries.findByToken(session, brandToken),
                importProductsToFaireAsPublished = false,
            ).id

            posLinkId = dbPosLink.id
        }
    }

    @Test
    fun `maps a non-zero mass to weight and mass unit`() {
        val posProductId = seedProduct(mass = 1.0, massUnit = MassUnit.POUNDS)

        val option = convertSingleOption(posProductId)

        assertThat(option.weight).isEqualTo(1.0)
        assertThat(option.massUnit).isEqualTo(MassUnit.POUNDS)
    }

    @Test
    fun `omits weight and mass unit when mass is zero`() {
        val posProductId = seedProduct(mass = 0.0, massUnit = MassUnit.POUNDS)

        val option = convertSingleOption(posProductId)

        assertThat(option.weight).isNull()
        assertThat(option.massUnit).isNull()
    }

    @Test
    fun `omits weight and mass unit when mass is null`() {
        val posProductId = seedProduct(mass = null, massUnit = null)

        val option = convertSingleOption(posProductId)

        assertThat(option.weight).isNull()
        assertThat(option.massUnit).isNull()
    }

    @Test
    fun `maps the harmonized system code to the tariff code`() {
        val posProductId = seedProduct(harmonizedSystemCode = "123456")

        val option = convertSingleOption(posProductId)

        assertThat(option.tariffCode).isEqualTo("123456")
    }

    @Test
    fun `omits the tariff code when no harmonized system code is set`() {
        val posProductId = seedProduct(harmonizedSystemCode = null)

        val option = convertSingleOption(posProductId)

        assertThat(option.tariffCode).isNull()
    }

    @Test
    fun `passes through the requested default taxonomy type token`() {
        val posProductId = seedProduct()

        val product = convertProduct(posProductId, taxonomyTypeToken = "tt_existing".toToken())

        assertThat(product.taxonomyTypeToken).isEqualTo("tt_existing")
    }

    @Test
    fun `omits the taxonomy type token when none is requested`() {
        val posProductId = seedProduct()

        val product = convertProduct(posProductId, taxonomyTypeToken = null)

        assertThat(product.taxonomyTypeToken).isNull()
    }

    @Test
    fun `starts a tracked variant with its synced inventory count scaled by case size`() {
        enableInventorySync(defaultCaseSize = 6)
        val posProductId = seedProduct()
        storeInventoryCount(posProductId, quantity = 3L)

        val option = convertSingleOption(posProductId)

        assertThat(option.availableUnits).isEqualTo(18L)
    }

    @Test
    fun `starts a tracked variant with zero units when no inventory count is stored`() {
        enableInventorySync(defaultCaseSize = 1)
        val posProductId = seedProduct()

        val option = convertSingleOption(posProductId)

        assertThat(option.availableUnits).isEqualTo(0L)
    }

    @Test
    fun `leaves an untracked variant without starting units`() {
        enableInventorySync(defaultCaseSize = 1)
        val posProductId = seedProduct(trackInventory = false)
        storeInventoryCount(posProductId, quantity = 3L)

        val option = convertSingleOption(posProductId)

        assertThat(option.availableUnits).isNull()
    }

    @Test
    fun `leaves variants without starting units when inventory sync is off`() {
        val posProductId = seedProduct()
        storeInventoryCount(posProductId, quantity = 3L)

        val option = convertSingleOption(posProductId)

        assertThat(option.availableUnits).isNull()
    }

    @Test
    fun `content sync measurements carry the existing Faire dimensions alongside the Shopify weight`() {
        val posProductId = seedProduct(mass = 2.5, massUnit = MassUnit.KILOGRAMS)

        val measurements = convertContentSyncMeasurements(posProductId, existingFaireMeasurements = faireDimensions())

        assertThat(measurements).isEqualTo(
            Measurements(
                weight = 2.5,
                massUnit = MassUnit.KILOGRAMS,
                distanceUnit = DistanceUnit.INCHES,
                length = 10.0,
                width = 20.0,
                height = 30.0,
            ),
        )
    }

    @Test
    fun `content sync measurements clear weight but keep the existing Faire dimensions when mass is zero`() {
        val posProductId = seedProduct(mass = 0.0, massUnit = MassUnit.KILOGRAMS)

        val measurements = convertContentSyncMeasurements(posProductId, existingFaireMeasurements = faireDimensions())

        assertThat(measurements).isEqualTo(
            Measurements(
                weight = null,
                massUnit = null,
                distanceUnit = DistanceUnit.INCHES,
                length = 10.0,
                width = 20.0,
                height = 30.0,
            ),
        )
    }

    @Test
    fun `content sync measurements have no dimensions when the Faire option is unknown`() {
        val posProductId = seedProduct(mass = 2.5, massUnit = MassUnit.KILOGRAMS)

        val measurements = convertContentSyncMeasurements(posProductId, existingFaireMeasurements = null)

        assertThat(measurements).isEqualTo(Measurements(weight = 2.5, massUnit = MassUnit.KILOGRAMS))
    }

    @Test
    fun `sets the minimum order quantity from the matching tag rule and keeps the case size as unit multiplier`() {
        storeRules(ImportRuleField.MIN_ORDER_QUANTITY, defaultValue = "1", bulkValue = "24")
        val posProductId = seedProduct(productTags = setOf("Bulk"))

        val product = convertProduct(posProductId, caseSize = 6L)

        assertThat(product.minOrderQuantity).isEqualTo(24L)
        assertThat(product.unitMultiplier).isEqualTo(6L)
    }

    @Test
    fun `rounds a rule's minimum order quantity up to a multiple of the case size`() {
        storeRules(ImportRuleField.MIN_ORDER_QUANTITY, defaultValue = "4", bulkValue = "10")
        val bulkProductId = seedProduct(productTags = setOf("bulk"))
        val otherProductId = seedProduct(productTags = setOf("gift"))

        val bulkProduct = convertProduct(bulkProductId, caseSize = 6L)
        val otherProduct = convertProduct(otherProductId, caseSize = 6L)

        assertThat(bulkProduct.minOrderQuantity).isEqualTo(12L)
        assertThat(otherProduct.minOrderQuantity).isEqualTo(6L)
    }

    @Test
    fun `keeps the case size as minimum order quantity when the MOQ import toggle is off`() {
        settingsMutator.writeSingleValue(ENABLE_BRAND_SHOPIFY_MOQ_IMPORT_261109, false)
        storeRules(ImportRuleField.MIN_ORDER_QUANTITY, defaultValue = "1", bulkValue = "3")
        val posProductId = seedProduct(productTags = setOf("bulk"))

        val product = convertProduct(posProductId, caseSize = 6L)

        assertThat(product.minOrderQuantity).isEqualTo(6L)
        assertThat(product.unitMultiplier).isEqualTo(6L)
    }

    @Test
    fun `keeps the case size as minimum order quantity when the brand has no import rules`() {
        val posProductId = seedProduct(productTags = setOf("bulk"))

        val product = convertProduct(posProductId, caseSize = 6L)

        assertThat(product.minOrderQuantity).isEqualTo(6L)
        assertThat(product.unitMultiplier).isEqualTo(6L)
    }

    @Test
    fun `ignores tags that are not product tags when matching import rules`() {
        storeRules(ImportRuleField.MIN_ORDER_QUANTITY, defaultValue = "12", bulkValue = "24")
        val posProductId = seedProduct(nonProductTag = "bulk")

        val product = convertProduct(posProductId, caseSize = 6L)

        assertThat(product.minOrderQuantity).isEqualTo(12L)
    }

    @Test
    fun `sets the unit multiplier from the matching case pack tag rule`() {
        storeRules(ImportRuleField.CASE_PACK_SIZE, defaultValue = "", bulkValue = "4")
        val bulkProductId = seedProduct(productTags = setOf("bulk"))
        val otherProductId = seedProduct(productTags = setOf("gift"))

        val bulkProduct = convertProduct(bulkProductId, caseSize = 6L)
        val otherProduct = convertProduct(otherProductId, caseSize = 6L)

        assertThat(bulkProduct.unitMultiplier).isEqualTo(4L)
        assertThat(otherProduct.unitMultiplier).isEqualTo(6L)
    }

    @Test
    fun `divides prices by the case pack from the rule for a brand selling by case`() {
        setSellingMethod(ShopifySellingMethod.CASE, defaultCaseSize = 4)
        val posProductId = seedProduct(productTags = setOf("bulk"))
        val pricesForLinkDefaultCaseSize = convertSingleOption(posProductId).prices
        setSellingMethod(ShopifySellingMethod.CASE, defaultCaseSize = 1)
        val pricesWithoutRules = convertSingleOption(posProductId).prices
        storeRules(ImportRuleField.CASE_PACK_SIZE, defaultValue = "", bulkValue = "4")

        val prices = convertSingleOption(posProductId).prices

        assertThat(prices).isEqualTo(pricesForLinkDefaultCaseSize)
        assertThat(prices).isNotEqualTo(pricesWithoutRules)
    }

    @Test
    fun `does not divide prices by the case pack from the rule for a brand selling by unit`() {
        setSellingMethod(ShopifySellingMethod.UNIT, defaultCaseSize = 1)
        val posProductId = seedProduct(productTags = setOf("bulk"))
        val pricesWithoutRules = convertSingleOption(posProductId).prices
        storeRules(ImportRuleField.CASE_PACK_SIZE, defaultValue = "", bulkValue = "4")

        val product = convertProduct(posProductId, caseSize = 1L)

        assertThat(product.unitMultiplier).isEqualTo(4L)
        assertThat(product.options.single().prices).isEqualTo(pricesWithoutRules)
    }

    @Test
    fun `starts a tracked variant with its synced inventory count scaled by the case pack from the rule`() {
        enableInventorySync(defaultCaseSize = 1)
        storeRules(ImportRuleField.CASE_PACK_SIZE, defaultValue = "", bulkValue = "4")
        val posProductId = seedProduct(productTags = setOf("bulk"))
        storeInventoryCount(posProductId, quantity = 3L)

        val option = convertProduct(posProductId, caseSize = 1L).options.single()

        assertThat(option.availableUnits).isEqualTo(12L)
    }

    @Test
    fun `rounds the minimum order quantity up to a multiple of the case pack from the rule`() {
        storeRules(ImportRuleField.MIN_ORDER_QUANTITY, defaultValue = "", bulkValue = "10")
        storeRules(ImportRuleField.CASE_PACK_SIZE, defaultValue = "", bulkValue = "4")
        val posProductId = seedProduct(productTags = setOf("bulk"))

        val product = convertProduct(posProductId, caseSize = 6L)

        assertThat(product.unitMultiplier).isEqualTo(4L)
        assertThat(product.minOrderQuantity).isEqualTo(12L)
    }

    @Test
    fun `sets the minimum order quantity to the case pack from the rule when no minimum order quantity rule matches`() {
        storeRules(ImportRuleField.CASE_PACK_SIZE, defaultValue = "4", bulkValue = "8")
        val posProductId = seedProduct(productTags = setOf("gift"))

        val product = convertProduct(posProductId, caseSize = 6L)

        assertThat(product.unitMultiplier).isEqualTo(4L)
        assertThat(product.minOrderQuantity).isEqualTo(4L)
    }

    @Test
    fun `leaves the create request unchanged when the MOQ import toggle is off`() {
        settingsMutator.writeSingleValue(ENABLE_BRAND_SHOPIFY_MOQ_IMPORT_261109, false)
        setSellingMethod(ShopifySellingMethod.CASE, defaultCaseSize = 4)
        val posProductId = seedProduct(productTags = setOf("bulk"))
        val productWithoutRules = convertProduct(posProductId, caseSize = 6L)
        storeRules(ImportRuleField.MIN_ORDER_QUANTITY, defaultValue = "", bulkValue = "10")
        storeRules(ImportRuleField.CASE_PACK_SIZE, defaultValue = "", bulkValue = "8")

        val product = convertProduct(posProductId, caseSize = 6L)

        assertThat(product).isEqualTo(productWithoutRules)
    }

    @Test
    fun `rounds the default minimum order quantity up to a whole case when the default MOQ toggle is on`() {
        val posProductId = seedProduct(productTags = setOf("gift"))

        val product = convertProduct(posProductId, caseSize = 6L, minOrderQuantity = 10L)

        assertThat(product.unitMultiplier).isEqualTo(6L)
        assertThat(product.minOrderQuantity).isEqualTo(12L)
    }

    @ParameterizedTest
    @ValueSource(longs = [6L, 12L, 60L])
    fun `keeps a default minimum order quantity that is already a whole number of cases`(defaultMinOrderQuantity: Long) {
        val posProductId = seedProduct(productTags = setOf("gift"))

        val product = convertProduct(posProductId, caseSize = 6L, minOrderQuantity = defaultMinOrderQuantity)

        assertThat(product.unitMultiplier).isEqualTo(6L)
        assertThat(product.minOrderQuantity).isEqualTo(defaultMinOrderQuantity)
    }

    @Test
    fun `keeps a default minimum order quantity that is already a whole number of the case pack from the rule`() {
        storeRules(ImportRuleField.CASE_PACK_SIZE, defaultValue = "", bulkValue = "4")
        val posProductId = seedProduct(productTags = setOf("bulk"))

        val product = convertProduct(posProductId, caseSize = 6L, minOrderQuantity = 8L)

        assertThat(product.unitMultiplier).isEqualTo(4L)
        assertThat(product.minOrderQuantity).isEqualTo(8L)
    }

    @Test
    fun `keeps a matching minimum order quantity rule that is already a whole number of cases over the default`() {
        storeRules(ImportRuleField.MIN_ORDER_QUANTITY, defaultValue = "", bulkValue = "18")
        val posProductId = seedProduct(productTags = setOf("bulk"))

        val product = convertProduct(posProductId, caseSize = 6L, minOrderQuantity = 12L)

        assertThat(product.minOrderQuantity).isEqualTo(18L)
    }

    @Test
    fun `prefers a matching minimum order quantity rule over the default when the default MOQ toggle is on`() {
        storeRules(ImportRuleField.MIN_ORDER_QUANTITY, defaultValue = "", bulkValue = "24")
        val posProductId = seedProduct(productTags = setOf("bulk"))

        val product = convertProduct(posProductId, caseSize = 6L, minOrderQuantity = 10L)

        assertThat(product.minOrderQuantity).isEqualTo(24L)
    }

    @Test
    fun `leaves the create request unchanged by the default minimum order quantity when the default MOQ toggle is off`() {
        settingsMutator.writeSingleValue(ENABLE_BRAND_SHOPIFY_DEFAULT_MOQ_261116, false)
        val posProductId = seedProduct(productTags = setOf("gift"))
        val productWithoutDefault = convertProduct(posProductId, caseSize = 6L)

        val product = convertProduct(posProductId, caseSize = 6L, minOrderQuantity = 10L)

        assertThat(product).isEqualTo(productWithoutDefault)
        assertThat(product.minOrderQuantity).isEqualTo(6L)
    }

    @Test
    fun `divides prices by the catalog import case size when no case pack rule matches`() {
        setSellingMethod(ShopifySellingMethod.CASE, defaultCaseSize = 6)
        val posProductId = seedProduct(productTags = setOf("gift"))
        val pricesForSixPerCase = convertSingleOption(posProductId).prices
        setSellingMethod(ShopifySellingMethod.CASE, defaultCaseSize = 4)
        storeRules(ImportRuleField.CASE_PACK_SIZE, defaultValue = "", bulkValue = "8")

        val prices = convertProduct(posProductId, caseSize = 6L).options.single().prices

        assertThat(prices).isEqualTo(pricesForSixPerCase)
    }

    @Test
    fun `leaves the create request unchanged when no case pack rule matches`() {
        setSellingMethod(ShopifySellingMethod.CASE, defaultCaseSize = 4)
        val posProductId = seedProduct(productTags = setOf("gift"))
        val productWithoutRules = convertProduct(posProductId, caseSize = 6L)
        storeRules(ImportRuleField.CASE_PACK_SIZE, defaultValue = "", bulkValue = "8")

        val product = convertProduct(posProductId, caseSize = 6L)

        assertThat(product).isEqualTo(productWithoutRules)
    }

    @ParameterizedTest
    @EnumSource(ShopifySellingMethod::class)
    fun `divides created option prices by the case size the product is created with`(
        shopifySellingMethod: ShopifySellingMethod,
    ) {
        val posProductId = seedProduct()
        val expectedPrices = pricesForLinkDefault(posProductId, expectedDivisor(shopifySellingMethod, caseSize = 6))
        setSellingMethod(shopifySellingMethod, defaultCaseSize = 4)

        val product = convertProduct(posProductId, caseSize = 6L)

        assertThat(product.unitMultiplier).isEqualTo(6L)
        assertThat(product.options.single().prices).isEqualTo(expectedPrices)
    }

    @ParameterizedTest
    @EnumSource(ShopifySellingMethod::class)
    fun `divides created option prices by the link default when the product has no case size`(
        shopifySellingMethod: ShopifySellingMethod,
    ) {
        val posProductId = seedProduct()
        val expectedPrices = pricesForCreateCaseSize(posProductId, expectedDivisor(shopifySellingMethod, caseSize = 4))
        setSellingMethod(shopifySellingMethod, defaultCaseSize = 4)

        val prices = convertSingleOption(posProductId).prices

        assertThat(prices).isEqualTo(expectedPrices)
    }

    @ParameterizedTest
    @EnumSource(ShopifySellingMethod::class)
    fun `prices a new variant of an existing product by the product's unit multiplier`(
        shopifySellingMethod: ShopifySellingMethod,
    ) {
        val posProductId = seedProduct()
        val expectedPrices = pricesForLinkDefault(posProductId, expectedDivisor(shopifySellingMethod, caseSize = 4))
        setSellingMethod(shopifySellingMethod, defaultCaseSize = 1)

        val prices = convertOptionForOptionCreation(posProductId, faireProductUnitMultiplier = 4L).prices

        assertThat(prices.map { it.retailPrice to it.wholesalePrice })
            .isEqualTo(expectedPrices.map { it.retailPrice to it.wholesalePrice })
    }

    @Test
    fun `sets the preorder fields on a new variant of an existing product`() {
        val posProductId = seedProduct()
        val preorderFields = PreorderOptionFields(
            orderabilityType = PREORDER,
            expectedShipDate = Instant.parse("2026-12-25T00:00:00Z").toEpochMilli(),
            expectedShipWindowDays = 14L,
            stopSellingAt = Instant.parse("2026-12-18T00:00:00Z").toEpochMilli(),
        )

        val option = convertOptionForOptionCreation(posProductId, faireProductUnitMultiplier = null, preorderFields = preorderFields)

        assertThat(option.orderabilityType).isEqualTo(preorderFields.orderabilityType)
        assertThat(option.expectedShipDate).isEqualTo(preorderFields.expectedShipDate)
        assertThat(option.expectedShipWindowDays).isEqualTo(preorderFields.expectedShipWindowDays)
        assertThat(option.stopSellingAt).isEqualTo(preorderFields.stopSellingAt)
    }

    @Test
    fun `creates a new variant of an existing product without preorder fields by default`() {
        val posProductId = seedProduct()

        val option = convertOptionForOptionCreation(posProductId, faireProductUnitMultiplier = null)

        assertThat(option.orderabilityType).isNull()
        assertThat(option.expectedShipDate).isNull()
        assertThat(option.stopSellingAt).isNull()
    }

    @ParameterizedTest
    @EnumSource(ShopifySellingMethod::class)
    fun `prices a new variant by the link default when the product has no unit multiplier`(
        shopifySellingMethod: ShopifySellingMethod,
    ) {
        val posProductId = seedProduct()
        val expectedPrices = pricesForCreateCaseSize(posProductId, expectedDivisor(shopifySellingMethod, caseSize = 4))
        setSellingMethod(shopifySellingMethod, defaultCaseSize = 4)

        val prices = convertOptionForOptionCreation(posProductId, faireProductUnitMultiplier = null).prices

        assertThat(prices.map { it.retailPrice to it.wholesalePrice })
            .isEqualTo(expectedPrices.map { it.retailPrice to it.wholesalePrice })
    }

    @Test
    fun `divides prices by the case size for a brand selling by case`() {
        val posProductId = seedProduct()

        assertThat(pricesForLinkDefault(posProductId, divisor = 4))
            .isNotEqualTo(pricesForLinkDefault(posProductId, divisor = 1))
    }

    @Test
    fun `does not classify preorders when the preorder sync toggle is off`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_PREORDER_SYNC_PREFERENCES_261117, false)
        storePreorderTitleKeyword(SEEDED_PRODUCT_NAME)
        val posProductId = seedProduct()

        val conversionResult = convertProductResult(posProductId)

        assertThat(conversionResult.preorderPosProductOptionIds).isNull()
    }

    @Test
    fun `creates classified options as preorders in a draft product for brands that import them as drafts`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_PREORDER_SYNC_PREFERENCES_261117, true)
        storePreorderTitleKeyword(SEEDED_PRODUCT_NAME, missingShipWindowHandling = IMPORT_AS_DRAFT)
        val posProductId = seedProduct()

        val product = convertProductResult(posProductId, productCreationLifecycleState = PUBLISHED).product

        assertThat(product.lifecycleState).isEqualTo(LifecycleState.DRAFT)
        with(product.options.single()) {
            assertThat(orderabilityType).isEqualTo(PREORDER)
            assertThat(expectedShipDate).isNull()
            assertThat(stopSellingAt).isNull()
        }
    }

    @Test
    fun `creates classified options as preorders with the default ship window for brands that set one`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_PREORDER_SYNC_PREFERENCES_261117, true)
        clock.setNow(DateTime.parse("2026-11-25T23:30:00Z"))
        storePreorderTitleKeyword(
            SEEDED_PRODUCT_NAME,
            missingShipWindowHandling = DEFAULT_SHIP_WINDOW,
            defaultShipWindowStartDaysAfterBecomingPreorder = 30,
            defaultShipWindowEndDaysAfterStart = 14,
            orderDeadline = UNPUBLISH_DAYS_BEFORE_SHIP_WINDOW_START,
            orderDeadlineDaysBeforeShipWindow = 7,
        )
        val posProductId = seedProduct()

        val product = convertProductResult(posProductId, productCreationLifecycleState = PUBLISHED).product

        assertThat(product.lifecycleState).isEqualTo(LifecycleState.PUBLISHED)
        with(product.options.single()) {
            assertThat(orderabilityType).isEqualTo(PREORDER)
            assertThat(expectedShipDate).isEqualTo(Instant.parse("2026-12-25T12:59:59Z").toEpochMilli())
            assertThat(expectedShipWindowDays).isEqualTo(14L)
            assertThat(stopSellingAt).isEqualTo(Instant.parse("2026-12-18T12:59:59Z").toEpochMilli())
        }
    }

    @Test
    fun `does not set preorder fields when the preorder sync toggle is off`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_PREORDER_SYNC_PREFERENCES_261117, false)
        storePreorderTitleKeyword(SEEDED_PRODUCT_NAME, missingShipWindowHandling = IMPORT_AS_DRAFT)
        val posProductId = seedProduct()

        val product = convertProductResult(posProductId, productCreationLifecycleState = PUBLISHED).product

        assertThat(product.lifecycleState).isEqualTo(LifecycleState.PUBLISHED)
        assertThat(product.options.single().orderabilityType).isNull()
    }

    @Test
    fun `does not set preorder fields for brands that sync preorders as available to ship`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_PREORDER_SYNC_PREFERENCES_261117, true)
        storePreorderTitleKeyword(
            SEEDED_PRODUCT_NAME,
            mode = PreorderProductSyncMode.SYNC_AS_AVAILABLE_TO_SHIP,
            missingShipWindowHandling = IMPORT_AS_DRAFT,
        )
        val posProductId = seedProduct()

        val product = convertProductResult(posProductId, productCreationLifecycleState = PUBLISHED).product

        assertThat(product.lifecycleState).isEqualTo(LifecycleState.PUBLISHED)
        assertThat(product.options.single().orderabilityType).isNull()
    }

    @Test
    fun `creates draft preorders when the brand has no missing ship window fallback`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_PREORDER_SYNC_PREFERENCES_261117, true)
        storePreorderTitleKeyword(SEEDED_PRODUCT_NAME)
        val posProductId = seedProduct()

        val product = convertProductResult(posProductId, productCreationLifecycleState = PUBLISHED).product

        assertThat(product.lifecycleState).isEqualTo(LifecycleState.DRAFT)
        with(product.options.single()) {
            assertThat(orderabilityType).isEqualTo(PREORDER)
            assertThat(expectedShipDate).isNull()
            assertThat(expectedShipWindowDays).isNull()
            assertThat(stopSellingAt).isNull()
        }
    }

    @Test
    fun `dates a preorder from its title instead of the default ship window`() {
        storeDatedPreorderSettings(missingShipWindowHandling = DEFAULT_SHIP_WINDOW)
        val posProductId = seedPreorderProduct(name = "Preorder Linen Shirt, ships March 2027")

        val product = convertProductResult(posProductId, productCreationLifecycleState = PUBLISHED).product

        assertThat(product.lifecycleState).isEqualTo(LifecycleState.PUBLISHED)
        with(product.options.single()) {
            assertThat(orderabilityType).isEqualTo(PREORDER)
            assertThat(expectedShipDate).isEqualTo(Instant.parse("2027-03-01T12:59:59Z").toEpochMilli())
            assertThat(expectedShipWindowDays).isEqualTo(30L)
            assertThat(stopSellingAt).isNull()
        }
    }

    @Test
    fun `publishes a dated preorder for brands that import preorders without dates as drafts`() {
        storeDatedPreorderSettings(missingShipWindowHandling = IMPORT_AS_DRAFT)
        val posProductId = seedPreorderProduct(name = "Preorder Linen Shirt, ships March 2027")

        val product = convertProductResult(posProductId, productCreationLifecycleState = PUBLISHED).product

        assertThat(product.lifecycleState).isEqualTo(LifecycleState.PUBLISHED)
        assertThat(product.options.single().expectedShipDate)
            .isEqualTo(Instant.parse("2027-03-01T12:59:59Z").toEpochMilli())
    }

    @Test
    fun `sets the brand's order deadline on a dated preorder for brands that import preorders without dates as drafts`() {
        storeDatedPreorderSettings(
            missingShipWindowHandling = IMPORT_AS_DRAFT,
            orderDeadline = UNPUBLISH_DAYS_BEFORE_SHIP_WINDOW_START,
            orderDeadlineDaysBeforeShipWindow = 10,
        )
        val posProductId = seedPreorderProduct(name = "Preorder Linen Shirt, ships March 2027")

        val product = convertProductResult(posProductId, productCreationLifecycleState = PUBLISHED).product

        assertThat(product.lifecycleState).isEqualTo(LifecycleState.PUBLISHED)
        with(product.options.single()) {
            assertThat(expectedShipDate).isEqualTo(Instant.parse("2027-03-01T12:59:59Z").toEpochMilli())
            assertThat(stopSellingAt).isEqualTo(Instant.parse("2027-02-19T12:59:59Z").toEpochMilli())
        }
    }

    @Test
    fun `drafts the product when one preorder option has a date and another has none`() {
        storeDatedPreorderSettings(missingShipWindowHandling = IMPORT_AS_DRAFT)
        val posProductId = seedPreorderProduct(
            name = "Preorder Linen Shirt",
            optionValues = listOf("Blue, ships March 2027", "Red"),
        )

        val product = convertProductResult(posProductId, productCreationLifecycleState = PUBLISHED).product

        assertThat(product.lifecycleState).isEqualTo(LifecycleState.DRAFT)
        assertThat(product.options.map { it.orderabilityType }).containsOnly(PREORDER)
        assertThat(product.options.map { it.expectedShipDate })
            .containsExactlyInAnyOrder(Instant.parse("2027-03-01T12:59:59Z").toEpochMilli(), null)
    }

    @Test
    fun `dates a preorder from its description when only the title source is selected`() {
        storeDatedPreorderSettings(missingShipWindowHandling = IMPORT_AS_DRAFT)
        val posProductId = seedPreorderProduct(name = "Preorder Linen Shirt", description = "<p>Ships March 2027</p>")

        val product = convertProductResult(posProductId, productCreationLifecycleState = PUBLISHED).product

        assertThat(product.options.single().expectedShipDate)
            .isEqualTo(Instant.parse("2027-03-01T12:59:59Z").toEpochMilli())
    }

    @Test
    fun `dates a preorder from a tag when only the title source is selected`() {
        storeDatedPreorderSettings(missingShipWindowHandling = IMPORT_AS_DRAFT)
        val posProductId = seedPreorderProduct(name = "Preorder Linen Shirt", tags = setOf("ships march 2027"))

        val product = convertProductResult(posProductId, productCreationLifecycleState = PUBLISHED).product

        assertThat(product.options.single().expectedShipDate)
            .isEqualTo(Instant.parse("2027-03-01T12:59:59Z").toEpochMilli())
    }

    @Test
    fun `dates a preorder from its preorder plan when the preorder app source is not selected`() {
        storeDatedPreorderSettings(missingShipWindowHandling = IMPORT_AS_DRAFT)
        val posProductId = seedPreorderProduct(
            name = "Preorder Linen Shirt",
            preorderPlanExactTime = Instant.parse("2027-03-10T15:00:00Z"),
        )

        val product = convertProductResult(posProductId, productCreationLifecycleState = PUBLISHED).product

        with(product.options.single()) {
            assertThat(expectedShipDate).isEqualTo(Instant.parse("2027-03-10T12:59:59Z").toEpochMilli())
            assertThat(expectedShipWindowDays).isEqualTo(0L)
        }
    }

    private fun storeDatedPreorderSettings(
        missingShipWindowHandling: PreorderMissingShipWindowHandling,
        orderDeadline: PreorderOrderDeadline = PreorderOrderDeadline.AVAILABLE_TO_SHIP_AT_SHIP_WINDOW_START,
        orderDeadlineDaysBeforeShipWindow: Int? = null,
    ) {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_PREORDER_SYNC_PREFERENCES_261117, true)
        clock.setNow(DateTime.parse("2027-01-15T10:00:00Z"))
        storePreorderTitleKeyword(
            keyword = PREORDER_TITLE_KEYWORD,
            missingShipWindowHandling = missingShipWindowHandling,
            defaultShipWindowStartDaysAfterBecomingPreorder = 14,
            defaultShipWindowEndDaysAfterStart = 7,
            orderDeadline = orderDeadline,
            orderDeadlineDaysBeforeShipWindow = orderDeadlineDaysBeforeShipWindow,
        )
    }

    private fun seedPreorderProduct(
        name: String,
        description: String? = null,
        tags: Set<String> = setOf(),
        optionValues: List<String> = listOf("Blue"),
        preorderPlanExactTime: Instant? = null,
    ): Id<DbPosProduct> {
        return transactor.callPrimary { session ->
            preorderProductSeeder.seed(
                session = session,
                dbPosLink = session.load(posLinkId),
                name = name,
                currencyCode = BRAND_CURRENCY,
                description = description,
                tags = tags,
                optionValues = optionValues,
                preorderPlanExactTime = preorderPlanExactTime,
            ).id
        }
    }

    @Test
    fun `only classifies the options being created when a product is created from some of its options`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_PREORDER_SYNC_PREFERENCES_261117, true)
        storePreorderTitleKeyword(SEEDED_PRODUCT_NAME, missingShipWindowHandling = IMPORT_AS_DRAFT)
        val posProductId = seedProduct()
        val optionIdsToCreate = transactor.callPrimaryReadOnly { session -> session.load(posProductId).options.map { it.id } }
        val optionIdNotCreated = seedAdditionalOption(posProductId)

        val conversionResult = convertProductResult(posProductId, dbPosProductOptionIds = optionIdsToCreate)

        assertThat(conversionResult.preorderPosProductOptionIds).isEqualTo(optionIdsToCreate.toSet())
        assertThat(conversionResult.preorderPosProductOptionIds).doesNotContain(optionIdNotCreated)
        assertThat(conversionResult.product.options.single().orderabilityType).isEqualTo(PREORDER)
    }

    private fun storePreorderTitleKeyword(
        keyword: String,
        mode: PreorderProductSyncMode = PreorderProductSyncMode.SYNC_AS_PREORDER,
        missingShipWindowHandling: PreorderMissingShipWindowHandling? = null,
        defaultShipWindowStartDaysAfterBecomingPreorder: Int? = null,
        defaultShipWindowEndDaysAfterStart: Int? = null,
        orderDeadline: PreorderOrderDeadline? = null,
        orderDeadlineDaysBeforeShipWindow: Int? = null,
    ) {
        transactor.callPrimary { session ->
            preorderSyncSettingSeeder.seed(
                session = session,
                dbBrandLink = session.load(brandLinkId),
                mode = mode,
                keywordsBySource = mapOf(PreorderSignalSource.TITLE to listOf(keyword)),
                missingShipWindowHandling = missingShipWindowHandling,
                defaultShipWindowStartDaysAfterBecomingPreorder = defaultShipWindowStartDaysAfterBecomingPreorder,
                defaultShipWindowEndDaysAfterStart = defaultShipWindowEndDaysAfterStart,
                orderDeadline = orderDeadline,
                orderDeadlineDaysBeforeShipWindow = orderDeadlineDaysBeforeShipWindow,
            )
        }
    }

    private fun expectedDivisor(shopifySellingMethod: ShopifySellingMethod, caseSize: Int): Int {
        return when (shopifySellingMethod) {
            ShopifySellingMethod.UNIT -> 1
            ShopifySellingMethod.CASE, ShopifySellingMethod.MIXED -> caseSize
        }
    }

    private fun pricesForLinkDefault(posProductId: Id<DbPosProduct>, divisor: Int): List<InternalProductOption.Price> {
        setSellingMethod(ShopifySellingMethod.CASE, defaultCaseSize = divisor)
        return convertSingleOption(posProductId).prices
    }

    private fun pricesForCreateCaseSize(
        posProductId: Id<DbPosProduct>,
        divisor: Int,
    ): List<InternalProductOption.Price> {
        setSellingMethod(ShopifySellingMethod.CASE, defaultCaseSize = 1)
        return convertProduct(posProductId, caseSize = divisor.toLong()).options.single().prices
    }

    private fun storeRules(field: ImportRuleField, defaultValue: String, bulkValue: String) {
        transactor.callPrimary { session ->
            val dbBrandLink = session.load(brandLinkId)
            importRuleFactory.create(
                session = session,
                dbBrandLink = dbBrandLink,
                position = 0,
                conditionType = ImportRuleConditionType.DEFAULT,
                conditionValue = null,
                faireFieldName = field,
                faireFieldValue = defaultValue,
            )
            importRuleFactory.create(
                session = session,
                dbBrandLink = dbBrandLink,
                position = 1,
                conditionType = ImportRuleConditionType.TAG,
                conditionValue = "bulk",
                faireFieldName = field,
                faireFieldValue = bulkValue,
            )
        }
    }

    private fun faireDimensions(): Measurements {
        return Measurements(
            weight = 1.0,
            massUnit = MassUnit.POUNDS,
            distanceUnit = DistanceUnit.INCHES,
            length = 10.0,
            width = 20.0,
            height = 30.0,
        )
    }

    private fun convertContentSyncMeasurements(
        posProductId: Id<DbPosProduct>,
        existingFaireMeasurements: Measurements?,
    ): Measurements? {
        val faireProductOptionToken: Token<PRODUCT_OPTION> = Token.generate()
        val productUpdate = transactor.callPrimaryReadOnly { session ->
            val dbPosProduct = session.load(posProductId)
            shopifyToFaireProductConverter.toFaireBrandProductUpdateForContentSync(
                session = session,
                dbPosProduct = dbPosProduct,
                faireProductToken = Token.generate(),
                faireBrandToken = brandToken,
                matchedPosProductOptionsData = listOf(
                    MatchedPosProductOptionToProductOptionToken(
                        dbPosProductOption = dbPosProduct.options.single(),
                        faireProductOptionToken = faireProductOptionToken,
                    ),
                ),
                existingFaireMeasurementsByOptionToken = existingFaireMeasurements
                    ?.let { mapOf(faireProductOptionToken to it) }
                    .orEmpty(),
            )
        }

        return productUpdate.options.single().measurements
    }

    private fun convertOptionForOptionCreation(
        posProductId: Id<DbPosProduct>,
        faireProductUnitMultiplier: Long?,
        preorderFields: PreorderOptionFields? = null,
    ): BrandProductOptionUpdate {
        return brandLinkScoping.inFaireBrandScope(brandToken, useReplica = false) {
            transactor.callPrimaryReadOnly { session ->
                shopifyToFaireProductConverter.buildBrandProductOptionUpdateForOptionCreation(
                    session = session,
                    dbPosProductOption = session.load(posProductId).options.single(),
                    idempotencePrefix = "idem",
                    dbPriceConversionSetting = DbPriceConversionSetting(),
                    variationNamesMap = mapOf(),
                    isDefault = true,
                    lifecycleState = LifecycleState.PUBLISHED,
                    hasTesters = false,
                    faireProductUnitMultiplier = faireProductUnitMultiplier,
                    preorderFields = preorderFields,
                )
            }
        }
    }

    private fun convertSingleOption(posProductId: Id<DbPosProduct>): CreateInternalProductOption {
        return convertProduct(posProductId).options.single()
    }

    private fun convertProduct(
        posProductId: Id<DbPosProduct>,
        taxonomyTypeToken: Token<TAXONOMY_TYPE>? = null,
        caseSize: Long? = null,
        minOrderQuantity: Long? = null,
    ): CreateInternalProduct {
        return convertProductResult(posProductId, taxonomyTypeToken, caseSize, minOrderQuantity).product
    }

    private fun convertProductResult(
        posProductId: Id<DbPosProduct>,
        taxonomyTypeToken: Token<TAXONOMY_TYPE>? = null,
        caseSize: Long? = null,
        minOrderQuantity: Long? = null,
        productCreationLifecycleState: ProductCreationLifecycleState = DRAFT,
        dbPosProductOptionIds: Collection<Id<DbPosProductOption>>? = null,
    ): ConversionResult.Success {
        // ShopifyToFaireProductPriceConverter reads the active brand link off BrandLinkScoping, so the conversion
        // must run inside that scope just like it does when BrandCatalogImportService invokes it.
        val conversionResult = brandLinkScoping.inFaireBrandScope(brandToken, useReplica = false) {
            transactor.callPrimaryReadOnly { session ->
                val dbPosProduct = session.load(posProductId)
                shopifyToFaireProductConverter.toFaireCreateInternalProduct(
                    session = session,
                    dbPosProduct = dbPosProduct,
                    dbPosProductOptionIds = dbPosProductOptionIds ?: dbPosProduct.options.map { it.id },
                    productCreationLifecycleState = productCreationLifecycleState,
                    idempotencePrefix = "idem",
                    imagePushResult = ImagePushResult(mapOf()),
                    dbPriceConversionSetting = DbPriceConversionSetting(),
                    caseSize = caseSize,
                    minOrderQuantity = minOrderQuantity,
                    taxonomyTypeToken = taxonomyTypeToken,
                )
            }
        }

        return conversionResult as ConversionResult.Success
    }

    private fun enableInventorySync(defaultCaseSize: Int) {
        setSellingMethod(ShopifySellingMethod.CASE, defaultCaseSize)
        transactor.callPrimary { session ->
            val dbBrandLink = session.load(brandLinkId)
            dbBrandLink.enableInventorySync()
            session.save(DbPosLocation(posLinkId = posLinkId, externalId = INVENTORY_LOCATION_EXTERNAL_ID, json = "{}"))
        }
    }

    private fun setSellingMethod(shopifySellingMethod: ShopifySellingMethod, defaultCaseSize: Int) {
        transactor.callPrimary { session ->
            val dbBrandLink = session.load(brandLinkId)
            dbBrandLink.updateShopifySellingMethod(shopifySellingMethod, clock.currentInstant())
            dbBrandLink.defaultCaseSize = defaultCaseSize
        }
    }

    private fun storeInventoryCount(posProductId: Id<DbPosProduct>, quantity: Long) {
        transactor.callPrimary { session ->
            val dbPosProduct = session.load(posProductId)
            inventoryCountFactory.create(
                session = session,
                dbPosLink = dbPosProduct.pos_link,
                locationId = INVENTORY_LOCATION_EXTERNAL_ID,
                posProductOptionExternalId = dbPosProduct.options.single().external_id,
                quantity = quantity,
                externalUpdatedAt = clock.currentInstant(),
            )
        }
    }

    private fun seedAdditionalOption(posProductId: Id<DbPosProduct>): Id<DbPosProductOption> {
        return transactor.callPrimary { session ->
            val dbPosLink = session.load(posLinkId)
            val dbPosProduct = session.load(posProductId)
            val dbPosProductOption = posProductOptionFactory.createInstance(
                dbPosLink = dbPosLink,
                dbPosProduct = dbPosProduct,
                externalId = "option-${UUID.randomUUID()}",
                externalUpdatedAt = clock.currentInstant(),
                transientJson = "{}",
            )
            session.save(dbPosProductOption)
            session.save(
                DbPosProductOptionPrice(
                    posLinkId = dbPosLink.id,
                    dbPosProductOption = dbPosProductOption,
                    currencyCode = BRAND_CURRENCY,
                    priceMinor = 1_000L,
                ),
            )
            dbPosProductOption.id
        }
    }

    private fun seedProduct(
        mass: Double? = 1.0,
        massUnit: MassUnit? = MassUnit.POUNDS,
        harmonizedSystemCode: String? = null,
        trackInventory: Boolean? = null,
        productTags: Set<String> = setOf(),
        nonProductTag: String? = null,
    ): Id<DbPosProduct> {
        return transactor.callPrimary { session ->
            val dbPosLink = session.load(posLinkId)
            val dbPosProduct = DbPosProduct(dbPosLink, "product-${UUID.randomUUID()}")
            dbPosProduct.name = SEEDED_PRODUCT_NAME
            dbPosProduct.external_updated_at = clock.currentInstant()
            dbPosProduct.transientJson = "{}"
            session.save(dbPosProduct)
            dbPosProduct.setTagsV2(session, productTags)
            nonProductTag?.let { tag ->
                val dbPosTag = DbPosTag.Factory.createCloverTag(
                    session = session,
                    dbPosLink = dbPosLink,
                    name = tag,
                    tagType = DbPosTag.TagType.PRINTER_LABEL,
                    externalId = "tag-$tag",
                )
                session.save(dbPosTag)
                dbPosProduct.tags_v2.add(dbPosTag)
            }

            val dbPosProductOption = posProductOptionFactory.createInstance(
                dbPosLink = dbPosLink,
                dbPosProduct = dbPosProduct,
                externalId = "option-${dbPosProduct.id}",
                externalUpdatedAt = clock.currentInstant(),
                transientJson = "{}",
            )
            dbPosProductOption.mass = mass
            dbPosProductOption.mass_unit = massUnit
            dbPosProductOption.harmonized_system_code = harmonizedSystemCode
            dbPosProductOption.setTrackInventory(clock, trackInventory)
            session.save(dbPosProductOption)

            session.save(
                DbPosProductOptionPrice(
                    posLinkId = dbPosLink.id,
                    dbPosProductOption = dbPosProductOption,
                    currencyCode = BRAND_CURRENCY,
                    priceMinor = 1_000L,
                ),
            )

            dbPosProduct.id
        }
    }
}
