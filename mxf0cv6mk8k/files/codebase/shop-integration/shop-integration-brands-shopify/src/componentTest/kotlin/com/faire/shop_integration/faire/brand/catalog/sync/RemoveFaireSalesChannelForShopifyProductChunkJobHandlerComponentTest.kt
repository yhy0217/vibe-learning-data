package com.faire.shop_integration.faire.brand.catalog.sync

import com.faire.api.isInstanceOf
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.persistence.Transactor
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.faire.brand.catalog.sync.ShopifySalesChannelRemovalSkippedMetric.Job
import com.faire.shop_integration.faire.brand.catalog.sync.ShopifySalesChannelRemovalSkippedMetric.Labels
import com.faire.shop_integration.faire.brand.catalog.sync.ShopifySalesChannelRemovalSkippedMetric.SkipReason
import com.faire.shop_integration.syncpos.common.persistence.PosProductImportPreferenceState.PROCESSED
import com.faire.shop_integration.syncpos.common.persistence.PosProductImportPreferenceState.REQUESTED
import com.faire.shop_integration.syncpos.common.persistence.PosProductQueries
import com.faire.shop_integration.syncpos.shopify.client.GraphQLError
import com.faire.shop_integration.syncpos.shopify.client.ShopifyGid
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.PosTestDefaults
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakePublicationsGraphQLClient
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Module
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

private const val FAIRE_SALES_CHANNEL_PUBLICATION_ID = 123456789101L
private const val SHOPIFY_PRODUCT_ID_1 = 1L
private const val SHOPIFY_PRODUCT_ID_2 = 2L
private const val SHOPIFY_PRODUCT_ID_3 = 3L

