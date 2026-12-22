package com.faire.shop_integration.faire.brand.admin

import com.faire.brand.createBrand
import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FAIRE_SYNC_CATALOG_IMPORT
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.USER
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.misk.persistence.TestMigratorService
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.load
import com.faire.proto.data.PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND
import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse
import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse.DiagnosticCheck
import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse.DiagnosticCheckStatus
import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse.SyncFailureImpact
import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse.SyncStage
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState.DRAFT
import com.faire.shop_integration.BrandCatalogImport.ProductSelectionType
import com.faire.shop_integration.BrandCatalogImport.ProductSelectionType.PRODUCT_IDS
import com.faire.shop_integration.BrandCatalogImport.ProductSelectionType.PRODUCT_VARIANT_IDS
import com.faire.shop_integration.BrandLinkSummary.IntegrationOnboardingStage.PREFERENCES_SAVED
import com.faire.shop_integration.BrandProductOptionMatchDetails.BrandMatchSource.MANUAL
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType
import com.faire.shop_integration.faire.BrandFaireInternalClient
import com.faire.shop_integration.faire.brand.DbFaireBrandProduct
import com.faire.shop_integration.faire.brand.DbFaireBrandProductOption
import com.faire.shop_integration.faire.brand.FaireBrandQueries
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.faire.brand.admin.diagnostics.AdminShopifyProductDiagnosticsService
import com.faire.shop_integration.faire.brand.catalog.DbBrandCatalogImport
import com.faire.shop_integration.faire.brand.catalog.ValidatedCatalogImportRequest
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatch
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.syncpos.LinkingData
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOptionPrice
import com.faire.shop_integration.syncpos.common.persistence.DbPosVariation
import com.faire.shop_integration.syncpos.common.persistence.DbPosVariationOrdering
import com.faire.shop_integration.syncpos.listener.PosShopDetailsListenerModule
import com.faire.shop_integration.syncpos.listener.PosSyncEventModule
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val PRODUCT_EXTERNAL_ID = "1001"
private const val OPTION_EXTERNAL_ID = "2001"
private const val SECOND_OPTION_EXTERNAL_ID = "2002"
private const val STORED_VARIATIONS_PER_VARIANT = 3
private val VARIATION_TYPES = listOf("Color", "Size", "Material", "Style")

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_ADMIN)
internal class AdminShopifyProductDiagnosticsServiceTest {
    @MiskTestModule
    val module = AdminShopifyProductDiagnosticsServiceTestModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var diagnosticsService: AdminShopifyProductDiagnosticsService

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var dbPosLinkFactory: DbPosLink.Factory

    @Inject
    private lateinit var dbBrandLinkFactory: DbBrandLink.Factory

    @Inject
    private lateinit var dbPosProductOptionFactory: DbPosProductOption.Factory

    @Inject
    private lateinit var dbFaireBrandProductFactory: DbFaireBrandProduct.Factory

    @Inject
    private lateinit var dbFaireBrandProductOptionFactory: DbFaireBrandProductOption.Factory

    @Inject
    private lateinit var dbBrandProductOptionMatchFactory: DbBrandProductOptionMatch.Factory

    @Inject
    private lateinit var validatedCatalogImportRequestFactory: ValidatedCatalogImportRequest.Factory

    @Inject
    private lateinit var dbBrandCatalogImportFactory: DbBrandCatalogImport.Factory

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var migratorService: TestMigratorService

    @BeforeEach
    fun migrateDatabase() {
        migratorService.startService()
    }

    @Test
    fun `reports not found for an unknown Shopify product id`() {
        val brandToken = Token.generate<BRAND>()
        seedLinkedBrand(brandToken)

        val response = diagnosticsService.diagnoseShopifyProduct(brandToken, "missing")

        with(response) {
            assertThat(found).isFalse()
            assertThat(allStages()).isEmpty()
        }
    }

    @Test
    fun `flags unfinished setup as a silent block for a Shopify product`() {
        val brandToken = Token.generate<BRAND>()
        val (posLinkId, _) = seedLinkedBrand(brandToken, onboardingFinished = false)
        val posProductId = seedPosProduct(posLinkId)
        seedPosProductOption(posProductId, OPTION_EXTERNAL_ID, priceMinor = 1_000)

        val response = diagnosticsService.diagnoseShopifyProduct(brandToken, PRODUCT_EXTERNAL_ID)

        assertThat(response.found).isTrue()
        assertThat(response.check("pos_link_source").status).isEqualTo(DiagnosticCheckStatus.PASS)
        with(response.check("onboarding_stage")) {
            assertThat(status).isEqualTo(DiagnosticCheckStatus.FAIL)
            assertThat(impact).isEqualTo(SyncFailureImpact.SILENT_SKIP)
        }
    }

