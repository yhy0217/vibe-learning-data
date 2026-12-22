package com.faire.shop_integration.faire.brand.catalog.sync

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.proto.data.PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801
import com.faire.shop_integration.PosProductOptionSearchBy.PRODUCT_NAME
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType
import com.faire.shop_integration.SalesChannelV2MigrationProductImportPreference
import com.faire.shop_integration.SearchPosProductSummary
import com.faire.shop_integration.SearchPosProductVariantSummary
import com.faire.shop_integration.UpdateProductsToImportForSalesChannelV2Request
import com.faire.shop_integration.UpdateProductsToImportForSalesChannelV2Request.ProductImportPreference.DO_NOT_PUBLISH
import com.faire.shop_integration.UpdateProductsToImportForSalesChannelV2Request.ProductImportPreference.PUBLISH
import com.faire.shop_integration.faire.brand.FaireBrandQueries
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.link.brand.DbBrandLinkReleaseStatuses
import com.faire.shop_integration.link.brand.ShopifyBrandOAuthService
import com.faire.shop_integration.syncpos.LinkingData
import com.faire.shop_integration.syncpos.PosLinker
import com.faire.shop_integration.syncpos.common.persistence.DbPosImageV2
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductImportPreference
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.PosProductImportPreferenceState
import com.faire.shop_integration.syncpos.common.persistence.PosProductImportPreferenceState.PROCESSED
import com.faire.shop_integration.syncpos.common.persistence.PosProductImportPreferenceState.REQUESTED
import com.faire.shop_integration.syncpos.common.persistence.PosProductImportPreferenceState.SKIPPED
import com.faire.shop_integration.syncpos.common.persistence.PosProductQueries
import com.faire.shop_integration.syncpos.shopify.product.DbShopifyPosProductValidationResults
import com.faire.shop_integration.util.TestSetupHelper
import com.faire.test.shop_integration.TestBrandsShopifyModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

/**
 * Covers [PosProductImportPreferenceService] directly against manually seeded `DbPosProduct` /
 * `DbPosProductOption` / `DbShopifyPosProductValidationResults` rows instead of a real Shopify pull.
 * Whether a Shopify product pull correctly produces those rows is covered separately (e.g. by
 * ShopifyProductPullerJobHandlerTest and ShopifyPosProductValidationTest); this suite only verifies the
 * search/preference bookkeeping logic. The HTTP-ingress wiring and request validation stay covered by
 * ProductsToImportForSalesChannelV2ActionTest.
 */
