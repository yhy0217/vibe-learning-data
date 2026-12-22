package com.faire.shop_integration.faire.brand.sync.variant_import

import com.faire.api.isInstanceOf
import com.faire.catalogs.client.FakeCatalogsRPCServiceClient
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.products.createProductOption
import com.faire.catalogs.products.deleteProduct
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.products.updateProductOption
import com.faire.catalogs.products.upsertProductVariationMapFromProductOptions
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.UpdateProductRequest
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.jobqueue.JobHandler
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.load
import com.faire.proto.data.Image
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.Product.State.DELETED
import com.faire.proto.data.ProductOption.OrderabilityType.PREORDER
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Measurements
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.shopify.ShopifyImage
import com.faire.proto.shopify.ShopifyInventoryItem
import com.faire.proto.shopify.ShopifyProductOption
import com.faire.proto.shopify.ShopifyProductVariant
import com.faire.proto.shopify.ShopifyProductVariant.PresentmentPrice
import com.faire.proto.shopify.UpdateShopifyInventoryItemRequest
import com.faire.retailers.internal_service.InternalProduct
import com.faire.retailers.internal_service.InternalProductOption
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_VARIANT_IMPORT_TESTER_INHERITANCE_260924
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState
import com.faire.shop_integration.BrandProductOptionMatchDetails.BrandMatchSource
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.CoreShopIntegrationSetting.ENABLE_SHOPIFY_PREORDER_SYNC_PREFERENCES_261117
import com.faire.shop_integration.PriceConversionSetting
import com.faire.shop_integration.client.ApiFailure
import com.faire.shop_integration.client.ApiFailureException
import com.faire.shop_integration.client.ApiFailureReason
import com.faire.shop_integration.faire.brand.BrandShopifyIntegrationTestHelper
import com.faire.shop_integration.faire.brand.FaireBrandProductQueries
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.faire.brand.addVariants
import com.faire.shop_integration.faire.brand.entity_resolution.DbBrandEntityResolutionPendingLink
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatch
import com.faire.shop_integration.faire.brand.removeVariants
import com.faire.shop_integration.faire.brand.sync.content_sync.FaireProductImagesChangedJob
import com.faire.shop_integration.faire.brand.sync.variant_import.BrandPosProductOptionImporter.ImportResult
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.link.brand.preorder_sync.DbPreorderSyncClassifiedProductOptionTable
import com.faire.shop_integration.link.brand.preorder_sync.PreorderMissingShipWindowHandling
import com.faire.shop_integration.link.brand.preorder_sync.PreorderOrderDeadline
import com.faire.shop_integration.link.brand.preorder_sync.PreorderProductSyncMode
import com.faire.shop_integration.link.brand.preorder_sync.PreorderSignalSource
import com.faire.shop_integration.link.brand.preorder_sync.SellingPlanMatchHandling
import com.faire.shop_integration.link.retailer.sync.DefaultVariantTitles
import com.faire.shop_integration.preorder_sync.PreorderClassificationStatus
import com.faire.shop_integration.shopify_sales_channel.TriggerPostShopifyProductResourceFeedbackJob
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductTable
import com.faire.shop_integration.syncpos.common.persistence.PosProductOptionQueries
import com.faire.shop_integration.syncpos.common.persistence.PosProductQueries
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.brands_shopify.PreorderSellingPlanSeeder
import com.faire.test.shop_integration.brands_shopify.PreorderSyncSettingSeeder
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyWebhookService
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import com.google.inject.Provides
import com.google.inject.util.Modules
import jakarta.inject.Inject
import jakarta.inject.Named
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.assertj.core.api.Assertions.withPrecision
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.time.Duration
import java.time.Instant

private const val PENDING_CONFIDENCE_SCORE = 0.65

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_VARIANT_IMPORT)
@Suppress("LargeClass")
internal class BrandPosProductOptionImporterTest {
    @MiskTestModule
    val module = Modules.override(TestBrandsShopifyModule()).with(
        object : KAbstractModule() {
            @Provides
            @Named("brandPosProductOptionImportEnableListeners")
            fun provideEnableListeners(): Boolean = false // Disable listeners for this test to focus on the importer logic
        },
    )

    @Inject
    private lateinit var brandPosProductOptionImporter: BrandPosProductOptionImporter

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var shopifyWebhookService: FakeShopifyWebhookService

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var catalogsRPCServiceClient: FakeCatalogsRPCServiceClient

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var brandShopifyIntegrationTestHelper: BrandShopifyIntegrationTestHelper

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var pendingLinkFactory: DbBrandEntityResolutionPendingLink.Factory

    @Inject
    private lateinit var preorderSyncSettingSeeder: PreorderSyncSettingSeeder

    @Inject
    private lateinit var preorderSellingPlanSeeder: PreorderSellingPlanSeeder

    private lateinit var brandsPosTester: BrandsPosTester

    private lateinit var brandLinkToken: Token<TokenType.RETAILER_POS_BRAND_LINK>

    private lateinit var brandLinkId: Id<DbBrandLink>

    private lateinit var brandToken: Token<TokenType.BRAND>