    @Test
    fun `reports the first failing eligibility rule for a variant without a price`() {
        val brandToken = Token.generate<BRAND>()
        val (posLinkId, _) = seedLinkedBrand(brandToken)
        val posProductId = seedPosProduct(posLinkId)
        val optionId = seedPosProductOption(posProductId, OPTION_EXTERNAL_ID, priceMinor = null)

        val response = diagnosticsService.diagnoseShopifyVariant(brandToken, OPTION_EXTERNAL_ID)

        with(response.check("option_$optionId")) {
            assertThat(status).isEqualTo(DiagnosticCheckStatus.FAIL)
            assertThat(guidanceKey).isEqualTo("option_has_price")
        }
        assertThat(response.check("pre_options_have_prices").status).isEqualTo(DiagnosticCheckStatus.FAIL)
    }

    @Test
    fun `relabels a cross match as a silent skip when an earlier check fails`() {
        val brandToken = Token.generate<BRAND>()
        val (posLinkId, brandLinkId) = seedLinkedBrand(brandToken, onboardingFinished = false)
        val posProductId = seedPosProduct(posLinkId)
        val firstOptionId = seedPosProductOption(posProductId, OPTION_EXTERNAL_ID, priceMinor = 1_000)
        val secondOptionId = seedPosProductOption(posProductId, SECOND_OPTION_EXTERNAL_ID, priceMinor = 1_000)
        seedMatchToNewFaireProduct(brandLinkId, firstOptionId)
        seedMatchToNewFaireProduct(brandLinkId, secondOptionId)

        val response = diagnosticsService.diagnoseShopifyProduct(brandToken, PRODUCT_EXTERNAL_ID)

        with(response.check("cross_match")) {
            assertThat(status).isEqualTo(DiagnosticCheckStatus.FAIL)
            assertThat(impact).isEqualTo(SyncFailureImpact.SILENT_SKIP)
        }
        assertThat(response.variantLinks.map { it.shopifyVariantId to it.matchStatus }).containsExactlyInAnyOrder(
            OPTION_EXTERNAL_ID to MatchStatus.MATCHED,
            SECOND_OPTION_EXTERNAL_ID to MatchStatus.MATCHED,
        )
        assertThat(response.variantLinks.map { it.faireOptionName }).containsOnly("Faire variant")
        assertThat(response.variantLinks.map { it.faireOptionLifecycleState }).doesNotContainNull()
        assertThat(response.variantLinks.map { it.faireProductLifecycleState }).doesNotContainNull()
        assertThat(response.variantLinks.map { it.faireProductToken }.distinct()).hasSize(2)
    }

    @Test
    fun `flags a Faire product that no Shopify product links to`() {
        val brandToken = Token.generate<BRAND>()
        val (_, brandLinkId) = seedLinkedBrand(brandToken)
        val faireProductToken = seedFaireProduct(brandLinkId)

        val response = diagnosticsService.diagnoseFaireProduct(brandToken, faireProductToken.id)

        with(response.check("faire_matched_to_one_pos_product")) {
            assertThat(status).isEqualTo(DiagnosticCheckStatus.FAIL)
            assertThat(guidanceKey).isEqualTo("faire_matched_to_one_pos_product:none")
        }
        assertThat(response.check("faire_brand_has_active_link").status).isEqualTo(DiagnosticCheckStatus.PASS)
    }

