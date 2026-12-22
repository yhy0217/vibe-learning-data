package com.faire.shop_integration.faire.brand.catalog.sync

import com.faire.common.SecureRandomString
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.persistence.Transactor
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.shopify.ShopifyProduct
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.faire.brand.catalog.sync.ShopifySalesChannelRemovalSkippedMetric.Job
import com.faire.shop_integration.faire.brand.catalog.sync.ShopifySalesChannelRemovalSkippedMetric.Labels
import com.faire.shop_integration.faire.brand.catalog.sync.ShopifySalesChannelRemovalSkippedMetric.SkipReason
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.syncpos.common.persistence.PosProductImportPreferenceState
import com.faire.shop_integration.syncpos.common.persistence.PosProductImportPreferenceState.PROCESSED
import com.faire.shop_integration.syncpos.common.persistence.PosProductQueries
import com.faire.shop_integration.syncpos.shopify.product.ShopifyProductPullerTask
import com.faire.tasks.TestTaskRunner
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.PosTestDefaults
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakePublicationsGraphQLClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.entities.Publication
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Module
import com.google.inject.Provider
import com.google.inject.Provides
import com.google.inject.util.Modules
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

private const val FAIRE_SALES_CHANNEL_PUBLICATION_HANDLE = "faire-wholesale"
private const val FAIRE_SALES_CHANNEL_PUBLICATION_ID = 123456789101L