@MiskTest(startService = false)
@ExtendWith(TestMetricsExtension::class)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class RemoveFaireSalesChannelForShopifyProductChunkJobHandlerComponentTest {
    @MiskTestModule
    val module: Module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var removeFaireSalesChannelForShopifyProductChunkJobHandler:
        RemoveFaireSalesChannelForShopifyProductChunkJobHandler

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var publicationsGraphQLClient: FakePublicationsGraphQLClient

    @Inject
    private lateinit var shopifyProductAutoSyncTestHelper: ShopifyProductAutoSyncTestHelper

    @Inject
    private lateinit var databaseResetter: TestDatabaseResetter

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var externalId1: String
    private lateinit var externalId2: String

    @BeforeEach
    fun setup() {
        databaseResetter.resetDatabase()
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()

        val shopifyClient = brandsPosTester.getShopifyClient()
        externalId1 = shopifyClient
            .addProduct(TestShopifyProducts.buildValidShopifyProduct(productId = SHOPIFY_PRODUCT_ID_1, numberOfVariants = 1))
            .id
            .toString()
        externalId2 = shopifyClient
            .addProduct(TestShopifyProducts.buildValidShopifyProduct(productId = SHOPIFY_PRODUCT_ID_2, numberOfVariants = 2))
            .id
            .toString()

        brandsPosTester.runShopifyProductPullTasks()
    }

    @Test
    fun `access denied on the delete path skips the job and records a pending do not import preference`() {
        publicationsGraphQLClient.accessDeniedUpdatePublication = true
        shopifyProductAutoSyncTestHelper.assertThatThereAreNoImportPreferenceSetForPosProducts(
            posLinkId = brandsPosTester.posLinkId!!,
            externalIds = setOf(externalId1),
        )

        val jobRun = runChunkJob(setOf(externalId1), isScheduledSalesChannelRemoval = false)

        with(jobRun) {
            assertThat(state).isEqualTo(RunState.SKIPPED)
            assertThat(message).isEqualTo(
                "Access denied removing Faire Sales Channel for [$externalId1], recorded as pending " +
                    "[posLinkToken=${brandsPosTester.posLinkToken}]: Access denied for publicationUpdate field. " +
                    "Required access: `write_publications` access scope.",
            )
        }
        shopifyProductAutoSyncTestHelper.assertThatAllExternalIdPreferencesAre(
            posLinkId = brandsPosTester.posLinkId!!,
            externalIds = setOf(externalId1),
            posProductImportPreferenceState = REQUESTED,
            importToFaire = false,
            setByUser = true,
        )
        assertListingState(setOf(externalId1), listed = true)
        assertPosProductsDeleted(setOf(externalId1), deleted = false)
        assertThatMetric(ShopifySalesChannelRemovalSkippedMetric)
            .withLabels(
                Labels.JOB withValue Job.REMOVE_SALES_CHANNEL_CHUNK,
                Labels.SKIP_REASON withValue SkipReason.ACCESS_DENIED,
            )
            .hasCountOf(1)
    }

    @Test
    fun `access denied reports a shopify product without a pos product as not recorded`() {
        publicationsGraphQLClient.accessDeniedUpdatePublication = true
        val externalIdWithoutPosProduct = brandsPosTester.getShopifyClient()
            .addProduct(TestShopifyProducts.buildValidShopifyProduct(productId = SHOPIFY_PRODUCT_ID_3, numberOfVariants = 1))
            .id
            .toString()

        val jobRun = runChunkJob(
            externalIds = setOf(externalId1, externalIdWithoutPosProduct),
            isScheduledSalesChannelRemoval = false,
        )

        with(jobRun) {
            assertThat(state).isEqualTo(RunState.SKIPPED)
            assertThat(message).isEqualTo(
                "Access denied removing Faire Sales Channel for [$externalId1, $externalIdWithoutPosProduct], " +
                    "recorded as pending except [$externalIdWithoutPosProduct] (no pos product) " +
                    "[posLinkToken=${brandsPosTester.posLinkToken}]: Access denied for publicationUpdate field. " +
                    "Required access: `write_publications` access scope.",
            )
        }
        shopifyProductAutoSyncTestHelper.assertThatAllExternalIdPreferencesAre(
            posLinkId = brandsPosTester.posLinkId!!,
            externalIds = setOf(externalId1),
            posProductImportPreferenceState = REQUESTED,
            importToFaire = false,
            setByUser = true,
        )
    }

    @Test
    fun `access denied leaves already requested preferences unchanged`() {
        publicationsGraphQLClient.accessDeniedUpdatePublication = true
        shopifyProductAutoSyncTestHelper.markProductPreferencesAs(
            posLinkId = brandsPosTester.posLinkId!!,
            externalIds = setOf(externalId1),
            importToFaire = false,
            setByUser = true,
        )
        shopifyProductAutoSyncTestHelper.markProductPreferencesAs(
            posLinkId = brandsPosTester.posLinkId!!,
            externalIds = setOf(externalId2),
            importToFaire = true,
            setByUser = true,
        )

        val jobRun = runChunkJob(setOf(externalId1, externalId2), isScheduledSalesChannelRemoval = true)

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        shopifyProductAutoSyncTestHelper.assertThatAllExternalIdPreferencesAre(
            posLinkId = brandsPosTester.posLinkId!!,
            externalIds = setOf(externalId1),
            posProductImportPreferenceState = REQUESTED,
            importToFaire = false,
            setByUser = true,
        )
        shopifyProductAutoSyncTestHelper.assertThatAllExternalIdPreferencesAre(
            posLinkId = brandsPosTester.posLinkId!!,
            externalIds = setOf(externalId2),
            posProductImportPreferenceState = REQUESTED,
            importToFaire = true,
            setByUser = true,
        )
        assertListingState(setOf(externalId1, externalId2), listed = true)
    }

    @Test
    fun `access denied moves a processed preference back to a requested do not import preference`() {
        publicationsGraphQLClient.accessDeniedUpdatePublication = true
        shopifyProductAutoSyncTestHelper.markProductPreferencesAs(
            posLinkId = brandsPosTester.posLinkId!!,
            externalIds = setOf(externalId1),
            importToFaire = true,
            setByUser = false,
            preferenceState = PROCESSED,
        )

        val jobRun = runChunkJob(setOf(externalId1), isScheduledSalesChannelRemoval = false)

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        shopifyProductAutoSyncTestHelper.assertThatAllExternalIdPreferencesAre(
            posLinkId = brandsPosTester.posLinkId!!,
            externalIds = setOf(externalId1),
            posProductImportPreferenceState = REQUESTED,
            importToFaire = false,
            setByUser = true,
        )
    }

    @Test
    fun `a graphql error other than access denied is thrown and no preference is written`() {
        publicationsGraphQLClient.failUpdatePublication = true

        assertThatThrownBy {
            runChunkJob(setOf(externalId1), isScheduledSalesChannelRemoval = false)
        }.isInstanceOf<GraphQLError>()

        assertThat(
            TestErrorAppender.takeLastMessageContaining("Uncaught exception: GraphQLError messages=Update Publication"),
        ).isNotNull()
        shopifyProductAutoSyncTestHelper.assertThatThereAreNoImportPreferenceSetForPosProducts(
            posLinkId = brandsPosTester.posLinkId!!,
            externalIds = setOf(externalId1),
        )
        assertThatMetric(ShopifySalesChannelRemovalSkippedMetric).withAnyLabels().recordedNoMetrics()
    }

    @Test
    fun `a shopify user error aborts the job with the user error in the message`() {
        publicationsGraphQLClient.errorUpdatePublicationResponse = true

        val jobRun = runChunkJob(setOf(externalId1), isScheduledSalesChannelRemoval = false)

        with(jobRun) {
            assertThat(state).isEqualTo(RunState.ABORTED)
            assertThat(message).isEqualTo(
                "Failed to remove Faire Sales Channel for [$externalId1] " +
                    "[posLinkToken=${brandsPosTester.posLinkToken}]: INVALID: Invalid Input",
            )
        }
    }

    @Test
    fun `a successful removal unlists the products, processes their preferences and deletes the pos products`() {
        shopifyProductAutoSyncTestHelper.markProductPreferencesAs(
            posLinkId = brandsPosTester.posLinkId!!,
            externalIds = setOf(externalId1, externalId2),
            importToFaire = false,
            setByUser = true,
        )

        val jobRun = runChunkJob(setOf(externalId1, externalId2), isScheduledSalesChannelRemoval = false)

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        assertListingState(setOf(externalId1, externalId2), listed = false)
        shopifyProductAutoSyncTestHelper.assertThatAllExternalIdPreferencesAre(
            posLinkId = brandsPosTester.posLinkId!!,
            externalIds = setOf(externalId1, externalId2),
            posProductImportPreferenceState = PROCESSED,
            importToFaire = false,
            setByUser = true,
        )
        assertPosProductsDeleted(setOf(externalId1, externalId2), deleted = true)
        assertThatMetric(ShopifySalesChannelRemovalSkippedMetric).withAnyLabels().recordedNoMetrics()
    }

    private fun runChunkJob(
        externalIds: Set<String>,
        isScheduledSalesChannelRemoval: Boolean,
    ) = removeFaireSalesChannelForShopifyProductChunkJobHandler.handle(
        RemoveFaireSalesChannelForShopifyProductChunkJob(
            posLinkToken = brandsPosTester.posLinkToken!!,
            posProductExternalIds = externalIds,
            salesChannelPublicationId = ShopifyGid.toGidString(
                ShopifyGid.Type.PUBLICATION,
                FAIRE_SALES_CHANNEL_PUBLICATION_ID,
            ),
            isScheduledSalesChannelRemoval = isScheduledSalesChannelRemoval,
        ),
    )

    private fun assertListingState(externalIds: Set<String>, listed: Boolean) {
        val productListings = publicationsGraphQLClient.getProductListings(merchantId = PosTestDefaults.MERCHANT_ID)
        assertThat(externalIds).allSatisfy { externalId ->
            assertThat(productListings[externalId.toLong()]).isEqualTo(listed)
        }
    }

    private fun assertPosProductsDeleted(externalIds: Set<String>, deleted: Boolean) {
        transactor.callPrimaryReadOnly { session ->
            val dbPosProducts = PosProductQueries.findByExternalIds(
                session = session,
                posLinkId = brandsPosTester.posLinkId!!,
                externalIds = externalIds,
            )

            assertThat(dbPosProducts).hasSize(externalIds.size).allSatisfy { dbPosProduct ->
                assertThat(dbPosProduct.deleted).isEqualTo(deleted)
            }
        }
    }
}