    @Test
    fun `fills the inventory, price and content sync stages for a matched product`() {
        val brandToken = Token.generate<BRAND>()
        val (posLinkId, brandLinkId) = seedLinkedBrand(brandToken, enableSyncs = true)
        val posProductId = seedPosProduct(posLinkId)
        val optionId = seedPosProductOption(
            posProductId = posProductId,
            externalId = OPTION_EXTERNAL_ID,
            priceMinor = 1_000,
            upc = "12345",
            trackInventory = false,
        )
        val faireOptionToken = seedMatchToNewFaireProduct(brandLinkId, optionId)

        val response = diagnosticsService.diagnoseShopifyProduct(brandToken, PRODUCT_EXTERNAL_ID)

        assertThat(response.allStages().flatMap { it.checks }.map { it.id }).doesNotHaveDuplicates()
        assertThat(response.check("inventory_sync_on").status).isEqualTo(DiagnosticCheckStatus.PASS)
        with(response.check("inventory_tracking")) {
            assertThat(status).isEqualTo(DiagnosticCheckStatus.FAIL)
            assertThat(impact).isEqualTo(SyncFailureImpact.INVENTORY_SKIPPED)
        }
        assertThat(response.check("price_sync_on").status).isEqualTo(DiagnosticCheckStatus.PASS)
        with(response.priceComparisons.single()) {
            assertThat(this.faireOptionToken).isEqualTo(faireOptionToken.id)
            assertThat(currencyRows.map { Triple(it.currencyCode, it.expectedRetailMinor, it.expectedWholesaleMinor) })
                .containsExactly(Triple("USD", 1_000L, 500L))
        }
        assertThat(response.priceComparison?.checks?.single()?.id).isEqualTo("price_option_$optionId")
        with(response.check("content_gtins_valid")) {
            assertThat(status).isEqualTo(DiagnosticCheckStatus.FAIL)
            assertThat(contentField).isEqualTo("UPC")
        }
        with(checkNotNull(response.contentSyncToggles)) {
            assertThat(masterEnabled).isTrue()
            assertThat(fields.map { it.enabled }).hasSize(8).containsOnly(true)
        }
    }

    @Test
    fun `gives no sync stages to a product with no matched Faire product`() {
        val brandToken = Token.generate<BRAND>()
        val (posLinkId, _) = seedLinkedBrand(brandToken)
        val posProductId = seedPosProduct(posLinkId)
        seedPosProductOption(posProductId, OPTION_EXTERNAL_ID, priceMinor = 1_000)

        val response = diagnosticsService.diagnoseShopifyProduct(brandToken, PRODUCT_EXTERNAL_ID)

        with(response) {
            assertThat(inventorySetup).isNull()
            assertThat(priceSetup).isNull()
            assertThat(priceComparison).isNull()
            assertThat(contentSync).isNull()
            assertThat(priceComparisons).isEmpty()
            assertThat(contentSyncToggles).isNull()
        }
    }

    @Test
    fun `reports which recent imports selected the product by product id or variant id`() {
        val brandToken = Token.generate<BRAND>()
        val (posLinkId, brandLinkId) = seedLinkedBrand(brandToken)
        val posProductId = seedPosProduct(posLinkId)
        val optionId = seedPosProductOption(posProductId, OPTION_EXTERNAL_ID, priceMinor = 1_000)
        val faireOptionToken = seedMatchToNewFaireProduct(brandLinkId, optionId)
        val productIdsImport = seedCatalogImport(brandLinkId, PRODUCT_IDS, productIds = listOf(PRODUCT_EXTERNAL_ID))
        val variantIdsImport = seedCatalogImport(
            brandLinkId = brandLinkId,
            productSelectionType = PRODUCT_VARIANT_IDS,
            productVariantIds = listOf(OPTION_EXTERNAL_ID),
        )
        val otherVariantImport = seedCatalogImport(
            brandLinkId = brandLinkId,
            productSelectionType = PRODUCT_VARIANT_IDS,
            productVariantIds = listOf(SECOND_OPTION_EXTERNAL_ID),
        )

        val response = diagnosticsService.diagnoseFaireOption(brandToken, faireOptionToken.id)

        assertThat(response.check("import_$productIdsImport").evidence).contains("This import selected the product")
        assertThat(response.check("import_$variantIdsImport").evidence).contains("This import selected the product")
        with(response.check("import_$otherVariantImport")) {
            assertThat(status).isEqualTo(DiagnosticCheckStatus.PASS)
            assertThat(evidence).contains("This import didn't select the product")
        }
    }