@MiskTest(startService = false)
@ExtendWith(TestMetricsExtension::class)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class RemoveFaireSalesChannelsForShopifyProductsJobHandlerComponentTest {
    @MiskTestModule
    val module: Module = Modules.override(
        TestBrandsShopifyModule(),
    ).with(
        object : KAbstractModule() {
            @Provides
            @Singleton
            @Named("legacyProductsToRemoveSalesChannelChunkSize")
            fun legacyProductsToRemoveSalesChannelChunkSize(): Int = 2
        },
    )

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var removeFaireSalesChannelsForShopifyProductsJobHandler: RemoveFaireSalesChannelsForShopifyProductsJobHandler

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var releaseHelper: ProductAutoCreationAndStatusSyncReleaseHelper

    @Inject
    private lateinit var publicationsGraphQLClient: FakePublicationsGraphQLClient

    @Inject
    private lateinit var shopifyProductAutoSyncTestHelper: ShopifyProductAutoSyncTestHelper

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var databaseResetter: TestDatabaseResetter

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var shopifyClient: FakeShopifyClient

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var brandToken: Token<BRAND>
    private lateinit var unmatchedShopifyProduct1: ShopifyProduct
    private lateinit var unmatchedShopifyProduct2: ShopifyProduct
    private lateinit var unmatchedShopifyProduct3: ShopifyProduct
    private lateinit var unmatchedShopifyProduct4: ShopifyProduct
    private lateinit var matchedShopifyProduct5: ShopifyProduct

    @BeforeEach
    fun setup() {
        databaseResetter.resetDatabase()
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        shopifyClient = brandsPosTester.getShopifyClient()
        brandToken = brandsPosTester.brandToken
        shopifyProductAutoSyncTestHelper.disableProductStatusSyncFeatureForNewIntegrations()

        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findByToken(session, brandsPosTester.brandLinkToken!!)
            releaseHelper.recordReleaseStatusForExistingBrandLink(session, dbBrandLink)
        }

        unmatchedShopifyProduct1 = shopifyClient.addProduct(
            TestShopifyProducts.buildValidShopifyProduct(productId = 2, numberOfVariants = 1),
        )
        unmatchedShopifyProduct2 = shopifyClient.addProduct(
            TestShopifyProducts.buildValidShopifyProduct(productId = 3, numberOfVariants = 2),
        )
        unmatchedShopifyProduct3 = shopifyClient.addProduct(
            TestShopifyProducts.buildValidShopifyProduct(productId = 1, numberOfVariants = 2),
        )
        unmatchedShopifyProduct4 = shopifyClient.addProduct(
            TestShopifyProducts.buildValidShopifyProduct(productId = 4, numberOfVariants = 3),
        )
        matchedShopifyProduct5 = shopifyClient.addProduct(TestShopifyProducts.buildValidShopifyProduct(productId = 5, numberOfVariants = 3))

        brandsPosTester.runShopifyProductPullTasks()

        val faireProduct4 = createFaireProduct()
        val faireProduct5 = createFaireProduct()
        brandsPosTester.runFaireBrandPullTasks()

        val variations4 = unmatchedShopifyProduct4.variants
        brandsPosTester.matchSingle(
            faireProduct4.options[0].token!!.toToken(),
            variations4[1].id!!.toString(),

            releaseConflictingMatches = true,
        )

        brandsPosTester.directlyCallUnlinkMatchesAction()

        val variations5 = matchedShopifyProduct5.variants
        brandsPosTester.matchSingle(
            faireProduct5.options[0].token!!.toToken(),
            variations5[1].id!!.toString(),

            releaseConflictingMatches = true,
        )

        taskRunner.runTask<ShopifyProductPullerTask>()

        publicationsGraphQLClient.updateListOfPublicationsForMerchant(
            merchantId = PosTestDefaults.MERCHANT_ID,
            publications = listOf(
                Publication(
                    id = 1,
                    appHandle = "online_store",
                ),
                Publication(
                    id = 2,
                    appHandle = "pos",
                ),
                Publication(
                    id = FAIRE_SALES_CHANNEL_PUBLICATION_ID,
                    appHandle = FAIRE_SALES_CHANNEL_PUBLICATION_HANDLE,
                ),
            ),
        )
    }

    @Test
    fun `removeFaireSalesChannelsJobHandler job should abort if sales channel publication cannot be found`() {
        shopifyProductAutoSyncTestHelper.markProductPreferencesAs(
            posLinkId = brandsPosTester.posLinkId!!,
            externalIds = setOf(
                unmatchedShopifyProduct1.id.toString(),
                unmatchedShopifyProduct2.id.toString(),
                unmatchedShopifyProduct3.id.toString(),
            ),
            importToFaire = false,
        )

        publicationsGraphQLClient.updateListOfPublicationsForMerchant(
            merchantId = PosTestDefaults.MERCHANT_ID,
            publications = listOf(
                Publication(
                    id = 1,
                    appHandle = "online_store",
                ),
                Publication(
                    id = 2,
                    appHandle = "pos",
                ),
            ),
        )

        val jobRun = removeFaireSalesChannelsForShopifyProductsJobHandler.handle(
            RemoveFaireSalesChannelsForShopifyProductsJob(
                posLinkToken = brandsPosTester.posLinkToken!!,
                faireBrandToken = brandToken,
                isScheduledSalesChannelRemoval = false,
            ),
        )

        assertThat(jobRun.state).isEqualTo(RunState.ABORTED)
    }

    @Test
    fun `removeFaireSalesChannelsJobHandler job should skip if release bucket is not applicable`() {
        shopifyProductAutoSyncTestHelper.markProductPreferencesAs(
            posLinkId = brandsPosTester.posLinkId!!,
            externalIds = setOf(
                unmatchedShopifyProduct1.id.toString(),
                unmatchedShopifyProduct2.id.toString(),
                unmatchedShopifyProduct3.id.toString(),
            ),
            importToFaire = false,
        )

        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801, true)
        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findByToken(session, brandsPosTester.brandLinkToken!!)
            releaseHelper.recordReleaseStatusForNewBrandLink(session, dbBrandLink)
        }
        val jobRun = removeFaireSalesChannelsForShopifyProductsJobHandler.handle(
            RemoveFaireSalesChannelsForShopifyProductsJob(
                posLinkToken = brandsPosTester.posLinkToken!!,
                faireBrandToken = brandToken,
                isScheduledSalesChannelRemoval = false,
            ),
        )

        assertThat(jobRun.state).isEqualTo(RunState.DONE)

        with(publicationsGraphQLClient.getProductListings(merchantId = PosTestDefaults.MERCHANT_ID)) {
            assertThat(this[unmatchedShopifyProduct1.id]).isTrue()
            assertThat(this[unmatchedShopifyProduct2.id]).isTrue()
            assertThat(this[unmatchedShopifyProduct3.id]).isTrue()
        }
        shopifyProductAutoSyncTestHelper.assertThatAllExternalIdPreferencesAre(
            posLinkId = brandsPosTester.posLinkId!!,
            externalIds = setOf(
                unmatchedShopifyProduct1.id.toString(),
                unmatchedShopifyProduct2.id.toString(),
                unmatchedShopifyProduct3.id.toString(),
            ),
            posProductImportPreferenceState = PosProductImportPreferenceState.REQUESTED,
            importToFaire = false,
        )
        assertThatAllPosProductsDeleted(
            externalIds = setOf(
                unmatchedShopifyProduct1.id.toString(),
                unmatchedShopifyProduct2.id.toString(),
                unmatchedShopifyProduct3.id.toString(),
            ),
            deleted = false,
        )
    }

    @Test
    fun `removeFaireSalesChannelsJobHandler job should not remove product if product preference is set to import to faire`() {
        shopifyProductAutoSyncTestHelper.markProductPreferencesAs(
            posLinkId = brandsPosTester.posLinkId!!,
            externalIds = setOf(
                unmatchedShopifyProduct1.id.toString(),
                unmatchedShopifyProduct2.id.toString(),
                unmatchedShopifyProduct3.id.toString(),
            ),
            importToFaire = false,
        )

        shopifyProductAutoSyncTestHelper.markProductPreferencesAs(
            posLinkId = brandsPosTester.posLinkId!!,
            externalIds = setOf(unmatchedShopifyProduct1.id.toString()),
            importToFaire = true,
        )

        val jobRun = removeFaireSalesChannelsForShopifyProductsJobHandler.handle(
            RemoveFaireSalesChannelsForShopifyProductsJob(
                posLinkToken = brandsPosTester.posLinkToken!!,
                faireBrandToken = brandToken,
                isScheduledSalesChannelRemoval = false,
            ),
        )

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        with(publicationsGraphQLClient.getProductListings(merchantId = PosTestDefaults.MERCHANT_ID)) {
            assertThat(this[unmatchedShopifyProduct1.id]).isTrue()
            assertThat(this[unmatchedShopifyProduct2.id]).isFalse()
            assertThat(this[unmatchedShopifyProduct3.id]).isFalse()
        }

        assertThatAllPosProductsDeleted(
            externalIds = setOf(unmatchedShopifyProduct1.id.toString()),
            deleted = false,
        )
        assertThatAllPosProductsDeleted(
            externalIds = setOf(
                unmatchedShopifyProduct2.id.toString(),
                unmatchedShopifyProduct3.id.toString(),
            ),
            deleted = true,
        )

        shopifyProductAutoSyncTestHelper.assertThatAllExternalIdPreferencesAre(
            posLinkId = brandsPosTester.posLinkId!!,
            externalIds = setOf(
                unmatchedShopifyProduct1.id.toString(),
            ),
            posProductImportPreferenceState = PROCESSED,
            importToFaire = true,
        )

        shopifyProductAutoSyncTestHelper.assertThatAllExternalIdPreferencesAre(
            posLinkId = brandsPosTester.posLinkId!!,
            externalIds = setOf(
                unmatchedShopifyProduct2.id.toString(),
                unmatchedShopifyProduct3.id.toString(),
            ),
            posProductImportPreferenceState = PROCESSED,
            importToFaire = false,
        )
    }

    @Test
    fun `removeFaireSalesChannelsJobHandler job should remove all applicable products from the Faire sales channel`() {
        shopifyProductAutoSyncTestHelper.markProductPreferencesAs(
            posLinkId = brandsPosTester.posLinkId!!,
            externalIds = setOf(
                unmatchedShopifyProduct1.id.toString(),
                unmatchedShopifyProduct2.id.toString(),
                unmatchedShopifyProduct3.id.toString(),
            ),
            importToFaire = false,
        )

        val jobRun = removeFaireSalesChannelsForShopifyProductsJobHandler.handle(
            RemoveFaireSalesChannelsForShopifyProductsJob(
                posLinkToken = brandsPosTester.posLinkToken!!,
                faireBrandToken = brandToken,
                isScheduledSalesChannelRemoval = false,
            ),
        )

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        with(publicationsGraphQLClient.getProductListings(merchantId = PosTestDefaults.MERCHANT_ID)) {
            assertThat(this[unmatchedShopifyProduct1.id]).isFalse()
            assertThat(this[unmatchedShopifyProduct2.id]).isFalse()
            assertThat(this[unmatchedShopifyProduct3.id]).isFalse()
        }
        assertThatAllPosProductsDeleted(
            externalIds = setOf(
                unmatchedShopifyProduct1.id.toString(),
                unmatchedShopifyProduct2.id.toString(),
                unmatchedShopifyProduct3.id.toString(),
            ),
            deleted = true,
        )

        shopifyProductAutoSyncTestHelper.assertThatAllExternalIdPreferencesAre(
            posLinkId = brandsPosTester.posLinkId!!,
            externalIds = setOf(
                unmatchedShopifyProduct1.id.toString(),
                unmatchedShopifyProduct2.id.toString(),
                unmatchedShopifyProduct3.id.toString(),
            ),
            posProductImportPreferenceState = PROCESSED,
            importToFaire = false,
        )
    }

    @Test
    fun `removeFaireSalesChannelsJobHandler job should keep preferences requested when Shopify denies access to the removal`() {
        val notToImportExternalIds = setOf(
            unmatchedShopifyProduct1.id.toString(),
            unmatchedShopifyProduct2.id.toString(),
            unmatchedShopifyProduct3.id.toString(),
        )
        shopifyProductAutoSyncTestHelper.markProductPreferencesAs(
            posLinkId = brandsPosTester.posLinkId!!,
            externalIds = notToImportExternalIds,
            importToFaire = false,
        )
        publicationsGraphQLClient.accessDeniedUpdatePublication = true

        val jobRun = removeFaireSalesChannelsForShopifyProductsJobHandler.handle(
            RemoveFaireSalesChannelsForShopifyProductsJob(
                posLinkToken = brandsPosTester.posLinkToken!!,
                faireBrandToken = brandToken,
                isScheduledSalesChannelRemoval = false,
            ),
        )

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        assertThatMetric(ShopifySalesChannelRemovalSkippedMetric)
            .withLabels(
                Labels.JOB withValue Job.REMOVE_SALES_CHANNEL_CHUNK,
                Labels.SKIP_REASON withValue SkipReason.ACCESS_DENIED,
            )
            .hasCountOf(1)
        assertPosProductsListingState(notToImportExternalIds, listed = true)
        assertThatAllPosProductsDeleted(notToImportExternalIds, deleted = false)
        shopifyProductAutoSyncTestHelper.assertThatAllExternalIdPreferencesAre(
            posLinkId = brandsPosTester.posLinkId!!,
            externalIds = notToImportExternalIds,
            posProductImportPreferenceState = PosProductImportPreferenceState.REQUESTED,
            importToFaire = false,
        )
    }

    @Test
    fun `removeFaireSalesChannelsJobHandler job should ignore the import preference when job is scheduled`() {
        shopifyProductAutoSyncTestHelper.markProductPreferencesAs(
            posLinkId = brandsPosTester.posLinkId!!,
            externalIds = setOf(
                unmatchedShopifyProduct1.id.toString(),
                unmatchedShopifyProduct2.id.toString(),
            ),
            importToFaire = false,
        )

        shopifyProductAutoSyncTestHelper.markProductPreferencesAs(
            posLinkId = brandsPosTester.posLinkId!!,
            externalIds = setOf(
                unmatchedShopifyProduct3.id.toString(),
                unmatchedShopifyProduct4.id.toString(),
            ),
            importToFaire = true,
        )

        val jobRun = removeFaireSalesChannelsForShopifyProductsJobHandler.handle(
            RemoveFaireSalesChannelsForShopifyProductsJob(
                posLinkToken = brandsPosTester.posLinkToken!!,
                faireBrandToken = brandToken,
                isScheduledSalesChannelRemoval = true,
            ),
        )

        assertThat(jobRun.state).isEqualTo(RunState.DONE)

        assertThatAllPosProductsDeleted(
            externalIds = setOf(
                unmatchedShopifyProduct1.id.toString(),
                unmatchedShopifyProduct2.id.toString(),
                unmatchedShopifyProduct3.id.toString(),
                unmatchedShopifyProduct4.id.toString(),
            ),
            deleted = true,
        )

        shopifyProductAutoSyncTestHelper.assertThatAllExternalIdPreferencesAre(
            posLinkId = brandsPosTester.posLinkId!!,
            externalIds = setOf(
                unmatchedShopifyProduct1.id.toString(),
                unmatchedShopifyProduct2.id.toString(),
            ),
            posProductImportPreferenceState = PROCESSED,
            importToFaire = false,
        )
        shopifyProductAutoSyncTestHelper.assertThatAllExternalIdPreferencesAre(
            posLinkId = brandsPosTester.posLinkId!!,
            externalIds = setOf(
                unmatchedShopifyProduct3.id.toString(),
                unmatchedShopifyProduct4.id.toString(),
            ),
            posProductImportPreferenceState = PROCESSED,
            importToFaire = true,
        )
    }

    @Test
    fun `removeFaireSalesChannelsJobHandler job should filter import preferences to only use those set by the user`() {
        // should be unlinked
        shopifyProductAutoSyncTestHelper.markProductPreferencesAs(
            posLinkId = brandsPosTester.posLinkId!!,
            externalIds = setOf(
                unmatchedShopifyProduct1.id.toString(),
            ),
            importToFaire = false,
            setByUser = true,
        )

        // Should not be unlinked
        shopifyProductAutoSyncTestHelper.markProductPreferencesAs(
            posLinkId = brandsPosTester.posLinkId!!,
            externalIds = setOf(
                unmatchedShopifyProduct2.id.toString(),
            ),
            importToFaire = true,
            setByUser = true,
        )

        // Should not be unlinked
        shopifyProductAutoSyncTestHelper.markProductPreferencesAs(
            posLinkId = brandsPosTester.posLinkId!!,
            externalIds = setOf(
                unmatchedShopifyProduct3.id.toString(),
                unmatchedShopifyProduct4.id.toString(),
            ),
            importToFaire = false,
            setByUser = false,
        )

        val jobRun = removeFaireSalesChannelsForShopifyProductsJobHandler.handle(
            RemoveFaireSalesChannelsForShopifyProductsJob(
                posLinkToken = brandsPosTester.posLinkToken!!,
                faireBrandToken = brandToken,
                isScheduledSalesChannelRemoval = false,
            ),
        )

        assertThat(jobRun.state).isEqualTo(RunState.DONE)

        assertThatAllPosProductsDeleted(
            externalIds = setOf(
                unmatchedShopifyProduct1.id.toString(),
            ),
            deleted = true,
        )
        assertThatAllPosProductsDeleted(
            externalIds = setOf(
                unmatchedShopifyProduct2.id.toString(),
                unmatchedShopifyProduct3.id.toString(),
                unmatchedShopifyProduct4.id.toString(),
            ),
            deleted = false,
        )

        shopifyProductAutoSyncTestHelper.assertThatAllExternalIdPreferencesAre(
            posLinkId = brandsPosTester.posLinkId!!,
            externalIds = setOf(
                unmatchedShopifyProduct1.id.toString(),
            ),
            posProductImportPreferenceState = PROCESSED,
            importToFaire = false,
            setByUser = true,
        )
        shopifyProductAutoSyncTestHelper.assertThatAllExternalIdPreferencesAre(
            posLinkId = brandsPosTester.posLinkId!!,
            externalIds = setOf(
                unmatchedShopifyProduct2.id.toString(),
            ),
            posProductImportPreferenceState = PROCESSED,
            importToFaire = true,
            setByUser = true,
        )
        shopifyProductAutoSyncTestHelper.assertThatAllExternalIdPreferencesAre(
            posLinkId = brandsPosTester.posLinkId!!,
            externalIds = setOf(
                unmatchedShopifyProduct3.id.toString(),
                unmatchedShopifyProduct4.id.toString(),
            ),
            posProductImportPreferenceState = PROCESSED,
            importToFaire = false,
            setByUser = false,
        )
    }

    @Test
    fun `delayed job should skip if the job already ran for this pos link`() {
        // first job run should import this product since the default UI value (i.e. no action) is to import
        shopifyProductAutoSyncTestHelper.markProductPreferencesAs(
            posLinkId = brandsPosTester.posLinkId!!,
            externalIds = setOf(
                unmatchedShopifyProduct1.id.toString(),
            ),
            importToFaire = false,
            setByUser = false,
        )

        // first job run should not import this since they must have specifically set it to not import
        shopifyProductAutoSyncTestHelper.markProductPreferencesAs(
            posLinkId = brandsPosTester.posLinkId!!,
            externalIds = setOf(
                unmatchedShopifyProduct2.id.toString(),
            ),
            importToFaire = false,
            setByUser = true,
        )

        // first job run should import this since they must have specifically set it to not import
        shopifyProductAutoSyncTestHelper.markProductPreferencesAs(
            posLinkId = brandsPosTester.posLinkId!!,
            externalIds = setOf(
                unmatchedShopifyProduct3.id.toString(),
                unmatchedShopifyProduct4.id.toString(),
            ),
            importToFaire = true,
            setByUser = true,
        )

        val firstJobRun = removeFaireSalesChannelsForShopifyProductsJobHandler.handle(
            RemoveFaireSalesChannelsForShopifyProductsJob(
                posLinkToken = brandsPosTester.posLinkToken!!,
                faireBrandToken = brandToken,
                isScheduledSalesChannelRemoval = false,
            ),
        )
        assertThat(firstJobRun.state).isEqualTo(RunState.DONE)

        assertThatAllPosProductsDeleted(
            externalIds = setOf(
                unmatchedShopifyProduct2.id.toString(),
            ),
            deleted = true,
        )
        assertThatAllPosProductsDeleted(
            externalIds = setOf(
                unmatchedShopifyProduct1.id.toString(),
                unmatchedShopifyProduct3.id.toString(),
                unmatchedShopifyProduct4.id.toString(),
            ),
            deleted = false,
        )

        shopifyProductAutoSyncTestHelper.assertThatAllExternalIdPreferencesAre(
            posLinkId = brandsPosTester.posLinkId!!,
            externalIds = setOf(
                unmatchedShopifyProduct1.id.toString(),
            ),
            posProductImportPreferenceState = PROCESSED,
            importToFaire = false,
            setByUser = false,
        )

        shopifyProductAutoSyncTestHelper.assertThatAllExternalIdPreferencesAre(
            posLinkId = brandsPosTester.posLinkId!!,
            externalIds = setOf(
                unmatchedShopifyProduct2.id.toString(),
            ),
            posProductImportPreferenceState = PROCESSED,
            importToFaire = false,
            setByUser = true,
        )

        shopifyProductAutoSyncTestHelper.assertThatAllExternalIdPreferencesAre(
            posLinkId = brandsPosTester.posLinkId!!,
            externalIds = setOf(
                unmatchedShopifyProduct3.id.toString(),
                unmatchedShopifyProduct4.id.toString(),
            ),
            posProductImportPreferenceState = PROCESSED,
            importToFaire = true,
        )

        // Run job again to mimic the delayed job that's published 24hrs after completing migration stage
        // IMPORT_PREFERENCE_SETUP_FINISHED
        // Since the job already ran for this brand, it should not find any products to remove and should SKIP
        val secondJobRun = removeFaireSalesChannelsForShopifyProductsJobHandler.handle(
            RemoveFaireSalesChannelsForShopifyProductsJob(
                posLinkToken = brandsPosTester.posLinkToken!!,
                faireBrandToken = brandToken,
                isScheduledSalesChannelRemoval = true,
            ),
        )

        with(secondJobRun) {
            assertThat(state).isEqualTo(RunState.DONE)
            assertThat(message).isEqualTo(
                "No shopify products to remove from Faire Sales Channel for [posLinkToken=${brandsPosTester.posLinkToken}]",
            )
        }

        assertThatAllPosProductsDeleted(
            externalIds = setOf(
                unmatchedShopifyProduct1.id.toString(),
                unmatchedShopifyProduct3.id.toString(),
                unmatchedShopifyProduct4.id.toString(),
            ),
            deleted = false,
        )

        shopifyProductAutoSyncTestHelper.assertThatAllExternalIdPreferencesAre(
            posLinkId = brandsPosTester.posLinkId!!,
            externalIds = setOf(
                unmatchedShopifyProduct1.id.toString(),
            ),
            posProductImportPreferenceState = PROCESSED,
            importToFaire = false,
            setByUser = false,
        )

        shopifyProductAutoSyncTestHelper.assertThatAllExternalIdPreferencesAre(
            posLinkId = brandsPosTester.posLinkId!!,
            externalIds = setOf(
                unmatchedShopifyProduct2.id.toString(),
            ),
            posProductImportPreferenceState = PROCESSED,
            importToFaire = false,
            setByUser = true,
        )

        shopifyProductAutoSyncTestHelper.assertThatAllExternalIdPreferencesAre(
            posLinkId = brandsPosTester.posLinkId!!,
            externalIds = setOf(
                unmatchedShopifyProduct3.id.toString(),
                unmatchedShopifyProduct4.id.toString(),
            ),
            posProductImportPreferenceState = PROCESSED,
            importToFaire = true,
        )
    }

    @Test
    fun `import preferences should be marked as PROCESSED when there are no products to remove`() {
        // products should be imported since the default UI value (i.e. no action) is to import
        shopifyProductAutoSyncTestHelper.markProductPreferencesAs(
            posLinkId = brandsPosTester.posLinkId!!,
            externalIds = setOf(
                unmatchedShopifyProduct1.id.toString(),
                unmatchedShopifyProduct2.id.toString(),
            ),
            importToFaire = false,
            setByUser = false,
        )

        shopifyProductAutoSyncTestHelper.markProductPreferencesAs(
            posLinkId = brandsPosTester.posLinkId!!,
            externalIds = setOf(
                unmatchedShopifyProduct3.id.toString(),
                unmatchedShopifyProduct4.id.toString(),
            ),
            importToFaire = true,
            setByUser = true,
        )

        val jobRun = removeFaireSalesChannelsForShopifyProductsJobHandler.handle(
            RemoveFaireSalesChannelsForShopifyProductsJob(
                posLinkToken = brandsPosTester.posLinkToken!!,
                faireBrandToken = brandToken,
                isScheduledSalesChannelRemoval = false,
            ),
        )
        with(jobRun) {
            assertThat(state).isEqualTo(RunState.DONE)
            assertThat(message).isEqualTo(
                "No shopify products to remove from Faire Sales Channel for [posLinkToken=${brandsPosTester.posLinkToken}]",
            )
        }

        assertThatAllPosProductsDeleted(
            externalIds = setOf(
                unmatchedShopifyProduct1.id.toString(),
                unmatchedShopifyProduct2.id.toString(),
                unmatchedShopifyProduct3.id.toString(),
                unmatchedShopifyProduct4.id.toString(),
            ),
            deleted = false,
        )

        shopifyProductAutoSyncTestHelper.assertThatAllExternalIdPreferencesAre(
            posLinkId = brandsPosTester.posLinkId!!,
            externalIds = setOf(
                unmatchedShopifyProduct1.id.toString(),
                unmatchedShopifyProduct2.id.toString(),
            ),
            posProductImportPreferenceState = PROCESSED,
            importToFaire = false,
            setByUser = false,
        )

        shopifyProductAutoSyncTestHelper.assertThatAllExternalIdPreferencesAre(
            posLinkId = brandsPosTester.posLinkId!!,
            externalIds = setOf(
                unmatchedShopifyProduct3.id.toString(),
                unmatchedShopifyProduct4.id.toString(),
            ),
            posProductImportPreferenceState = PROCESSED,
            importToFaire = true,
            setByUser = true,
        )
    }

    private fun assertThatAllPosProductsDeleted(externalIds: Set<String>, deleted: Boolean) {
        transactor.callPrimaryReadOnly { session ->
            val dbPosProducts = PosProductQueries.findByExternalIds(
                session = session,
                posLinkId = brandsPosTester.posLinkId!!,
                externalIds = externalIds,
            )

            for (dbPosProduct in dbPosProducts) {
                assertThat(dbPosProduct.deleted).isEqualTo(deleted)
            }
        }
    }

    private fun assertPosProductsListingState(externalIds: Set<String>, listed: Boolean) {
        val productListings = publicationsGraphQLClient.getProductListings(merchantId = PosTestDefaults.MERCHANT_ID)
        assertThat(externalIds).allSatisfy { externalId ->
            assertThat(productListings[externalId.toLong()]).isEqualTo(listed)
        }
    }

    private fun createFaireProduct(): Product {
        return productBuilderProvider.get()
            .setLifecycleState(UNPUBLISHED)
            .setUnitMultiplier(1L)
            .setImages(listOf())
            .addProductOption(
                productVariants = listOf(),
                brandCode = "ABC-123 ${SecureRandomString.random(6)}",
            ) { lifecycleState = UNPUBLISHED }
            .build(brandsPosTester.brandToken)
    }
}