@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class PosProductImportPreferenceServiceTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var databaseResetter: TestDatabaseResetter

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var posLinker: PosLinker

    @Inject
    private lateinit var brandLinkFactory: DbBrandLink.Factory

    @Inject
    private lateinit var brandLinkReleaseStatusesFactory: DbBrandLinkReleaseStatuses.Factory

    @Inject
    private lateinit var shopifyBrandOAuthService: ShopifyBrandOAuthService

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var posProductOptionFactory: DbPosProductOption.Factory

    @Inject
    private lateinit var validationResultsFactory: DbShopifyPosProductValidationResults.Factory

    @Inject
    private lateinit var dbPosProductImportPreferenceFactory: DbPosProductImportPreference.Factory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var posProductImportPreferenceService: PosProductImportPreferenceService

    private val brandToken: Token<BRAND> = Token.generate()
    private lateinit var posLinkId: Id<DbPosLink>

    @BeforeEach
    fun setup() {
        // With startService = false, Misk's service lifecycle (and thus TestMigratorService) never
        // runs, so the schema must be migrated explicitly before any query touches these tables.
        databaseResetter.resetDatabase()
        testSetupHelper.createBrand(brandToken = brandToken)

        posLinkId = transactor.callPrimary { session ->
            val dbPosLink = posLinker.createLink(
                session = session,
                posType = RetailerPosType.SHOPIFY,
                linkingData = LinkingData(
                    source = SHOPIFY_SALES_CHANNEL_BRAND,
                    merchantId = "merchant-${brandToken.id}",
                    accessToken = "access-token",
                    accessTokenExpiresAt = null,
                    accessRefreshToken = null,
                    abilities = shopifyBrandOAuthService.getDefaultShopifySalesChannelLinkCapabilities(),
                    appInstalledAt = clock.currentInstant(),
                ),
            )
            posLinker.advanceStateFromLinkingToLinked(session, dbPosLink)

            val dbBrandLink = brandLinkFactory.create(
                session = session,
                dbPosLink = dbPosLink,
                dbFaireBrand = FaireBrandQueries.findByToken(session, brandToken),
                importProductsToFaireAsPublished = false,
            )
            dbBrandLink.moveToLinkedState()
            session.save(dbBrandLink)

            dbPosLink.id
        }
    }

    @Test
    fun `search returns default import preferences when none have been set`() {
        val product1 = seedProduct(externalId = "1", name = "Product 1")
        val product2 = seedProduct(externalId = "2", name = "Product 2")

        val response = search()

        assertThat(response.products).containsExactly(expectedSummary(product1), expectedSummary(product2))
        assertThat(response.productImportPreferences).containsExactlyInAnyOrder(
            SalesChannelV2MigrationProductImportPreference(externalId = "1", importToFaire = true, setByUser = false),
            SalesChannelV2MigrationProductImportPreference(externalId = "2", importToFaire = true, setByUser = false),
        )
        assertThat(response.totalProductsToImport).isEqualTo(2)
        assertThat(response.totalProductsNotToImport).isEqualTo(0)
    }

    @Test
    fun `search reflects an explicitly marked import preference and recomputes totals`() {
        val product1 = seedProduct(externalId = "1", name = "Product 1")
        val product2 = seedProduct(externalId = "2", name = "Product 2")
        markPreference(externalId = "1", importToFaire = false)

        val response = search()

        assertThat(response.products).containsExactly(expectedSummary(product1), expectedSummary(product2))
        assertThat(response.productImportPreferences).containsExactlyInAnyOrder(
            SalesChannelV2MigrationProductImportPreference(externalId = "1", importToFaire = false, setByUser = true),
            SalesChannelV2MigrationProductImportPreference(externalId = "2", importToFaire = true, setByUser = false),
        )
        assertThat(response.totalProductsToImport).isEqualTo(1)
        assertThat(response.totalProductsNotToImport).isEqualTo(1)
    }

    @Test
    fun `search returns setByUser false for a preference the user has not explicitly confirmed`() {
        seedProduct(externalId = "1", name = "Product 1")
        markPreference(externalId = "1", importToFaire = false, setByUser = false)

        val preference = search().productImportPreferences.single()

        assertThat(preference.setByUser).isFalse()
    }

    @Test
    fun `search excludes preferences in SKIPPED or PROCESSED state but still returns the underlying products`() {
        val product1 = seedProduct(externalId = "1", name = "Product 1")
        val product2 = seedProduct(externalId = "2", name = "Product 2")
        markPreference(externalId = "1", importToFaire = true, preferenceState = SKIPPED)
        markPreference(externalId = "2", importToFaire = true, preferenceState = PROCESSED)

        val response = search()

        assertThat(response.products).containsExactly(expectedSummary(product1), expectedSummary(product2))
        assertThat(response.productImportPreferences).isEmpty()
        assertThat(response.totalProductsToImport).isEqualTo(0)
        assertThat(response.totalProductsNotToImport).isEqualTo(0)
    }

    @Test
    fun `search filters products by query while totals continue to reflect the whole catalog`() {
        seedProduct(externalId = "1", name = "Blue Mug")
        seedProduct(externalId = "2", name = "Red Plate")
        markPreference(externalId = "1", importToFaire = false)

        val response = search(query = "Blue")

        assertThat(response.products.map { it.externalId }).containsExactly("1")
        // Totals always reflect the full catalog, not the query-filtered results — see
        // PosProductImportPreferenceService.buildProductImportPreferencesAndPreferenceCounts.
        assertThat(response.totalProductsToImport).isEqualTo(1)
        assertThat(response.totalProductsNotToImport).isEqualTo(1)
    }

    @Test
    fun `search paginates products while preserving preference counts`() {
        seedProduct(externalId = "1", name = "Product 1")
        seedProduct(externalId = "2", name = "Product 2")
        markPreference(externalId = "1", importToFaire = false)

        val response = search(pageNumber = 2, pageSize = 1)

        assertThat(response.products.map { it.externalId }).containsExactly("2")
        assertThat(response.totalProductsToImport).isEqualTo(1)
        assertThat(response.totalProductsNotToImport).isEqualTo(1)
    }

    @Test
    fun `search excludes images with no external or source url from the product summary`() {
        val product = seedProduct(externalId = "1", name = "Product 1", imageUrl = null)

        val summary = search().products.single()

        assertThat(summary.imageUrl).isNull()
        assertThat(summary.externalId).isEqualTo(product.externalId)
    }

    @Test
    fun `update marks an explicit externalId with the requested importToFaire and persists state`() {
        seedProduct(externalId = "1", name = "Product 1")

        update(externalIds = setOf("1"), productImportPreference = DO_NOT_PUBLISH)

        assertThatPreferenceIs(externalId = "1", importToFaire = false, setByUser = true, state = REQUESTED)
    }

    @Test
    fun `update sets setByUser to true when re-confirming an existing preference value`() {
        seedProduct(externalId = "1", name = "Product 1")
        markPreference(externalId = "1", importToFaire = false, setByUser = false)

        update(externalIds = setOf("1"), productImportPreference = DO_NOT_PUBLISH)

        assertThatPreferenceIs(externalId = "1", importToFaire = false, setByUser = true, state = REQUESTED)
    }

    @ParameterizedTest
    @EnumSource(PosProductImportPreferenceState::class, names = ["PROCESSED", "SKIPPED"])
    fun `update does not modify a preference already marked PROCESSED or SKIPPED`(state: PosProductImportPreferenceState) {
        seedProduct(externalId = "1", name = "Product 1")
        markPreference(externalId = "1", importToFaire = true, setByUser = true, preferenceState = state)

        update(externalIds = setOf("1"), productImportPreference = DO_NOT_PUBLISH)

        assertThatPreferenceIs(externalId = "1", importToFaire = true, setByUser = true, state = state)
    }

    @Test
    fun `update with selectAll marks every product the catalog search returns`() {
        seedProduct(externalId = "1", name = "Product 1")
        seedProduct(externalId = "2", name = "Product 2")

        update(externalIds = setOf(), productImportPreference = DO_NOT_PUBLISH, selectAll = true)

        assertThatPreferenceIs(externalId = "1", importToFaire = false, setByUser = true, state = REQUESTED)
        assertThatPreferenceIs(externalId = "2", importToFaire = false, setByUser = true, state = REQUESTED)
    }

    @ParameterizedTest
    @EnumSource(ReleaseBucketScenario::class)
    fun `update only inserts a new PUBLISH preference when the brand is bucketed as an existing integration`(
        scenario: ReleaseBucketScenario,
    ) {
        seedProduct(externalId = "1", name = "Product 1")
        enableReleaseBucketScenario(scenario)

        update(externalIds = setOf("1"), productImportPreference = PUBLISH)

        if (scenario == ReleaseBucketScenario.EXISTING_INTEGRATIONS) {
            assertThatPreferenceIs(externalId = "1", importToFaire = true, setByUser = true, state = REQUESTED)
        } else {
            assertThatPreferenceDoesNotExist(externalId = "1")
        }
    }

    private fun search(
        query: String? = null,
        pageNumber: Long = 1,
        pageSize: Long = 10,
    ) = posProductImportPreferenceService.searchUnlinkedProductsToImportForSalesChannelV2(
        posLinkId = posLinkId,
        query = query,
        searchBy = PRODUCT_NAME,
        pageNumber = pageNumber,
        pageSize = pageSize,
    )

    private fun update(
        externalIds: Set<String>,
        productImportPreference: UpdateProductsToImportForSalesChannelV2Request.ProductImportPreference,
        selectAll: Boolean = false,
    ) {
        posProductImportPreferenceService.upsertProductsToImportForSalesChannelV2(
            posLinkId = posLinkId,
            request = UpdateProductsToImportForSalesChannelV2Request(
                productImportPreference = productImportPreference,
                externalIds = externalIds.toList(),
                selectAll = selectAll,
            ),
            searchBy = PRODUCT_NAME,
        )
    }

    private fun seedProduct(
        externalId: String,
        name: String,
        imageUrl: String? = "https://example.com/$externalId.png",
        productImageMissing: Boolean = false,
    ): SeededProduct {
        transactor.callPrimary { session ->
            val dbPosLink = session.load(posLinkId)
            val dbPosProduct = DbPosProduct(dbPosLink, externalId).apply {
                this.name = name
                status = "active"
                external_updated_at = clock.currentInstant()
                transientJson = "{}"
            }
            session.save(dbPosProduct)

            if (imageUrl != null) {
                val dbPosImage = DbPosImageV2.Factory.create(
                    session = session,
                    sourceUrl = null,
                    externalUrl = imageUrl,
                    externalId = "$externalId-image",
                    status = DbPosImageV2.Status.READY,
                )
                dbPosProduct.imagesV2 = mutableListOf(dbPosImage)
                session.update(dbPosProduct)
            }

            val dbPosProductOption = posProductOptionFactory.createInstance(
                dbPosLink = dbPosLink,
                dbPosProduct = dbPosProduct,
                externalId = "$externalId-option",
                externalUpdatedAt = clock.currentInstant(),
                transientJson = "{}",
            ).apply {
                this.name = name
            }
            session.save(dbPosProductOption)

            validationResultsFactory.create(
                session = session,
                dbPosProduct = dbPosProduct,
                productImageMissing = productImageMissing,
                productOptionPricesMissing = false,
                productOptionsHaveNonPositivePrices = false,
                productOptionPricesMismatchBrandCurrency = false,
                productHasMoreThanThreeOptions = false,
                productHasMoreThanMaxSupportedVariants = false,
            )
        }

        return SeededProduct(externalId = externalId, name = name, imageUrl = imageUrl)
    }

    private fun expectedSummary(product: SeededProduct): SearchPosProductSummary {
        return SearchPosProductSummary(
            externalId = product.externalId,
            name = product.name,
            imageUrl = product.imageUrl,
            variants = listOf(
                SearchPosProductVariantSummary(
                    externalId = "${product.externalId}-option",
                    name = product.name,
                    sku = null,
                ),
            ),
        )
    }

    private data class SeededProduct(
        val externalId: String,
        val name: String,
        val imageUrl: String?,
    )

    private fun markPreference(
        externalId: String,
        importToFaire: Boolean,
        setByUser: Boolean = true,
        preferenceState: PosProductImportPreferenceState = REQUESTED,
    ) {
        transactor.callPrimary { session ->
            val dbPosProduct = PosProductQueries.singleByExternalId(session, posLinkId, externalId)
            dbPosProductImportPreferenceFactory.create(
                session = session,
                posLinkId = posLinkId,
                dbPosProduct = dbPosProduct,
                importToFaire = importToFaire,
                state = preferenceState,
                setByUser = setByUser,
            )
        }
    }

    private fun assertThatPreferenceIs(
        externalId: String,
        importToFaire: Boolean,
        setByUser: Boolean,
        state: PosProductImportPreferenceState,
    ) {
        transactor.callPrimaryReadOnly { session ->
            val dbPosProduct = PosProductQueries.singleByExternalId(session, posLinkId, externalId)
            val dbPreference = PosProductImportPreferenceQueries.getByPosProductId(session, posLinkId, dbPosProduct.id)!!
            assertThat(dbPreference.importToFaire).isEqualTo(importToFaire)
            assertThat(dbPreference.setByUser).isEqualTo(setByUser)
            assertThat(dbPreference.state).isEqualTo(state)
        }
    }

    private fun assertThatPreferenceDoesNotExist(externalId: String) {
        transactor.callPrimaryReadOnly { session ->
            val dbPosProduct = PosProductQueries.singleByExternalId(session, posLinkId, externalId)
            assertThat(PosProductImportPreferenceQueries.getByPosProductId(session, posLinkId, dbPosProduct.id)).isNull()
        }
    }

    private fun enableReleaseBucketScenario(scenario: ReleaseBucketScenario) {
        // Settings are not reset by databaseResetter between parameterized iterations, so every branch
        // must explicitly set the setting rather than relying on a value from a prior iteration.
        settingsMutator.writeSingleValue(
            ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801,
            scenario == ReleaseBucketScenario.NEW_INTEGRATIONS,
        )

        if (scenario == ReleaseBucketScenario.NEW_INTEGRATIONS) {
            transactor.callPrimary { session ->
                val dbBrandLink = BrandLinkQueries.findActiveByPosLinkId(session, posLinkId)!!
                dbBrandLink.releaseStatuses = brandLinkReleaseStatusesFactory.create(
                    session = session,
                    brandLink = dbBrandLink,
                    productAutoCreationAndStatusSyncReleased = true,
                )
            }
        }
    }

    enum class ReleaseBucketScenario {
        NEW_INTEGRATIONS,
        EXISTING_INTEGRATIONS,
    }
}