    @Test
    fun `still diagnoses a product with more variation types than a variant stores`() {
        val brandToken = Token.generate<BRAND>()
        val (posLinkId, _) = seedLinkedBrand(brandToken)
        val posProductId = seedPosProduct(posLinkId)
        val optionId = seedPosProductOption(posProductId, OPTION_EXTERNAL_ID, priceMinor = 1_000)
        seedVariationTypes(
            posProductId = posProductId,
            posProductOptionId = optionId,
            orderingNames = VARIATION_TYPES,
            storedNames = VARIATION_TYPES.take(STORED_VARIATIONS_PER_VARIANT),
        )

        val response = diagnosticsService.diagnoseShopifyProduct(brandToken, PRODUCT_EXTERNAL_ID)

        assertThat(response.check("pre_max_variation_types").status).isEqualTo(DiagnosticCheckStatus.FAIL)
        for (id in listOf("conv_no_multiple_default_options", "conv_no_duplicate_variation_values")) {
            with(response.check(id)) {
                assertThat(status).isEqualTo(DiagnosticCheckStatus.CANNOT_VERIFY)
                assertThat(evidence).containsExactly(
                    "Variation map couldn't be built: NoSuchElementException: Key Style is missing in the map.",
                )
            }
        }
    }

    private fun AdminShopifyProductDiagnosticsResponse.check(id: String): DiagnosticCheck {
        return allStages().flatMap { it.checks }.single { it.id == id }
    }

    private fun AdminShopifyProductDiagnosticsResponse.allStages(): List<SyncStage> = listOfNotNull(
        faireSideTriggers,
        matchState,
        variantImportSilentBlocks,
        variantImportBrandVisible,
        variantEligibility,
        variantImporter,
        bulkSelection,
        bulkPreValidation,
        bulkConversion,
        bulkFaireValidation,
        bulkMatchSave,
        autoCreation,
        recentImports,
        inventorySetup,
        priceSetup,
        priceComparison,
        contentSync,
    )

    private fun seedLinkedBrand(
        brandToken: Token<BRAND>,
        onboardingFinished: Boolean = true,
        enableSyncs: Boolean = false,
    ): Pair<Id<DbPosLink>, Id<DbBrandLink>> {
        serviceEventFixture.createBrand(token = brandToken)

        return transactor.callPrimary { session ->
            val dbFaireBrand = FaireBrandQueries.findByToken(session, brandToken)
            val dbPosLink = dbPosLinkFactory.create(
                session = session,
                posType = RetailerPosType.SHOPIFY,
                linkingData = LinkingData(
                    source = SHOPIFY_SALES_CHANNEL_BRAND,
                    merchantId = "merchant-${brandToken.id}",
                    accessToken = "test-access-token",
                    accessTokenExpiresAt = null,
                    accessRefreshToken = null,
                    abilities = setOf(),
                    appInstalledAt = clock.currentInstant(),
                ),
            )
            dbPosLink.advanceFromLinkingToLinkedState(clock.currentInstant())

            val dbBrandLink = dbBrandLinkFactory.create(
                session = session,
                dbPosLink = dbPosLink,
                dbFaireBrand = dbFaireBrand,
                importProductsToFaireAsPublished = false,
            )
            dbBrandLink.moveToLinkedState()
            if (onboardingFinished) {
                dbBrandLink.integrationOnboardingStage = PREFERENCES_SAVED
            }
            if (enableSyncs) {
                dbBrandLink.enableInventorySync()
                dbBrandLink.enablePushPrices(clock.currentInstant())
                dbBrandLink.enableContentSyncMaster(clock.currentInstant())
                dbBrandLink.enableContentSync(clock.currentInstant())
            }

            session.save(dbPosLink)
            session.save(dbBrandLink)

            dbPosLink.id to dbBrandLink.id
        }
    }

    private fun seedPosProduct(posLinkId: Id<DbPosLink>): Id<DbPosProduct> {
        return transactor.callPrimary { session ->
            val dbPosProduct = DbPosProduct(session.load(posLinkId), PRODUCT_EXTERNAL_ID).apply {
                name = "Shopify product"
                status = "active"
                external_updated_at = clock.currentInstant()
            }
            session.save(dbPosProduct)
            dbPosProduct.id
        }
    }