    @BeforeEach
    fun setUp() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandLinkToken = brandsPosTester.brandLinkToken!!
        brandLinkId = brandsPosTester.getBrandLinkId()
        brandToken = brandsPosTester.brandToken
    }

    @Test
    fun `when requirements aren't met, no pos product options are imported`() {
        val (posProductId, unmatchedOptionIds) = createValidPosProduct(unmatchedOptionsCount = 1)

        // The product being undeleted is one of the requirements, the other requirements are more extensively tested in
        // the BrandProductOptionsImportValidatorTest.
        transactor.callPrimary { session ->
            val dbPosProduct = session.load(posProductId)
            dbPosProduct.deleted = true
        }

        val result = brandPosProductOptionImporter.importPosProductOptions(brandLinkToken, posProductId)

        assertThat(result).isInstanceOf<ImportResult.NotImported>()
        assertThat((result as ImportResult.NotImported).reason).isEqualTo("POS product is deleted")

        assertThat(hasPosProductOptionBeenImportedToFaire(unmatchedOptionIds.single())).isFalse()
    }

    @Test
    fun `when product only has pos options for variation map update, no variants are imported`() {
        // no new options to import
        val (posProductId, _) = createValidPosProduct(unmatchedOptionsCount = 0)

        val result = brandPosProductOptionImporter.importPosProductOptions(brandLinkToken, posProductId)

        assertThat(result).isInstanceOf<ImportResult.NotImported>()
        assertThat((result as ImportResult.NotImported).reason).isEqualTo("No new pos product options to create")
    }

    @Test
    fun `when product options exist in catalogs but not yet in local db replication, options are not duplicated`() {
        val (posProductId, unmatchedOptionIds) = createValidPosProduct(unmatchedOptionsCount = 1)
        val staleProduct = getFaireProduct()
        val unmatchedColorValue = transactor.callPrimaryReadOnly { session ->
            session.load(unmatchedOptionIds.single()).variations.single().value
        }

        eventBus.setEventConsumptionPaused<ProductEvent>(true)
        eventBus.setEventConsumptionPaused<ProductOptionEvent>(true)
        try {
            addFaireOnlyOption(
                productToken = staleProduct.token!!.toToken(),
                variations = listOf(
                    ProductOptionEvent.ProductVariation(
                        name = "Color",
                        value = unmatchedColorValue,
                    ),
                ),
            )

            val result = brandsPosTester.inBrandLinkScope {
                brandPosProductOptionImporter.importPosProductOptions(brandLinkToken, posProductId)
            }

            assertThat(result).isInstanceOf<ImportResult.NotImported>()
            assertThat((result as ImportResult.NotImported).reason).isEqualTo("No new pos product options to create")
        } finally {
            eventBus.setEventConsumptionPaused<ProductEvent>(false)
            eventBus.setEventConsumptionPaused<ProductOptionEvent>(false)
        }
    }

    @Test
    fun `when product only has pos options to import, new Faire options are imported`() {
        val (posProductId, unmatchedOptionIds) = createValidPosProduct(unmatchedOptionsCount = 1)

        val result = brandsPosTester.inBrandLinkScope {
            brandPosProductOptionImporter.importPosProductOptions(brandLinkToken, posProductId)
        }

        assertThat(result).isInstanceOf<ImportResult.Imported>()
        assertThat(hasPosProductOptionBeenImportedToFaire(unmatchedOptionIds.single())).isTrue()
    }

    @Test
    fun `when a product has 168 new options, each UpdateProduct request creates at most the configured limit`() {
        val (posProductId, unmatchedOptionIds) = createValidPosProduct(unmatchedOptionsCount = 168)

        catalogsRPCServiceClient.takeRequests(CatalogsRPCServiceClient::UpdateProduct)
        val result = brandsPosTester.inBrandLinkScope {
            brandPosProductOptionImporter.importPosProductOptions(brandLinkToken, posProductId)
        }

        assertThat(result).isInstanceOf<ImportResult.Imported>()
        val updateProductRequests = catalogsRPCServiceClient.takeRequests(CatalogsRPCServiceClient::UpdateProduct)
        assertThat(updateProductRequests.map { newOptions(it).size }).containsExactly(0, 20, 20, 20, 20, 20, 20, 20, 20, 8)
        assertThat(updateProductRequests).allSatisfy { assertThat(it.product!!.options).hasSizeLessThanOrEqualTo(20) }
        assertThat(getFaireProduct().options).hasSize(169)
        assertThat(getMatchedFaireOptionTokensForPosProduct(posProductId)).hasSize(169)
        assertThat(unmatchedOptionIds).allSatisfy { assertThat(hasPosProductOptionBeenImportedToFaire(it)).isTrue() }
    }

    @Test
    fun `when event replication is enabled, importer force replicates newly created options to local db`() {
        val (posProductId, _) = createValidPosProduct(unmatchedOptionsCount = 1)

        val faireProductToken = getFaireProduct().token!!.toToken<PRODUCT>()
        val optionCountBefore = transactor.callPrimaryReadOnly { session ->
            FaireBrandProductQueries.findByToken(session, faireProductToken).options.size
        }
        // Temporarily pause event consumption to ensure that options don't exist yet in shop-integration db
        // after the option importer creates them in Faire (which would otherwise always be the case
        // because events are consumed synchronously in tests)
        eventBus.setEventConsumptionPaused<ProductEvent>(true)
        eventBus.setEventConsumptionPaused<ProductOptionEvent>(true)
        try {
            val result = brandsPosTester.inBrandLinkScope {
                brandPosProductOptionImporter.importPosProductOptions(brandLinkToken, posProductId)
            }

            assertThat(result).isInstanceOf<ImportResult.Imported>()

            // The new Faire option was created in catalogs and force-replicated to the local DB
            // despite event consumption being paused
            transactor.callPrimaryReadOnly { session ->
                val dbFaireBrandProduct = FaireBrandProductQueries.findByToken(session, faireProductToken)
                assertThat(dbFaireBrandProduct.options).hasSize(optionCountBefore + 1)
            }
        } finally {
            eventBus.setEventConsumptionPaused<ProductEvent>(false)
            eventBus.setEventConsumptionPaused<ProductOptionEvent>(false)
        }
    }

    @Test
    fun `when product has pos options to import and update, new Faire options are imported`() {
        val (posProductId, unmatchedOptionIds) = createValidPosProduct(matchedOptionsCount = 1, unmatchedOptionsCount = 1)

        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            brandShopifyIntegrationTestHelper.addNewVariationToPosProductOptions(
                getExternalId(posProductId),
                variationName = "Size",
                variationValue = "Small",
            )
        }

        val result = brandsPosTester.inBrandLinkScope {
            brandPosProductOptionImporter.importPosProductOptions(brandLinkToken, posProductId)
        }

        assertThat(result).isInstanceOf<ImportResult.Imported>()
        assertThat(hasPosProductOptionBeenImportedToFaire(unmatchedOptionIds.single())).isTrue()
    }

    @Test
    fun `when product has pos options to import and update, existing Faire options are updated`() {
        val (posProductId, _) = createValidPosProduct(matchedOptionsCount = 1, unmatchedOptionsCount = 1)

        // Get the matched Faire option tokens before the update
        val matchedFaireOptionTokens = getMatchedFaireOptionTokensForPosProduct(posProductId)
        assertThat(matchedFaireOptionTokens).hasSize(1)

        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            brandShopifyIntegrationTestHelper.addNewVariationToPosProductOptions(
                getExternalId(posProductId),
                variationName = "Size",
                variationValue = "Small",
            )
        }

        val result = brandsPosTester.inBrandLinkScope {
            brandPosProductOptionImporter.importPosProductOptions(brandLinkToken, posProductId)
        }
        assertThat(result).isInstanceOf<ImportResult.Imported>()

        // Verify that the matched faire product option has the new variation
        val updatedFaireProduct = getFaireProduct()

        val updatedMatchedOption = updatedFaireProduct.options
            .firstOrNull { it.token == matchedFaireOptionTokens.first().id }

        assertThat(updatedMatchedOption).isNotNull()
        assertThat(updatedMatchedOption!!.variations).hasSize(2)
        assertThat(updatedMatchedOption.variations.mapToSet { it.name }).containsExactlyInAnyOrder("Color", "Size")
        assertThat(updatedMatchedOption.variations.firstOrNull { it.name == "Size" }?.value_).isEqualTo("Small")
    }

    @Test
    fun `when product has eligible and ineligible options, only eligible ones are imported`() {
        val (posProductId, _) = createValidPosProduct(
            matchedOptionsCount = 1,
            unmatchedOptionsCount = 1,
            deletedOptionsCount = 1,
        )

        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            brandShopifyIntegrationTestHelper.addNewVariationToPosProductOptions(
                getExternalId(posProductId),
                variationName = "Size",
                variationValue = "Small",
            )
        }

        // Get the initial state
        val initialFaireProduct = getFaireProduct()
        val initialOptionCount = initialFaireProduct.options.size

        val result = brandsPosTester.inBrandLinkScope {
            brandPosProductOptionImporter.importPosProductOptions(brandLinkToken, posProductId)
        }

        assertThat(result).isInstanceOf<ImportResult.Imported>()

        // Verify the results
        val updatedFaireProduct = getFaireProduct()
        val deletedOptionVariations = transactor.callPrimaryReadOnly { session ->
            val deletedDbPosProductOption = session.load(posProductId).options.single { it.deleted }
            deletedDbPosProductOption.variations.mapToSet { variation ->
                InternalProductOption.Variation(name = variation.name, value_ = variation.value)
            }
        }

        // Should have exactly 2 options: 1 matched (already existed) + 1 new unmatched (created)
        // The deleted option should NOT be imported
        assertThat(updatedFaireProduct.options).hasSize(initialOptionCount + 1)
        assertThat(updatedFaireProduct.options.firstOrNull { it.variations.toSet() == deletedOptionVariations }).isNull()
    }

    @Test
    fun `when product has options to import and update, variation map is updated`() {
        val (posProductId, unmatchedOptionIds) = createValidPosProduct(matchedOptionsCount = 1, unmatchedOptionsCount = 1)

        val (matchedOptionColorValue, unmatchedOptionColorValue) = transactor.callPrimaryReadOnly { session ->
            val dbPosProduct = session.load(posProductId)
            val matchedOption = dbPosProduct.options.first { it.id !in unmatchedOptionIds }
            val unmatchedOption = dbPosProduct.options.first { it.id in unmatchedOptionIds }

            Pair(
                matchedOption.variations.single().value,
                unmatchedOption.variations.single().value,
            )
        }

        // Initially the variation map only has the matched option's color value.
        val initialVariationMapEntry = getFaireProduct().variationMap!!.entries.single()
        assertThat(initialVariationMapEntry.name).isEqualTo("Color")
        assertThat(initialVariationMapEntry.values).containsExactly(matchedOptionColorValue)

        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            brandShopifyIntegrationTestHelper.addNewVariationToPosProductOptions(
                getExternalId(posProductId),
                variationName = "Size",
                variationValue = "Small",
            )
        }

        val result = brandsPosTester.inBrandLinkScope {
            brandPosProductOptionImporter.importPosProductOptions(brandLinkToken, posProductId)
        }
        assertThat(result).isInstanceOf<ImportResult.Imported>()

        // Verify: The variation map should now include:
        // 1. Both color values (matched + newly imported unmatched)
        // 2. The new Size variation
        val variationEntriesByName = getFaireProduct()
            .variationMap!!
            .entries
            .associateBy { it.name!! }
        assertThat(variationEntriesByName.keys).containsExactlyInAnyOrder("Color", "Size")
        assertThat(variationEntriesByName.getValue("Color").values)
            .containsExactlyInAnyOrder(matchedOptionColorValue, unmatchedOptionColorValue)
        assertThat(variationEntriesByName.getValue("Size").values).containsExactly("Small")
    }

    @Test
    fun `when Faire has Red and Shopify has red, variation map keeps one normalized value`() {
        val (posProductId, _) = createValidPosProduct(matchedOptionsCount = 1, unmatchedOptionsCount = 1)
        val shopifyProduct = shopifyClient.getProductById(getExternalId(posProductId))!!
        assertThat(shopifyProduct.variants).hasSize(2)

        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.updateProduct(
                product = shopifyProduct.copy(
                    options = listOf(
                        ShopifyProductOption(
                            name = "Color",
                            values = listOf("red"),
                            position = 1,
                        ),
                    ),
                    variants = listOf(
                        shopifyProduct.variants[0].copy(title = "red", option1 = "red"),
                        shopifyProduct.variants[1].copy(title = "red", option1 = "red"),
                    ),
                ),
            )
        }

        val faireProduct = getFaireProduct()
        val matchedOption = faireProduct.options.first()
        serviceEventFixture.updateProductOption(matchedOption.token!!.toToken()) { event ->
            event.copy(
                productVariations = listOf(
                    ProductOptionEvent.ProductVariation(name = "Color", value = "Red"),
                ),
            )
        }
        for (option in faireProduct.options.drop(1)) {
            serviceEventFixture.updateProductOption(option.token!!.toToken()) { event ->
                event.copy(lifecycleState = LifecycleState.SOFT_DELETED, state = DELETED)
            }
        }
        serviceEventFixture.upsertProductVariationMapFromProductOptions(
            productToken = faireProduct.token!!.toToken(),
            brandToken = brandToken,
        )

        catalogsRPCServiceClient.takeRequests(CatalogsRPCServiceClient::UpdateProduct)
        val result = brandsPosTester.inBrandLinkScope {
            brandPosProductOptionImporter.importPosProductOptions(brandLinkToken, posProductId)
        }
        assertThat(result).isInstanceOf<ImportResult.Imported>()

        val updateProductRequests = catalogsRPCServiceClient.takeRequests(CatalogsRPCServiceClient::UpdateProduct)
        assertThat(updateProductRequests).isNotEmpty()
        val requestVariationMap = updateProductRequests.last().product!!.variationMap!!
        val requestColorValues = getVariationValues(requestVariationMap.entries.single { it.name == "Color" })
        assertThat(requestColorValues.map { it.lowercase() }).containsExactly("red")
    }

    @Test
    fun `when creating new options, then the idempotence token includes lastMadeAvailableAt timestamp`() {
        // Create a product with an unmatched option
        val (posProductId, unmatchedOptionIds) = createValidPosProduct(matchedOptionsCount = 1, unmatchedOptionsCount = 1)
        val unmatchedOptionId = unmatchedOptionIds.single()

        // Get the POS product option's lastMadeAvailableAt timestamp
        val (posProductOptionExternalId, lastMadeAvailableAtMillis) = transactor.callPrimaryReadOnly { session ->
            val dbPosProductOption = session.load(unmatchedOptionId)
            Pair(
                dbPosProductOption.external_id.toLong(),
                dbPosProductOption.lastMadeAvailableAt().millis,
            )
        }

        // Import the option
        val importResult = brandsPosTester.inBrandLinkScope {
            brandPosProductOptionImporter.importPosProductOptions(brandLinkToken, posProductId)
        }
        assertThat(importResult).isInstanceOf<ImportResult.Imported>()

        // Get the imported option
        val faireProduct = getFaireProduct()
        val importedOption = faireProduct.options.last()

        // Verify the idempotence token includes the timestamp
        assertThat(importedOption.idempotenceToken).isNotNull()
        assertThat(importedOption.idempotenceToken).isEqualTo(
            "variant_import_${brandLinkId}_${getExternalId(posProductId)}_${posProductOptionExternalId}_" +
                "$lastMadeAvailableAtMillis",
        )
    }

    @Test
    fun `when importing new options, all data is correctly mapped`() {
        // explicitly set price conversion settings for predictable price assertions
        brandsPosTester.updateBrandSettings { settings ->
            settings.copy(
                retail_price_conversion_setting = PriceConversionSetting(percentage = 100),
                wholesale_price_conversion_setting = PriceConversionSetting(percentage = 50),
            )
        }

        val posProductId = createPosProductWithNewPosProductOptionData(
            colorName = "Test Color",
            usdPrice = "100",
            cadPrice = "120",
            sku = "TEST-SKU-123",
            tariffCode = "123456",
            weight = 12.5,
            weightUnit = "oz",
            imageUrl = "http://example.com/12345.png",
        )

        // Import the new option
        val result = brandsPosTester.inBrandLinkScope {
            brandPosProductOptionImporter.importPosProductOptions(brandLinkToken, posProductId)
        }
        assertThat(result).isInstanceOf<ImportResult.Imported>()

        // Verify the created option has the expected data
        val createdFaireOption = getFaireProduct().options.firstOrNull { it.name == "Test Color" }
        assertThat(createdFaireOption).isNotNull()

        with(createdFaireOption!!) {
            assertThat(lifecycleState).isEqualTo(LifecycleState.PUBLISHED)
            assertThat(sku).isEqualTo("TEST-SKU-123")
            assertThat(tariffCode).isEqualTo("123456")
            assertThat(massUnit).isEqualTo(MassUnit.OUNCES)
            assertThat(weight).isEqualTo(12.5, withPrecision(0.0001))

            // verify expected prices
            assertThat(prices).hasSize(2)
            val usdPrice = prices.single { it.retailPrice?.currency == CurrencyUnit.USD.toString() }
            assertThat(usdPrice.retailPrice?.amountCents).isEqualTo(100_00)
            assertThat(usdPrice.wholesalePrice?.amountCents).isEqualTo(50_00)

            val cadPrice = prices.single { it.retailPrice?.currency == CurrencyUnit.CAD.toString() }
            assertThat(cadPrice.retailPrice?.amountCents).isEqualTo(120_00)
            assertThat(cadPrice.wholesalePrice?.amountCents).isEqualTo(60_00)

            // verify expected variations
            assertThat(variations).hasSize(1)
            val variation = variations.single()
            assertThat(variation.name).isEqualTo("Color")
            assertThat(variation.value_).isEqualTo("Test Color")

            // verify expected image
            assertThat(images).hasSize(1)
            val image = images.single()
            assertThat(image.url).isEqualTo("http://example.com/12345.png")
            assertThat(image.sequence).isEqualTo(1)
            assertThat(image.type).isEqualTo(Image.Type.PRODUCT)
        }
    }

    @Test
    fun `when importing products as published, new options are imported as published`() {
        brandsPosTester.updateBrandSettings { settings ->
            settings.copy(importProductsToFaireAs = ProductCreationLifecycleState.PUBLISHED)
        }

        val (posProductId, unmatchedOptionIds) = createValidPosProduct(matchedOptionsCount = 1, unmatchedOptionsCount = 1)
        val newPosProductOptionId = unmatchedOptionIds.single()

        assertThat(getFaireProduct().lifecycleState).isEqualTo(LifecycleState.PUBLISHED)

        val result = brandsPosTester.inBrandLinkScope {
            brandPosProductOptionImporter.importPosProductOptions(brandLinkToken, posProductId)
        }
        assertThat(result).isInstanceOf<ImportResult.Imported>()

        val newFaireProductOption = getMatchedFaireProductOption(newPosProductOptionId)
        assertThat(newFaireProductOption).isNotNull()
        assertThat(newFaireProductOption!!.lifecycleState).isEqualTo(LifecycleState.PUBLISHED)
    }

    @Test
    fun `when importing products as drafts, new options are imported as unpublished`() {
        brandsPosTester.updateBrandSettings { settings ->
            settings.copy(importProductsToFaireAs = ProductCreationLifecycleState.DRAFT)
        }

        val (posProductId, unmatchedOptionIds) = createValidPosProduct(matchedOptionsCount = 1, unmatchedOptionsCount = 1)
        val newPosProductOptionId = unmatchedOptionIds.single()

        val result = brandsPosTester.inBrandLinkScope {
            brandPosProductOptionImporter.importPosProductOptions(brandLinkToken, posProductId)
        }
        assertThat(result).isInstanceOf<ImportResult.Imported>()

        val newFaireProductOption = getMatchedFaireProductOption(newPosProductOptionId)
        assertThat(newFaireProductOption).isNotNull()
        assertThat(newFaireProductOption!!.lifecycleState).isEqualTo(LifecycleState.UNPUBLISHED)
    }

    @Test
    fun `when every published Faire option offers testers, new options are created with testers`() {
        val createdOption = importNewOptionWhenExistingOptionOffersTesters()

        assertThat(createdOption.hasTesters).isTrue()
    }

    @Test
    fun `when tester inheritance is disabled, new options are created without testers`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_VARIANT_IMPORT_TESTER_INHERITANCE_260924, false)

        val createdOption = importNewOptionWhenExistingOptionOffersTesters()

        assertThat(createdOption.hasTesters).isFalse()
    }

    @Test
    fun `when updating existing options, option matches are not updated`() {
        data class ExistingMatchData(
            val id: Id<DbBrandProductOptionMatch>,
            val posProductOptionId: Id<DbPosProductOption>,
            val faireProductOptionToken: Token<PRODUCT_OPTION>,
            val matchSource: BrandMatchSource,
            val matchStatus: MatchStatus,
        )

        val (posProductId, _) = createValidPosProduct(matchedOptionsCount = 2, unmatchedOptionsCount = 1)

        // collect existing data
        val existingMatchesData = transactor.callPrimaryReadOnly { session ->
            val dbPosProduct = session.load(posProductId)
            val dbExistingMatches = BrandProductOptionMatchQueries.findByPosOptionIdsAndDeleted(
                session = session,
                brandLinkId = brandLinkId,
                posOptionIds = dbPosProduct.options.map { it.id },
                onlyIncludeDeleted = false,
            )

            assertThat(dbExistingMatches).hasSize(2)

            dbExistingMatches.sortedBy { it.id }.map { dbExistingMatch ->
                ExistingMatchData(
                    id = dbExistingMatch.id,
                    posProductOptionId = dbExistingMatch.pos_product_option!!.id,
                    faireProductOptionToken = dbExistingMatch.faire_product_option.token,
                    matchSource = dbExistingMatch.match_source!!,
                    matchStatus = dbExistingMatch.match_status,
                )
            }
        }

        // update pos product variations
        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            brandShopifyIntegrationTestHelper.addNewVariationToPosProductOptions(
                getExternalId(posProductId),
                variationName = "Size",
                variationValue = "Small",
            )
        }

        val result = brandsPosTester.inBrandLinkScope {
            brandPosProductOptionImporter.importPosProductOptions(brandLinkToken, posProductId)
        }
        assertThat(result).isInstanceOf<ImportResult.Imported>()

        // verify the existing matches were not changed
        val existingMatchDataById = existingMatchesData.associateBy { it.id }

        transactor.callPrimaryReadOnly { session ->
            val dbMatches = BrandProductOptionMatchQueries.findByIds(session, existingMatchDataById.keys)

            assertThat(dbMatches).allSatisfy { dbMatch ->
                val matchData = existingMatchDataById.getValue(dbMatch.id)

                assertThat(dbMatch.pos_product_option?.id).isEqualTo(matchData.posProductOptionId)
                assertThat(dbMatch.faire_product_option.token).isEqualTo(matchData.faireProductOptionToken)
                assertThat(dbMatch.match_source).isEqualTo(matchData.matchSource)
                assertThat(dbMatch.match_status).isEqualTo(matchData.matchStatus)
            }
        }
    }

    @Test
    fun `when creating new options, option matches are created with AUTOMATIC_BY_OPTION_IMPORT source`() {
        // Create a product with unmatched options
        val (posProductId, unmatchedOptionIds) = createValidPosProduct(unmatchedOptionsCount = 2)

        // Import the options
        val result = brandsPosTester.inBrandLinkScope {
            brandPosProductOptionImporter.importPosProductOptions(brandLinkToken, posProductId)
        }
        assertThat(result).isInstanceOf<ImportResult.Imported>()

        // Verify matches were created for the new options
        transactor.callPrimaryReadOnly { session ->
            val dbMatches = BrandProductOptionMatchQueries.getByPosOptionIds(
                session = session,
                brandLinkId = brandLinkId,
                posOptionIds = unmatchedOptionIds,
            )

            assertThat(dbMatches).hasSize(2)
            assertThat(dbMatches.map { it.pos_product_option?.id }).containsExactlyInAnyOrderElementsOf(unmatchedOptionIds)
            assertThat(dbMatches).allSatisfy { dbMatch ->
                assertThat(dbMatch.match_status).isEqualTo(MatchStatus.MATCHED)
                assertThat(dbMatch.match_source).isEqualTo(BrandMatchSource.AUTOMATIC_BY_OPTION_IMPORT)
                assertThat(dbMatch.faire_product_option).isNotNull()
            }
        }
    }

    @Test
    fun `when new variations are added to a default pos product option, the default option receives the new variation on Faire`() {
        // create a pos product with a default pos product option and import it to Faire
        val shopifyProduct = shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.createProduct(
                TestShopifyProducts.buildValidShopifyProduct(productId = 1, numberOfVariants = 0)
                    .copy(
                        options = listOf(
                            ShopifyProductOption(
                                name = "Title",
                                values = listOf(DefaultVariantTitles.SHOPIFY_DEFAULT),
                                position = 1,
                            ),
                        ),
                        variants = listOf(
                            ShopifyProductVariant(
                                title = DefaultVariantTitles.SHOPIFY_DEFAULT,
                                option1 = DefaultVariantTitles.SHOPIFY_DEFAULT,
                                id = 1001,
                                productId = 1,
                                presentmentPrices = listOf(
                                    PresentmentPrice(
                                        price = PresentmentPrice.Price(
                                            currencyCode = CurrencyUnit.USD.toString(),
                                            amount = "10",
                                        ),
                                    ),
                                ),
                            ),
                        ),
                    ),
            ).product!!
        }

        // ensure there's a default product option on Faire
        val faireProduct = getFaireProduct()
        assertThat(faireProduct.options).hasSize(1)
        assertThat(faireProduct.options.single().variations).isEmpty()

        // add a new variation to the pos product
        val existingVariant = shopifyProduct.variants.single()
        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.updateProduct(
                shopifyProduct.copy(
                    options = listOf(
                        ShopifyProductOption(name = "Color", values = listOf("Yellow", "Blue"), position = 1),
                        ShopifyProductOption(name = "Size", values = listOf("Small"), position = 2),
                    ),
                    variants = listOf(
                        existingVariant.copy(
                            // update the default pos product option to Yellow/Small
                            title = "Yellow / Small",
                            option1 = "Yellow",
                            option2 = "Small",
                        ),
                        existingVariant.copy(
                            // create a new Blue/Small pos product option
                            id = null,
                            title = "Blue / Small",
                            option1 = "Blue",
                            option2 = "Small",
                        ),
                    ),
                ),
            )
        }

        // run the importer
        val posProductId = getPosProductId(externalId = shopifyProduct.id!!)
        val result = brandsPosTester.inBrandLinkScope {
            brandPosProductOptionImporter.importPosProductOptions(brandLinkToken, posProductId)
        }
        assertThat(result).isInstanceOf<ImportResult.Imported>()

        // verify the default variant received the new variation
        val updatedFaireProduct = getFaireProduct()
        val updatedMatchedOption = updatedFaireProduct.options.first()

        assertThat(updatedMatchedOption).isNotNull()
        assertThat(updatedMatchedOption.variations).hasSize(2)
        assertThat(updatedMatchedOption.variations.map { it.name }).containsExactly("Color", "Size")
        assertThat(updatedMatchedOption.variations.map { it.value_ }).containsExactly("Yellow", "Small")
    }

    @Test
    fun `when a transient failure occurs while updating the Faire product, returns Failed with retriable true`() {
        val (posProductId, _) = createValidPosProduct(unmatchedOptionsCount = 1)

        brandFaireInternalClient.productUpdateApiFailureExceptionQueue.add(
            ApiFailureException(
                ApiFailure(
                    requestMethod = "POST",
                    message = "Network timeout occurred",
                    reason = ApiFailureReason.NETWORK_ERROR,
                ),
            ),
        )

        val result = brandsPosTester.inBrandLinkScope {
            brandPosProductOptionImporter.importPosProductOptions(brandLinkToken, posProductId)
        }

        assertThat(result).isInstanceOf<ImportResult.Failed>()
        val failedResult = result as ImportResult.Failed
        assertThat(failedResult.reason).matches("""Failed to sync product \[p_\w+\] VARIANT_IMPORT with Faire.""")
        assertThat(failedResult.retriable).isTrue()
    }

    @Test
    fun `when a permanent failure occurs while updating the Faire product, returns Failed with retriable false`() {
        val (posProductId, _) = createValidPosProduct(unmatchedOptionsCount = 1)

        brandFaireInternalClient.productUpdateApiFailureExceptionQueue.add(
            ApiFailureException(
                ApiFailure(
                    requestMethod = "POST",
                    message = "Invalid product data: option name too long",
                    reason = ApiFailureReason.BAD_REQUEST,
                ),
            ),
        )

        val result = brandsPosTester.inBrandLinkScope {
            brandPosProductOptionImporter.importPosProductOptions(brandLinkToken, posProductId)
        }

        assertThat(result).isInstanceOf<ImportResult.Failed>()
        val failedResult = result as ImportResult.Failed
        assertThat(failedResult.reason).matches(
            """Failed to sync product \[p_\w+\] VARIANT_IMPORT with Faire due to non-transient error.""",
        )
        assertThat(failedResult.retriable).isFalse()

        // remove extra log messages
        TestErrorAppender.takeLastMessagesContaining("Failed to sync product VARIANT_IMPORT")
    }

    @Test
    fun `when product update succeeds but returns SOFT_DELETED product, throws SkipJobException`() {
        val (posProductId, _) = createValidPosProduct(unmatchedOptionsCount = 1)

        eventBus.setEventConsumptionPaused<ProductEvent>(true)
        eventBus.setEventConsumptionPaused<ProductOptionEvent>(true)

        // Set the Faire product to SOFT_DELETED before import
        // This simulates a race condition where the product is soft-deleted on the source of truth
        // service between when we prepare the import and when we execute the update
        val faireProduct = getFaireProduct()
        serviceEventFixture.deleteProduct(
            brandToken = brandToken,
            productToken = faireProduct.token!!.toToken(),
        )

        assertThatThrownBy {
            brandsPosTester.inBrandLinkScope {
                brandPosProductOptionImporter.importPosProductOptions(brandLinkToken, posProductId)
            }
        }
            .isInstanceOf(JobHandler.SkipJobException::class.java)
            .hasMessage("The product has been deleted in the source-of-truth service but has not yet been replicated.")
    }

    @Test
    fun `when the Faire product has an option that the POS product does not have and a new variation is added to the POS product, the faire-only option receives the new variation's first value`() {
        // create a Shopify product, import to Faire
        val (posProductId, _) = createValidPosProduct(unmatchedOptionsCount = 1)

        // assert that the Faire product has a Color variation only
        val faireProduct = getFaireProduct()
        val variationMap = faireProduct.variationMap!!
        assertThat(variationMap.entries).hasSize(1)
        assertThat(variationMap.entries.single().name).isEqualTo("Color")

        // add a new option to Faire
        val faireOnlyOptionToken = addFaireOnlyOption(
            productToken = faireProduct.token!!.toToken(),
            variations = listOf(
                ProductOptionEvent.ProductVariation(name = "Color", value = "Faire only Color"),
            ),
        ).token.id
        clock.advance(Duration.ofHours(1))
        brandsPosTester.runFaireBrandPullTasks()

        // add a new Size variation to the Shopify product
        val shopifyProduct = shopifyClient.getProductById(getExternalId(posProductId))!!
        assertThat(shopifyProduct.variants).hasSize(2)

        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.updateProduct(
                product = shopifyProduct.copy(
                    options = shopifyProduct.options + ShopifyProductOption(
                        name = "Size",
                        values = listOf("Small", "Medium"),
                    ),
                    variants = listOf(
                        shopifyProduct.variants.first().copy(option2 = "Small"), // matched variant, will be updated
                        shopifyProduct.variants.last().copy(option2 = "Medium"), // unmatched variant, will be imported
                    ),
                ),
            )
        }

        // run import
        val result = brandsPosTester.inBrandLinkScope {
            brandPosProductOptionImporter.importPosProductOptions(brandLinkToken, posProductId)
        }
        assertThat(result).isInstanceOf<ImportResult.Imported>()

        // assert that the Faire-only option receives the first variation value
        val updatedFaireProduct = getFaireProduct()
        val faireOnlyOption = updatedFaireProduct.options.first { it.token == faireOnlyOptionToken }

        assertThat(faireOnlyOption.variations.map { it.name }).containsExactly("Color", "Size")
        assertThat(faireOnlyOption.variations.map { it.value_ }).containsExactly("Faire only Color", "Small")
    }

    @ParameterizedTest
    @ValueSource(booleans = [true, false])
    fun `when the Faire product has multiple options that the POS product does not have and POS adds a variation, all faire-only options receive the new variation's first value`(
        replicateFaireOnlyOptions: Boolean,
    ) {
        // create a POS product with Color and Size variations and import it to Faire
        val (posProductId, _) = createValidPosProduct(unmatchedOptionsCount = 1)
        val shopifyProduct = shopifyClient.getProductById(getExternalId(posProductId))!!
        val shopifyProductWithColorAndSize = shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.updateProduct(
                product = shopifyProduct.copy(
                    options = listOf(
                        ShopifyProductOption(name = "Color", values = shopifyProduct.options.single().values + "New Color 1"),
                        ShopifyProductOption(name = "Size", values = listOf("Small", "Medium")),
                    ),
                    variants = listOf(
                        shopifyProduct.variants.first().copy(option2 = "Small"),
                        shopifyProduct.variants.last().copy(option2 = "Medium"),
                        shopifyProduct.variants.last().copy(
                            id = null,
                            option1 = "New Color 1",
                            option2 = "Small",
                        ),
                    ),
                ),
            )
        }

        val firstImportResult = brandsPosTester.inBrandLinkScope {
            brandPosProductOptionImporter.importPosProductOptions(brandLinkToken, posProductId)
        }
        assertThat(firstImportResult).isInstanceOf<ImportResult.Imported>()

        // add new Faire-only options and maybe replicate it
        val faireProduct = getFaireProduct()

        addFaireOnlyOption(
            productToken = faireProduct.token!!.toToken(),
            variations = listOf(
                ProductOptionEvent.ProductVariation(name = "Color", value = "Faire Color"),
                ProductOptionEvent.ProductVariation(name = "Size", value = "DUPLICATE SIZE"),
            ),
        )
        addFaireOnlyOption(
            productToken = faireProduct.token!!.toToken(),
            variations = listOf(
                ProductOptionEvent.ProductVariation(name = "Color", value = "Faire Color 2"),
                ProductOptionEvent.ProductVariation(name = "Size", value = "DUPLICATE SIZE"),
            ),
        )

        if (replicateFaireOnlyOptions) {
            clock.advance(Duration.ofHours(1))
            brandsPosTester.runFaireBrandPullTasks()
        }

        // update the POS product with a new pos product option with a variation that doesn't exist on Faire yet
        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.updateProduct(
                product = shopifyProductWithColorAndSize.copy(
                    options = listOf(
                        ShopifyProductOption(name = "Color", values = shopifyProductWithColorAndSize.options.first().values + "New Color 2"),
                        ShopifyProductOption(name = "Size", values = listOf("Small", "Medium")),
                        ShopifyProductOption(name = "Material", values = listOf("Iron", "Rubber", "Wood")),
                    ),
                    variants = listOf(
                        shopifyProductWithColorAndSize.variants[0].copy(option3 = "Iron"),
                        shopifyProductWithColorAndSize.variants[1].copy(option3 = "Rubber"),
                        shopifyProductWithColorAndSize.variants[2].copy(option3 = "Wood"),
                        shopifyProductWithColorAndSize.variants[2].copy(
                            id = null, // new variant
                            option1 = "New Color 2",
                            option2 = "Small",
                            option3 = "Iron",
                        ),
                    ),
                ),
            )
        }

        // import the new pos product option
        val secondImportResult = brandsPosTester.inBrandLinkScope {
            brandPosProductOptionImporter.importPosProductOptions(brandLinkToken, posProductId)
        }
        assertThat(secondImportResult).isInstanceOf<ImportResult.Imported>()

        // ensure the Faire-only options receives the new Material variation
        val updatedFaireProduct = getFaireProduct()
        val faireOnlyOptions = updatedFaireProduct.options.filter { option ->
            option.variations.any { it.value_!!.contains("DUPLICATE SIZE") }
        }

        assertThat(faireOnlyOptions).hasSize(2)

        assertThat(faireOnlyOptions).allSatisfy { faireOnlyOption ->
            val materialVariation = faireOnlyOption.variations.single { it.name == "Material" }
            assertThat(materialVariation.value_).isEqualTo("Iron") // The first Material value
        }

        // When the Faire-only options are not replicated yet, the first product update request doesn't include
        // the Faire-only options and this error is thrown
        TestErrorAppender.removeMessagesContaining("Failed to sync product")
    }

    @Test
    fun `when requirements aren't met and warning the brand is required, a TriggerPostShopifyProductResourceFeedbackJob is published`() {
        val (posProductId, _) = createValidPosProduct(unmatchedOptionsCount = 1)

        // the Faire product having a variation that's not present in the Shopify product is one of the cases where we
        // should warn the brands
        val faireProduct = getFaireProduct()
        for (option in faireProduct.options) {
            serviceEventFixture.updateProductOption(option.token!!.toToken()) { event ->
                event.copy(
                    productVariations = event.productVariations + ProductOptionEvent.ProductVariation(
                        name = "Size",
                        value = "Size ${option.token}",
                    ),
                )
            }
        }
        serviceEventFixture.upsertProductVariationMapFromProductOptions(
            productToken = faireProduct.token!!.toToken(),
            brandToken = brandToken,
        )
        clock.advance(Duration.ofHours(1))
        brandsPosTester.runFaireBrandPullTasks()

        jobPublisher.clearJobs<TriggerPostShopifyProductResourceFeedbackJob>()
        brandsPosTester.inBrandLinkScope {
            brandPosProductOptionImporter.importPosProductOptions(brandLinkToken, posProductId)
        }

        assertThat(jobPublisher.publishedJobsCount<TriggerPostShopifyProductResourceFeedbackJob>()).isEqualTo(1)
    }

    @Test
    fun `when requirements aren't met and warning the brand is not required, no TriggerPostShopifyProductResourceFeedbackJob is published`() {
        val (posProductId, _) = createValidPosProduct(unmatchedOptionsCount = 1)

        // Test with a deleted POS product, which violates the requirement that the product not be deleted
        transactor.callPrimary { session ->
            val dbPosProduct = session.load(posProductId)
            dbPosProduct.deleted = true
        }

        jobPublisher.clearJobs<TriggerPostShopifyProductResourceFeedbackJob>()
        brandsPosTester.inBrandLinkScope {
            brandPosProductOptionImporter.importPosProductOptions(brandLinkToken, posProductId)
        }

        assertThat(jobPublisher.publishedJobsCount<TriggerPostShopifyProductResourceFeedbackJob>()).isEqualTo(0)
    }

    @Test
    fun `when importing options with new images, option images are promoted to product level`() {
        // Create a base product with no product-level images
        val (posProductId, _) = createValidPosProduct(unmatchedOptionsCount = 1)

        // Verify initially no product-level images
        val initialFaireProduct = getFaireProduct()
        assertThat(initialFaireProduct.images).hasSize(1)
        val initialProductImage = initialFaireProduct.images.single()

        // Add an image to the unmatched option
        val unmatchedOptionImageUrl = "https://example.com/new-option-image.jpg"
        addImageToUnmatchedOption(posProductId, unmatchedOptionImageUrl)

        // Import the option
        val result = brandsPosTester.inBrandLinkScope {
            brandPosProductOptionImporter.importPosProductOptions(brandLinkToken, posProductId)
        }
        assertThat(result).isInstanceOf<ImportResult.Imported>()

        // Verify the option image was promoted to product level
        val updatedFaireProduct = getFaireProduct()
        assertThat(updatedFaireProduct.images).hasSize(2)

        with(updatedFaireProduct.images.first()) {
            assertThat(url).isEqualTo(initialProductImage.url) // existing product image remains
            assertThat(sequence).isEqualTo(1) // existing image retains its sequence
            assertThat(type).isEqualTo(Image.Type.PRODUCT)
            assertThat(token).isEqualTo(initialProductImage.token) // token remains the same
        }
        with(updatedFaireProduct.images.last()) {
            assertThat(url).isEqualTo(unmatchedOptionImageUrl) // new option image is added
            assertThat(sequence).isEqualTo(2) // new image gets sequence 1
            assertThat(type).isEqualTo(Image.Type.PRODUCT)
        }
    }

    @Test
    fun `when importing options with images that already exist on product, images are not duplicated`() {
        val (posProductId, _) = createValidPosProduct(unmatchedOptionsCount = 1)

        // Verify the product has one image
        val initialFaireProduct = getFaireProduct()
        assertThat(initialFaireProduct.images).hasSize(1)
        val initialImage = initialFaireProduct.images.single()
        val initialImageUrl = initialImage.url!!

        // Add the same image URL to the unmatched option
        addImageToUnmatchedOption(posProductId, initialImageUrl)

        // Import the option
        val result = brandsPosTester.inBrandLinkScope {
            brandPosProductOptionImporter.importPosProductOptions(brandLinkToken, posProductId)
        }
        assertThat(result).isInstanceOf<ImportResult.Imported>()

        // Verify the image was not duplicated at product level
        val updatedFaireProduct = getFaireProduct()
        assertThat(updatedFaireProduct.images).hasSize(1)
        with(updatedFaireProduct.images.single()) {
            assertThat(url).isEqualTo(initialImageUrl) // existing image remains
            assertThat(sequence).isEqualTo(1) // existing image retains its sequence
            assertThat(type).isEqualTo(Image.Type.PRODUCT)
            assertThat(token).isEqualTo(initialImage.token) // token remains the same
        }
    }

    @Test
    fun `when importing options without images, no product level images are added`() {
        // Create a base product with no images
        val (posProductId, _) = createValidPosProduct(unmatchedOptionsCount = 1)

        // Verify initially no product-level images
        val initialFaireProduct = getFaireProduct()
        assertThat(initialFaireProduct.images).hasSize(1)
        val initialProductImage = initialFaireProduct.images.single()

        // Import the option (which has no images)
        val result = brandsPosTester.inBrandLinkScope {
            brandPosProductOptionImporter.importPosProductOptions(brandLinkToken, posProductId)
        }
        assertThat(result).isInstanceOf<ImportResult.Imported>()

        // Verify still no product-level images
        val updatedFaireProduct = getFaireProduct()
        assertThat(updatedFaireProduct.images).hasSize(1)
        assertThat(updatedFaireProduct.images.single()).isEqualTo(initialProductImage)
    }

    @Test
    fun `when importing multiple options with different images, all unique images are promoted to product level`() {
        // Create a product with multiple unmatched options
        val (posProductId, unmatchedOptionIds) = createValidPosProduct(unmatchedOptionsCount = 2)

        // Add different images to each unmatched option
        val imageUrl1 = "https://example.com/option1-image.jpg"
        val imageUrl2 = "https://example.com/option2-image.jpg"

        addImageToSpecificOption(unmatchedOptionIds[0], imageUrl1)
        addImageToSpecificOption(unmatchedOptionIds[1], imageUrl2)

        val initialFaireProduct = getFaireProduct()
        assertThat(initialFaireProduct.images).hasSize(1)
        val initialProductImage = initialFaireProduct.images.single()

        // Import the options
        val result = brandsPosTester.inBrandLinkScope {
            brandPosProductOptionImporter.importPosProductOptions(brandLinkToken, posProductId)
        }
        assertThat(result).isInstanceOf<ImportResult.Imported>()

        // Verify both images were promoted to product level
        val updatedFaireProduct = getFaireProduct()
        assertThat(updatedFaireProduct.images).hasSize(3)
        with(updatedFaireProduct.images[0]) {
            assertThat(url).isEqualTo(initialProductImage.url) // existing product image remains
            assertThat(sequence).isEqualTo(1) // existing image retains its sequence
            assertThat(type).isEqualTo(Image.Type.PRODUCT)
            assertThat(token).isEqualTo(initialProductImage.token) // token remains the same
        }
        with(updatedFaireProduct.images[1]) {
            assertThat(url).isEqualTo(imageUrl1) // first option image is added
            assertThat(sequence).isEqualTo(2) // new image gets sequence 2
            assertThat(type).isEqualTo(Image.Type.PRODUCT)
        }
        with(updatedFaireProduct.images[2]) {
            assertThat(url).isEqualTo(imageUrl2) // second option image is added
            assertThat(sequence).isEqualTo(3) // new image gets sequence 3
            assertThat(type).isEqualTo(Image.Type.PRODUCT)
        }
    }

    @Test
    fun `when importing options with mix of new and existing images, only new images are promoted`() {
        val (posProductId, unmatchedOptionIds) = createValidPosProduct(unmatchedOptionsCount = 2)
        val newImageUrl = "https://example.com/new-image.jpg"

        val initialFaireProduct = getFaireProduct()
        assertThat(initialFaireProduct.images).hasSize(1)
        val initialProductImage = initialFaireProduct.images.single()

        // Add existing image to first option and new image to second option
        addImageToSpecificOption(unmatchedOptionIds[0], initialProductImage.url!!)
        addImageToSpecificOption(unmatchedOptionIds[1], newImageUrl)

        // Import the options
        val result = brandsPosTester.inBrandLinkScope {
            brandPosProductOptionImporter.importPosProductOptions(brandLinkToken, posProductId)
        }
        assertThat(result).isInstanceOf<ImportResult.Imported>()

        // Verify only the new image was added
        val updatedFaireProduct = getFaireProduct()
        assertThat(updatedFaireProduct.images).hasSize(2)
        with(updatedFaireProduct.images.first()) {
            assertThat(url).isEqualTo(initialProductImage.url) // existing image remains
            assertThat(sequence).isEqualTo(1) // existing image retains its sequence
            assertThat(type).isEqualTo(Image.Type.PRODUCT)
            assertThat(token).isEqualTo(initialProductImage.token) // token remains the same
        }
        with(updatedFaireProduct.images.last()) {
            assertThat(url).isEqualTo(newImageUrl) // new image is added
            assertThat(sequence).isEqualTo(2) // new image gets sequence 2
            assertThat(type).isEqualTo(Image.Type.PRODUCT)
        }
    }

    @Test
    fun `when importing options with new images and content sync enabled, publishes FaireProductImagesChangedJob`() {
        brandsPosTester.enableContentSyncFields(pushImages = true)

        // Create a product with an unmatched option
        val (posProductId, _) = createValidPosProduct(unmatchedOptionsCount = 1)

        // Add an image to the unmatched option
        val unmatchedOptionImageUrl = "https://example.com/new-option-image.jpg"
        addImageToUnmatchedOption(posProductId, unmatchedOptionImageUrl)

        // Clear any existing jobs
        jobPublisher.takePublishedJobs<FaireProductImagesChangedJob>()

        // Import the option
        val result = brandsPosTester.inBrandLinkScope {
            brandPosProductOptionImporter.importPosProductOptions(brandLinkToken, posProductId)
        }
        assertThat(result).isInstanceOf<ImportResult.Imported>()

        // Verify the job was published
        val publishedJobs = jobPublisher.takePublishedJobs<FaireProductImagesChangedJob>()
        assertThat(publishedJobs).hasSize(1)
        with(publishedJobs.single()) {
            assertThat(brandLinkToken).isEqualTo(brandLinkToken)
            assertThat(this.posProductId).isEqualTo(posProductId)
            assertThat(pushAllImages).isTrue()
        }
    }

    @Test
    fun `when importing options without images, does not publish FaireProductImagesChangedJob`() {
        brandsPosTester.enableContentSyncFields(pushImages = true)

        // Create a product with an unmatched option (no images)
        val (posProductId, _) = createValidPosProduct(unmatchedOptionsCount = 1)

        // Clear any existing jobs
        jobPublisher.takePublishedJobs<FaireProductImagesChangedJob>()

        // Import the option
        val result = brandsPosTester.inBrandLinkScope {
            brandPosProductOptionImporter.importPosProductOptions(brandLinkToken, posProductId)
        }
        assertThat(result).isInstanceOf<ImportResult.Imported>()

        // Verify no job was published
        val publishedJobs = jobPublisher.takePublishedJobs<FaireProductImagesChangedJob>()
        assertThat(publishedJobs).isEmpty()
    }

    @Test
    fun `when importing options with images but content sync disabled on brand link, does not publish FaireProductImagesChangedJob`() {
        brandsPosTester.disableContentSync()

        // Create a product with an unmatched option
        val (posProductId, _) = createValidPosProduct(unmatchedOptionsCount = 1)

        // Add an image to the unmatched option
        val unmatchedOptionImageUrl = "https://example.com/new-option-image.jpg"
        addImageToUnmatchedOption(posProductId, unmatchedOptionImageUrl)

        // Clear any existing jobs
        jobPublisher.takePublishedJobs<FaireProductImagesChangedJob>()

        // Import the option
        val result = brandsPosTester.inBrandLinkScope {
            brandPosProductOptionImporter.importPosProductOptions(brandLinkToken, posProductId)
        }
        assertThat(result).isInstanceOf<ImportResult.Imported>()

        // Verify no job was published
        val publishedJobs = jobPublisher.takePublishedJobs<FaireProductImagesChangedJob>()
        assertThat(publishedJobs).isEmpty()
    }

    @Test
    fun `when importing options with existing images, does not publish FaireProductImagesChangedJob`() {
        brandsPosTester.enableContentSyncFields(pushImages = true)

        // Create a product with an unmatched option
        val (posProductId, _) = createValidPosProduct(unmatchedOptionsCount = 1)

        // Get the existing product image URL
        val initialFaireProduct = getFaireProduct()
        val existingImageUrl = initialFaireProduct.images.single().url!!

        // Add the same existing image URL to the unmatched option
        addImageToUnmatchedOption(posProductId, existingImageUrl)

        // Clear any existing jobs
        jobPublisher.takePublishedJobs<FaireProductImagesChangedJob>()

        // Import the option
        val result = brandsPosTester.inBrandLinkScope {
            brandPosProductOptionImporter.importPosProductOptions(brandLinkToken, posProductId)
        }
        assertThat(result).isInstanceOf<ImportResult.Imported>()

        // Verify no job was published (since no new product-level images were created)
        val publishedJobs = jobPublisher.takePublishedJobs<FaireProductImagesChangedJob>()
        assertThat(publishedJobs).isEmpty()
    }

    @Test
    fun `when importing multiple options with the same image, image is only promoted to product level once`() {
        // Create a product with multiple unmatched options
        val (posProductId, unmatchedOptionIds) = createValidPosProduct(unmatchedOptionsCount = 2)

        // Add the same image URL to both unmatched options
        val sharedImageUrl = "https://example.com/shared-image.jpg"
        addImageToSpecificOption(unmatchedOptionIds[0], sharedImageUrl)
        addImageToSpecificOption(unmatchedOptionIds[1], sharedImageUrl)

        val initialFaireProduct = getFaireProduct()
        assertThat(initialFaireProduct.images).hasSize(1)
        val initialProductImage = initialFaireProduct.images.single()

        // Import the options
        val result = brandsPosTester.inBrandLinkScope {
            brandPosProductOptionImporter.importPosProductOptions(brandLinkToken, posProductId)
        }
        assertThat(result).isInstanceOf<ImportResult.Imported>()

        // Verify the shared image was promoted to product level only once
        val updatedFaireProduct = getFaireProduct()
        assertThat(updatedFaireProduct.images).hasSize(2) // initial + shared image (only once)

        with(updatedFaireProduct.images.first()) {
            assertThat(url).isEqualTo(initialProductImage.url) // existing product image remains
            assertThat(sequence).isEqualTo(1) // existing image retains its sequence
            assertThat(type).isEqualTo(Image.Type.PRODUCT)
            assertThat(token).isEqualTo(initialProductImage.token) // token remains the same
        }
        with(updatedFaireProduct.images.last()) {
            assertThat(url).isEqualTo(sharedImageUrl) // shared image is added only once
            assertThat(sequence).isEqualTo(2) // new image gets sequence 2
            assertThat(type).isEqualTo(Image.Type.PRODUCT)
        }
    }

    @Test
    fun `when product has manually linked options and new unmatched options, new options are imported`() {
        val (posProductId, unmatchedOptionIds) = createValidPosProduct(matchedOptionsCount = 2, unmatchedOptionsCount = 1)

        // Mark one of the matched options as manual
        transactor.callPrimary { session ->
            val dbPosProduct = session.load(posProductId)
            val matchedOptions = dbPosProduct.options.filter { it.id !in unmatchedOptionIds }

            val matches = BrandProductOptionMatchQueries.getByPosOptionIds(
                session = session,
                brandLinkId = brandLinkId,
                posOptionIds = listOf(matchedOptions.first().id),
            )
            assertThat(matches).hasSize(1)

            // Update to MANUAL match source
            val match = matches.first()
            match.match_source = BrandMatchSource.MANUAL
            session.update(match)
        }

        // Import should succeed and import the unmatched option
        val result = brandsPosTester.inBrandLinkScope {
            brandPosProductOptionImporter.importPosProductOptions(brandLinkToken, posProductId)
        }

        assertThat(result).isInstanceOf<ImportResult.Imported>()
        assertThat(hasPosProductOptionBeenImportedToFaire(unmatchedOptionIds.single())).isTrue()
    }

    @Test
    fun `when product has only manually linked options and no new options, import is skipped`() {
        val (posProductId, _) = createValidPosProduct(matchedOptionsCount = 2, unmatchedOptionsCount = 0)

        // Mark all matched options as manual
        transactor.callPrimary { session ->
            val dbPosProduct = session.load(posProductId)
            val matches = BrandProductOptionMatchQueries.getByPosOptionIds(
                session = session,
                brandLinkId = brandLinkId,
                posOptionIds = dbPosProduct.options.map { it.id },
            )
            assertThat(matches).hasSize(2)

            // Update all to MANUAL match source
            for (match in matches) {
                match.match_source = BrandMatchSource.MANUAL
                session.update(match)
            }
        }

        // Import should be skipped because there are no new options to create
        val result = brandsPosTester.inBrandLinkScope {
            brandPosProductOptionImporter.importPosProductOptions(brandLinkToken, posProductId)
        }

        assertThat(result).isInstanceOf<ImportResult.NotImported>()
        assertThat((result as ImportResult.NotImported).reason).isEqualTo("No new pos product options to create")
    }

    @Test
    fun `when product has manually linked options, existing manual matches are preserved after import`() {
        val (posProductId, unmatchedOptionIds) = createValidPosProduct(matchedOptionsCount = 2, unmatchedOptionsCount = 1)

        // Mark one of the matched options as manual and record its details
        val manualMatchDetails = transactor.callPrimary { session ->
            val dbPosProduct = session.load(posProductId)
            val matchedOptions = dbPosProduct.options.filter { it.id !in unmatchedOptionIds }

            val matches = BrandProductOptionMatchQueries.getByPosOptionIds(
                session = session,
                brandLinkId = brandLinkId,
                posOptionIds = listOf(matchedOptions.first().id),
            )
            assertThat(matches).hasSize(1)

            // Update to MANUAL match source
            val match = matches.first()
            match.match_source = BrandMatchSource.MANUAL
            session.update(match)

            // Record the details
            Triple(match.id, match.pos_product_option!!.id, match.faire_product_option.token)
        }

        // Import the new option
        val result = brandsPosTester.inBrandLinkScope {
            brandPosProductOptionImporter.importPosProductOptions(brandLinkToken, posProductId)
        }

        assertThat(result).isInstanceOf<ImportResult.Imported>()

        // Verify the manual match is still preserved with the same details
        transactor.callPrimaryReadOnly { session ->
            val match = BrandProductOptionMatchQueries.findById(session, manualMatchDetails.first)
            assertThat(match).isNotNull()
            assertThat(match.match_source).isEqualTo(BrandMatchSource.MANUAL)
            assertThat(match.pos_product_option?.id).isEqualTo(manualMatchDetails.second)
            assertThat(match.faire_product_option.token).isEqualTo(manualMatchDetails.third)
            assertThat(match.match_status).isEqualTo(MatchStatus.MATCHED)
        }

        // Verify the new option was imported with automatic match source
        val newOptionMatches = transactor.callPrimaryReadOnly { session ->
            BrandProductOptionMatchQueries.getByPosOptionIds(
                session = session,
                brandLinkId = brandLinkId,
                posOptionIds = unmatchedOptionIds,
            )
        }
        assertThat(newOptionMatches).hasSize(1)
        assertThat(newOptionMatches.first().match_source).isEqualTo(BrandMatchSource.AUTOMATIC_BY_OPTION_IMPORT)
    }

    @Test
    fun `when an explicit target Faire product is given, unmatched options are imported to it and pending options are skipped`() {
        val (posProductId, unmatchedOptionIds) = createValidPosProduct(unmatchedOptionsCount = 2)
        val targetFaireProductToken = getFaireProduct().token!!.toToken<PRODUCT>()
        unmatchAllOptions(posProductId)
        val pendingOptionId = unmatchedOptionIds.first()
        val importedOptionId = unmatchedOptionIds.last()
        createPendingEntityResolutionLink(pendingOptionId)

        val result = brandsPosTester.inBrandLinkScope {
            brandPosProductOptionImporter.importPosProductOptions(
                brandLinkToken = brandLinkToken,
                posProductId = posProductId,
                targetFaireProductToken = targetFaireProductToken,
            )
        }

        assertThat(result).isEqualTo(ImportResult.Imported)
        assertThat(hasPosProductOptionBeenImportedToFaire(importedOptionId)).isTrue()
        assertThat(hasPosProductOptionBeenImportedToFaire(pendingOptionId)).isFalse()
    }

    private fun unmatchAllOptions(posProductId: Id<DbPosProduct>) {
        transactor.callPrimary { session ->
            val dbMatches = BrandProductOptionMatchQueries.getByPosOptionIds(
                session = session,
                brandLinkId = brandLinkId,
                posOptionIds = session.load(posProductId).options.map { it.id },
            )
            for (dbMatch in dbMatches) {
                dbMatch.pos_product_option = null
                session.update(dbMatch)
            }
        }
    }

    private fun createPendingEntityResolutionLink(posProductOptionId: Id<DbPosProductOption>) {
        transactor.callPrimary { session ->
            pendingLinkFactory.create(
                session = session,
                dbBrandLink = session.load(brandLinkId),
                faireProductOptionToken = Token.generate(),
                requestToken = Token.generate(),
                shopifyVariantId = session.load(posProductOptionId).external_id.toLong(),
                confidenceScore = PENDING_CONFIDENCE_SCORE,
            )
        }
    }

    @Test
    fun `when a new variant is a preorder and the brand has a default ship window, it is created as a dated preorder`() {
        clock.setNow(DateTime.parse("2026-11-25T15:00:00Z"))
        seedPreorderSettings(
            missingShipWindowHandling = PreorderMissingShipWindowHandling.DEFAULT_SHIP_WINDOW,
            defaultShipWindowStartDaysAfterBecomingPreorder = 30,
            defaultShipWindowEndDaysAfterStart = 14,
            orderDeadline = PreorderOrderDeadline.UNPUBLISH_AT_SHIP_WINDOW_START,
        )
        val (posProductId, unmatchedOptionIds) = createValidPosProduct(matchedOptionsCount = 1, unmatchedOptionsCount = 1)

        val newOption = importAndTakeNewOptionUpdate(posProductId)

        with(newOption) {
            assertThat(orderabilityType).isEqualTo(PREORDER)
            assertThat(expectedShipDate).isEqualTo(Instant.parse("2026-12-25T12:59:59Z").toEpochMilli())
            assertThat(expectedShipWindowDays).isEqualTo(14L)
            assertThat(stopSellingAt).isEqualTo(Instant.parse("2026-12-25T12:59:59Z").toEpochMilli())
            assertThat(lifecycleState).isEqualTo(LifecycleState.PUBLISHED)
        }
        assertThat(findClassifiedPosProductOptionIds()).contains(unmatchedOptionIds.single())
        assertThat(findAppliedPosProductOptionIds()).contains(unmatchedOptionIds.single())
    }

    @Test
    fun `when a new variant is a preorder with no ship date and the product is published, it is created as a draft preorder`() {
        seedPreorderSettings(missingShipWindowHandling = PreorderMissingShipWindowHandling.IMPORT_AS_DRAFT)
        val (posProductId, unmatchedOptionIds) = createValidPosProduct(matchedOptionsCount = 1, unmatchedOptionsCount = 1)
        assertThat(getFaireProduct().lifecycleState).isEqualTo(LifecycleState.PUBLISHED)

        val newOption = importAndTakeNewOptionUpdate(posProductId)

        with(newOption) {
            assertThat(orderabilityType).isEqualTo(PREORDER)
            assertThat(expectedShipDate).isNull()
            assertThat(expectedShipWindowDays).isNull()
            assertThat(stopSellingAt).isNull()
            assertThat(lifecycleState).isEqualTo(LifecycleState.DRAFT)
        }
        assertThat(findClassifiedPosProductOptionIds()).contains(unmatchedOptionIds.single())
    }

    @Test
    fun `when a new variant is a preorder with no ship date and the product is a draft, it keeps the usual lifecycle state`() {
        seedPreorderSettings(missingShipWindowHandling = PreorderMissingShipWindowHandling.IMPORT_AS_DRAFT)
        val (posProductId, _) = createValidPosProduct(matchedOptionsCount = 1, unmatchedOptionsCount = 1)
        serviceEventFixture.updateProduct(getFaireProduct().token!!.toToken()) { event ->
            event.copy(lifecycleState = LifecycleState.DRAFT)
        }

        val newOption = importAndTakeNewOptionUpdate(posProductId)

        with(newOption) {
            assertThat(orderabilityType).isEqualTo(PREORDER)
            assertThat(expectedShipDate).isNull()
            assertThat(lifecycleState).isEqualTo(LifecycleState.PUBLISHED)
        }
    }

    @Test
    fun `when the preorder sync toggle is off, new variants are created without preorder fields`() {
        seedPreorderSettings(missingShipWindowHandling = PreorderMissingShipWindowHandling.IMPORT_AS_DRAFT)
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_PREORDER_SYNC_PREFERENCES_261117, false)
        val (posProductId, _) = createValidPosProduct(matchedOptionsCount = 1, unmatchedOptionsCount = 1)

        val newOption = importAndTakeNewOptionUpdate(posProductId)

        assertThat(newOption.orderabilityType).isNull()
        assertThat(newOption.lifecycleState).isEqualTo(LifecycleState.PUBLISHED)
        assertThat(findClassifiedPosProductOptionIds()).isEmpty()
    }

    @Test
    fun `when the brand syncs preorders as available to ship, new variants are created without preorder fields`() {
        seedPreorderSettings(mode = PreorderProductSyncMode.SYNC_AS_AVAILABLE_TO_SHIP)
        val (posProductId, _) = createValidPosProduct(matchedOptionsCount = 1, unmatchedOptionsCount = 1)

        val newOption = importAndTakeNewOptionUpdate(posProductId)

        assertThat(newOption.orderabilityType).isNull()
        assertThat(findClassifiedPosProductOptionIds()).isEmpty()
    }

    @Test
    fun `when a new variant is not classified as a preorder, it is created without preorder fields`() {
        seedPreorderSettings(
            missingShipWindowHandling = PreorderMissingShipWindowHandling.IMPORT_AS_DRAFT,
            titleKeyword = "presale",
        )
        val (posProductId, _) = createValidPosProduct(matchedOptionsCount = 1, unmatchedOptionsCount = 1)

        val newOption = importAndTakeNewOptionUpdate(posProductId)

        assertThat(newOption.orderabilityType).isNull()
        assertThat(newOption.lifecycleState).isEqualTo(LifecycleState.PUBLISHED)
        assertThat(findClassifiedPosProductOptionIds()).isEmpty()
    }

    @Test
    fun `when a new variant is a preorder with a dated description, it is created as a published dated preorder`() {
        clock.setNow(DateTime.parse("2027-01-15T15:00:00Z"))
        seedPreorderSettings(missingShipWindowHandling = PreorderMissingShipWindowHandling.IMPORT_AS_DRAFT)
        val (posProductId, _) = createValidPosProduct(matchedOptionsCount = 1, unmatchedOptionsCount = 1)
        transactor.callPrimary { session ->
            session.load(posProductId).description = "<p>Ships March 2027</p>"
        }
        assertThat(getFaireProduct().lifecycleState).isEqualTo(LifecycleState.PUBLISHED)

        val newOption = importAndTakeNewOptionUpdate(posProductId)

        with(newOption) {
            assertThat(orderabilityType).isEqualTo(PREORDER)
            assertThat(expectedShipDate).isEqualTo(Instant.parse("2027-03-01T12:59:59Z").toEpochMilli())
            assertThat(expectedShipWindowDays).isEqualTo(30L)
            assertThat(stopSellingAt).isNull()
            assertThat(lifecycleState).isEqualTo(LifecycleState.PUBLISHED)
        }
    }

    @Test
    fun `when a flagged selling-plan-only variant is added to a draft product, it is created with preorder fields`() {
        seedFlaggedSellingPlanSettings()
        val (posProductId, unmatchedOptionIds) = createValidPosProduct(matchedOptionsCount = 1, unmatchedOptionsCount = 1)
        attachPreorderSellingPlan(unmatchedOptionIds.single())
        serviceEventFixture.updateProduct(getFaireProduct().token!!.toToken()) { event ->
            event.copy(lifecycleState = LifecycleState.DRAFT)
        }

        val newOption = importAndTakeNewOptionUpdate(posProductId)

        assertThat(newOption.orderabilityType).isEqualTo(PREORDER)
        assertThat(newOption.expectedShipDate).isNotNull()
        assertThat(findClassifiedPosProductOptionIds()).contains(unmatchedOptionIds.single())
        assertThat(findAppliedPosProductOptionIds()).contains(unmatchedOptionIds.single())
    }

    @Test
    fun `when a flagged selling-plan-only variant is added to a live product, it is created as a draft preorder option`() {
        seedFlaggedSellingPlanSettings()
        val (posProductId, unmatchedOptionIds) = createValidPosProduct(matchedOptionsCount = 1, unmatchedOptionsCount = 1)
        attachPreorderSellingPlan(unmatchedOptionIds.single())
        assertThat(getFaireProduct().lifecycleState).isEqualTo(LifecycleState.PUBLISHED)

        val newOption = importAndTakeNewOptionUpdate(posProductId)

        with(newOption) {
            assertThat(orderabilityType).isEqualTo(PREORDER)
            assertThat(expectedShipDate).isNotNull()
            assertThat(lifecycleState).isEqualTo(LifecycleState.DRAFT)
        }
        assertThat(getFaireProduct().lifecycleState).isEqualTo(LifecycleState.PUBLISHED)
        assertThat(findClassifiedPosProductOptionIds()).contains(unmatchedOptionIds.single())
        assertThat(findAppliedPosProductOptionIds()).contains(unmatchedOptionIds.single())
    }

    private fun seedFlaggedSellingPlanSettings() {
        seedPreorderSettings(
            titleKeyword = "presale",
            missingShipWindowHandling = PreorderMissingShipWindowHandling.DEFAULT_SHIP_WINDOW,
            defaultShipWindowStartDaysAfterBecomingPreorder = 30,
            orderDeadline = PreorderOrderDeadline.UNPUBLISH_AT_SHIP_WINDOW_START,
            sellingPlanMatchHandling = SellingPlanMatchHandling.FLAG_FOR_REVIEW,
        )
    }

    private fun attachPreorderSellingPlan(posProductOptionId: Id<DbPosProductOption>) {
        transactor.callPrimary { session ->
            val dbPosOption = session.load(posProductOptionId)
            preorderSellingPlanSeeder.seed(session, dbPosOption.pos_link, listOf(dbPosOption))
        }
    }

    private fun seedPreorderSettings(
        mode: PreorderProductSyncMode = PreorderProductSyncMode.SYNC_AS_PREORDER,
        titleKeyword: String = "Title",
        missingShipWindowHandling: PreorderMissingShipWindowHandling? = null,
        defaultShipWindowStartDaysAfterBecomingPreorder: Int? = null,
        defaultShipWindowEndDaysAfterStart: Int? = null,
        orderDeadline: PreorderOrderDeadline? = null,
        sellingPlanMatchHandling: SellingPlanMatchHandling? = null,
    ) {
        brandsPosTester.updateBrandSettings { it.copy(importProductsToFaireAs = ProductCreationLifecycleState.PUBLISHED) }
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_PREORDER_SYNC_PREFERENCES_261117, true)
        transactor.callPrimary { session ->
            preorderSyncSettingSeeder.seed(
                session = session,
                dbBrandLink = session.load(brandLinkId),
                mode = mode,
                keywordsBySource = mapOf(PreorderSignalSource.TITLE to listOf(titleKeyword)) +
                    if (sellingPlanMatchHandling == null) mapOf() else mapOf(PreorderSignalSource.PREORDER_APP to listOf()),
                missingShipWindowHandling = missingShipWindowHandling,
                defaultShipWindowStartDaysAfterBecomingPreorder = defaultShipWindowStartDaysAfterBecomingPreorder,
                defaultShipWindowEndDaysAfterStart = defaultShipWindowEndDaysAfterStart,
                orderDeadline = orderDeadline,
                sellingPlanMatchHandling = sellingPlanMatchHandling,
            )
        }
    }

    private fun importAndTakeNewOptionUpdate(posProductId: Id<DbPosProduct>): BrandProductOptionUpdate {
        catalogsRPCServiceClient.takeRequests(CatalogsRPCServiceClient::UpdateProduct)
        val result = brandsPosTester.inBrandLinkScope {
            brandPosProductOptionImporter.importPosProductOptions(brandLinkToken, posProductId)
        }
        assertThat(result).isInstanceOf<ImportResult.Imported>()

        return catalogsRPCServiceClient.takeRequests(CatalogsRPCServiceClient::UpdateProduct)
            .single()
            .product!!
            .options
            .single { it.token == null }
    }

    private fun findAppliedPosProductOptionIds(): List<Id<DbPosProductOption>> {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbPreorderSyncClassifiedProductOptionTable) { classifiedOptions ->
                addEq(classifiedOptions.brandLinkId, brandLinkId)
                addIsNotNull(classifiedOptions.appliedToFaireProductAt)
            }.list().map { it.posProductOptionId }
        }
    }

    private fun findClassifiedPosProductOptionIds(): List<Id<DbPosProductOption>> {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbPreorderSyncClassifiedProductOptionTable) { classifiedOptions ->
                addEq(classifiedOptions.brandLinkId, brandLinkId)
                addEq(classifiedOptions.status, PreorderClassificationStatus.DETECTED_PREORDER)
            }.list().map { it.posProductOptionId }
        }
    }

    private fun importNewOptionWhenExistingOptionOffersTesters(): BrandProductOptionUpdate {
        val (posProductId, _) = createValidPosProduct(matchedOptionsCount = 1, unmatchedOptionsCount = 1)
        val existingFaireOption = getFaireProduct().options.single()
        serviceEventFixture.updateProductOption(existingFaireOption.token!!.toToken()) { event ->
            event.copy(hasTesters = true)
        }

        catalogsRPCServiceClient.takeRequests(CatalogsRPCServiceClient::UpdateProduct)
        val result = brandsPosTester.inBrandLinkScope {
            brandPosProductOptionImporter.importPosProductOptions(brandLinkToken, posProductId)
        }
        assertThat(result).isInstanceOf<ImportResult.Imported>()

        return catalogsRPCServiceClient.takeRequests(CatalogsRPCServiceClient::UpdateProduct)
            .single()
            .product!!
            .options
            .single { it.token == null }
    }

    private fun createValidPosProduct(
        matchedOptionsCount: Int = 1,
        deletedOptionsCount: Int = 0,
        unmatchedOptionsCount: Int = 0,
    ): Pair<Id<DbPosProduct>, List<Id<DbPosProductOption>>> {
        require(matchedOptionsCount >= 1) { "At least one matched option is required" }
        val shopifyProductRequest = TestShopifyProducts.buildValidShopifyProduct(
            productId = 1,
            numberOfVariants = matchedOptionsCount.toLong(),
        )

        var shopifyProduct = shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.createProduct(shopifyProductRequest).product!!
        }

        val unmatchedVariantExternalIds = mutableSetOf<Long>()

        // create the new option unmatched, delete it
        val actualUnmatchedOptionsCount = unmatchedOptionsCount + deletedOptionsCount
        if (actualUnmatchedOptionsCount > 0) {
            val newVariants = (1..actualUnmatchedOptionsCount).map { index ->
                val newVariantIndex = shopifyProduct.variants.size + index.toLong()
                TestShopifyProducts.buildValidShopifyProductVariant(
                    productId = shopifyProduct.id!!,
                    index = newVariantIndex,
                    option1Value = "Color ${shopifyProduct.id} - $newVariantIndex",
                )
            }

            unmatchedVariantExternalIds.addAll(newVariants.take(unmatchedOptionsCount).map { it.id!! })

            shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
                shopifyProduct = shopifyClient.updateProduct(
                    product = shopifyProduct.addVariants(newVariants),
                )
            }
        }

        if (deletedOptionsCount > 0) {
            val variantsToDelete = shopifyProduct.variants.takeLast(deletedOptionsCount)

            shopifyProduct = shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
                shopifyClient.updateProduct(
                    product = shopifyProduct.removeVariants(variantIds = variantsToDelete.map { it.id!! }),
                )
            }
        }

        return transactor.callPrimary { session ->
            val dbPosProduct = session.createYawnCriteria(DbPosProductTable) { posProducts ->
                addEq(posProducts.pos_link_id, brandsPosTester.posLinkId!!)
                addEq(posProducts.external_id, shopifyProduct.id!!.toString())
            }.uniqueResult()!!

            insertImportMetadataForPosProductOptions(session, dbPosProduct)

            Pair(
                dbPosProduct.id,
                dbPosProduct.options.filter { it.external_id.toLong() in unmatchedVariantExternalIds }.map { it.id },
            )
        }
    }

    private fun createPosProductWithNewPosProductOptionData(
        colorName: String,
        usdPrice: String,
        cadPrice: String,
        sku: String,
        tariffCode: String,
        weight: Double,
        weightUnit: String,
        imageUrl: String,
    ): Id<DbPosProduct> {
        val (posProductId, _) = createValidPosProduct()

        val posProductExternalId = getExternalId(posProductId)
        val shopifyProduct = shopifyClient.getProductById(posProductExternalId)!!

        // Add a new variant with specific attributes
        val newVariantImage = ShopifyImage(
            id = 12345L,
            src = imageUrl,
            position = shopifyProduct.images.size.toLong(),
        )
        val newVariant = TestShopifyProducts.buildValidShopifyProductVariant(
            productId = shopifyProduct.id!!,
            index = shopifyProduct.variants.size + 1L,
            option1Value = colorName,
        ).copy(
            price = usdPrice,
            presentmentPrices = listOf(
                PresentmentPrice(
                    price = PresentmentPrice.Price(
                        currencyCode = CurrencyUnit.USD.toString(),
                        amount = usdPrice,
                    ),
                ),
                PresentmentPrice(
                    price = PresentmentPrice.Price(
                        currencyCode = CurrencyUnit.CAD.toString(),
                        amount = cadPrice,
                    ),
                ),
            ),
            sku = sku,
            inventoryItemId = 12345L,
            weight = weight,
            weightUnit = weightUnit,
            imageId = newVariantImage.id,
        )

        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.updateProduct(
                product = shopifyProduct
                    .addVariants(listOf(newVariant))
                    .copy(images = shopifyProduct.images + newVariantImage),
            )
            shopifyClient.updateInventoryItem(
                UpdateShopifyInventoryItemRequest(
                    ShopifyInventoryItem(
                        id = newVariant.inventoryItemId,
                        requiresShipping = false,
                        harmonizedSystemCode = tariffCode,
                    ),
                ),
            )
        }

        insertImportMetadataForPosProductOption(newVariant.id!!.toString())

        return posProductId
    }

    private fun insertImportMetadataForPosProductOption(externalId: String) {
        transactor.callPrimary { session ->
            val dbPosProductOption = PosProductOptionQueries.singleByExternalId(
                session = session,
                posLinkId = brandsPosTester.posLinkId!!,
                externalId = externalId,
            )
            insertImportMetadataForPosProductOption(session, dbPosProductOption)
        }
    }

    private fun insertImportMetadataForPosProductOptions(session: WriteSession, dbPosProduct: DbPosProduct) {
        for (dbPosProductOption in dbPosProduct.options) {
            insertImportMetadataForPosProductOption(session, dbPosProductOption)
        }
    }

    private fun insertImportMetadataForPosProductOption(session: WriteSession, dbPosProductOption: DbPosProductOption) {
        val dbImportMetadata = DbBrandPosProductOptionImportMetadata().apply {
            brandLink = session.load(brandsPosTester.getBrandLinkId())
            posProductOption = session.load(dbPosProductOption.id)
            wasMatchedAfterLastMadeAvailable = false
        }

        session.save(dbImportMetadata)
    }

    private fun hasPosProductOptionBeenImportedToFaire(posProductOptionId: Id<DbPosProductOption>): Boolean {
        return getMatchedFaireProductOption(posProductOptionId) != null
    }

    private fun getMatchedFaireProductOption(
        posProductOptionId: Id<DbPosProductOption>,
    ): InternalProductOption? {
        val posProductOptionName = transactor.callPrimaryReadOnly { session ->
            session.load(posProductOptionId).name
        }

        return getFaireProduct().options.firstOrNull { it.name == posProductOptionName }
    }

    private fun getMatchedFaireOptionTokensForPosProduct(posProductId: Id<DbPosProduct>): List<Token<PRODUCT_OPTION>> {
        return transactor.callPrimaryReadOnly { session ->
            val posProductOptionExternalIds = session.load(posProductId).options.map { it.external_id }

            BrandProductOptionMatchQueries.findAllMatchedByPosOptionExternalId(
                session = session,
                brandLinkId = brandsPosTester.getBrandLinkId(),
                posOptionExternalIds = posProductOptionExternalIds,
            )
                .map { it.faire_product_option.token }
        }
    }

    private fun newOptions(request: UpdateProductRequest): List<BrandProductOptionUpdate> {
        return request.product!!.options.filter { it.token == null }
    }

    private fun getExternalId(posProductId: Id<DbPosProduct>): Long {
        return transactor.callPrimaryReadOnly { session -> session.load(posProductId).external_id.toLong() }
    }

    private fun getFaireProduct(): InternalProduct {
        return brandFaireInternalClient
            .getAllProducts(requestedBrandToken = brandToken.id)
            .single()
    }

    private fun getPosProductId(externalId: Long): Id<DbPosProduct> {
        return transactor.callPrimaryReadOnly { session ->
            PosProductQueries.singleByExternalId(session, brandsPosTester.posLinkId!!, externalId.toString()).id
        }
    }

    private fun addImageToUnmatchedOption(posProductId: Id<DbPosProduct>, imageUrl: String) {
        val posProductExternalId = getExternalId(posProductId)
        val shopifyProduct = shopifyClient.getProductById(posProductExternalId)!!

        // Find the last (unmatched) variant and add an image to it
        val lastVariant = shopifyProduct.variants.last()
        val newImage = ShopifyImage(
            id = (shopifyProduct.images.maxByOrNull { it.id!! }?.id ?: 0) + 1,
            src = imageUrl,
            position = shopifyProduct.images.size.toLong(),
        )

        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.updateProduct(
                product = shopifyProduct.copy(
                    variants = shopifyProduct.variants.map { variant ->
                        if (variant.id == lastVariant.id) {
                            variant.copy(imageId = newImage.id)
                        } else {
                            variant
                        }
                    },
                    images = shopifyProduct.images + newImage,
                ),
            )
        }
    }

    private fun addImageToSpecificOption(posProductOptionId: Id<DbPosProductOption>, imageUrl: String) {
        // Get the external ID of this specific option and the product that contains it
        val (optionExternalId, posProductExternalId) = transactor.callPrimaryReadOnly { session ->
            val dbPosProductOption = session.load(posProductOptionId)
            Pair(dbPosProductOption.external_id, dbPosProductOption.product.external_id.toLong())
        }

        val shopifyProduct = shopifyClient.getProductById(posProductExternalId)!!

        // Find the variant with this external ID and add an image to it
        val targetVariant = shopifyProduct.variants.first { it.id.toString() == optionExternalId }
        val newImage = ShopifyImage(
            id = (shopifyProduct.images.maxByOrNull { it.id!! }?.id ?: 0) + 1,
            src = imageUrl,
            position = shopifyProduct.images.size.toLong(),
        )

        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.updateProduct(
                product = shopifyProduct.copy(
                    variants = shopifyProduct.variants.map { variant ->
                        if (variant.id == targetVariant.id) {
                            variant.copy(imageId = newImage.id)
                        } else {
                            variant
                        }
                    },
                    images = shopifyProduct.images + newImage,
                ),
            )
        }
    }

    private fun addFaireOnlyOption(
        productToken: Token<PRODUCT>,
        variations: List<ProductOptionEvent.ProductVariation>,
    ): ProductOptionEvent {
        val optionEvent = serviceEventFixture.createProductOption(
            name = variations.first().value,
            productToken = productToken,
            brandToken = brandToken,
            lifecycleState = LifecycleState.PUBLISHED,
            prices = listOf(),
            measurements = Measurements(),
            productVariations = variations,
        )
        serviceEventFixture.upsertProductVariationMapFromProductOptions(
            productToken = productToken,
            brandToken = brandToken,
        )
        return optionEvent
    }

    private fun getVariationValues(entry: ProductVariationMap.Entry): List<String> {
        return entry.values.ifEmpty {
            entry.entryValues.mapNotNull { it.value_ }
        }
    }
}