    private fun seedPosProductOption(
        posProductId: Id<DbPosProduct>,
        externalId: String,
        priceMinor: Long?,
        upc: String? = null,
        trackInventory: Boolean? = null,
    ): Id<DbPosProductOption> {
        return transactor.callPrimary { session ->
            val dbPosProduct = session.load(posProductId)
            val dbPosProductOption = dbPosProductOptionFactory.createInstance(
                dbPosLink = dbPosProduct.pos_link,
                dbPosProduct = dbPosProduct,
                externalId = externalId,
                externalUpdatedAt = clock.currentInstant(),
                transientJson = "{}",
            ).apply {
                name = "Variant $externalId"
                this.upc = upc
            }
            if (trackInventory != null) {
                dbPosProductOption.setTrackInventory(clock, trackInventory)
            }
            session.save(dbPosProductOption)
            if (priceMinor != null) {
                session.save(DbPosProductOptionPrice(dbPosProduct.pos_link.id, dbPosProductOption, "USD", priceMinor))
            }
            dbPosProductOption.id
        }
    }

    private fun seedVariationTypes(
        posProductId: Id<DbPosProduct>,
        posProductOptionId: Id<DbPosProductOption>,
        orderingNames: List<String>,
        storedNames: List<String>,
    ) {
        transactor.callPrimary { session ->
            val dbPosProduct = session.load(posProductId)
            val dbPosProductOption = session.load(posProductOptionId)
            for ((index, name) in orderingNames.withIndex()) {
                session.save(DbPosVariationOrdering(name, listOf("$name value"), dbPosProduct, index))
            }
            for ((index, name) in storedNames.withIndex()) {
                session.save(DbPosVariation(name, "$name value", dbPosProductOption, index))
            }
        }
    }

    private fun seedCatalogImport(
        brandLinkId: Id<DbBrandLink>,
        productSelectionType: ProductSelectionType,
        productIds: List<String> = listOf(),
        productVariantIds: List<String> = listOf(),
    ): Token<FAIRE_SYNC_CATALOG_IMPORT> {
        val validatedRequest = validatedCatalogImportRequestFactory.fromRequest(
            TestShopifyProducts.makeBrandCatalogImport(
                productCreationLifecycleState = DRAFT,
                productSelectionType = productSelectionType,
                productIds = productIds,
                productVariantIds = productVariantIds,
            ),
        )
        return transactor.callPrimary { session ->
            dbBrandCatalogImportFactory.create(
                session = session,
                dbBrandLink = session.load(brandLinkId),
                catalogImportRequest = validatedRequest,
                userToken = Token.generate<USER>(),
            ).token
        }
    }

    private fun seedFaireProduct(brandLinkId: Id<DbBrandLink>): Token<PRODUCT> {
        return transactor.callPrimary { session -> createFaireProduct(session, brandLinkId).token }
    }

    private fun createFaireProduct(session: WriteSession, brandLinkId: Id<DbBrandLink>): DbFaireBrandProduct {
        return dbFaireBrandProductFactory.create(
            session = session,
            token = Token.generate(),
            brandToken = session.load(brandLinkId).faire_brand.token,
            name = "Faire product",
            description = null,
            unitMultiplier = null,
            faireCreatedAt = clock.currentInstant(),
            faireUpdatedAt = clock.currentInstant(),
        )
    }

    private fun seedMatchToNewFaireProduct(
        brandLinkId: Id<DbBrandLink>,
        posProductOptionId: Id<DbPosProductOption>,
    ): Token<PRODUCT_OPTION> {
        return transactor.callPrimary { session ->
            val dbFaireBrandProductOption = dbFaireBrandProductOptionFactory.create(
                session = session,
                dbFaireBrandProduct = createFaireProduct(session, brandLinkId),
                token = Token.generate(),
                name = "Faire variant",
                faireCreatedAt = clock.currentInstant(),
                faireUpdatedAt = clock.currentInstant(),
            )
            dbBrandProductOptionMatchFactory.create(
                session = session,
                dbBrandLink = session.load(brandLinkId),
                dbFaireBrandProductOption = dbFaireBrandProductOption,
                dbPosProductOption = session.load(posProductOptionId),
                matchSourceData = DbBrandProductOptionMatch.Factory.MatchSourceData.Simple(MANUAL),
            )
            dbFaireBrandProductOption.token
        }
    }
}

internal object AdminShopifyProductDiagnosticsServiceTestModule : KAbstractModule() {
    override fun configure() {
        install(AdminBrandPosProductsServiceTestModule)
        install(PosShopDetailsListenerModule())
        install(
            object : PosSyncEventModule() {
                override fun configureListeners() = Unit
            },
        )
        bind<CatalogsServiceClient>().toInstance(mockk(relaxed = true))
        bind<BrandFaireInternalClient>().toInstance(mockk(relaxed = true))
    }
}
