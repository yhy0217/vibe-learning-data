package com.faire.shop_integration.backfill

import app.cash.backfila.embedded.Backfila
import app.cash.backfila.embedded.createDryRun
import app.cash.backfila.embedded.createWetRun
import com.faire.catalogs.products.deleteProduct
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState.DRAFT
import com.faire.shop_integration.BrandCatalogImport.ProductSelectionType.ALL_PRODUCTS
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.faire.brand.FaireBrandProductQueries
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.faire.brand.catalog.sync.CreateFaireBrandProductJob
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.faire.brand.sync.variant_import.BrandPosProductOptionImportMetadataQueries
import com.faire.shop_integration.faire.brand.sync.variant_import.DbBrandPosProductOptionImportMetadata
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.PosProductQueries
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.integration.ShopifyIntegrationTester
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_DATA_REPLICATION)
internal class ResurrectOrphanedShopifyProductsBackfillTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var shopifyIntegrationTester: ShopifyIntegrationTester

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()

        // Auto-creation would otherwise publish CreateFaireBrandProductJobs during runPullTasks/createBrandCatalogImport,
        // making the job-count assertions in this test wrong (see CrossMatchRemediationBackfillTest for the same disable).
        settingsMutator.writeSingleValue(
            ShopIntegrationSetting.ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801,
            false,
        )
    }

    @Test
    fun `resurrects orphaned product with a DELETED_FROM_FAIRE match by resetting the paused flag and publishing a create job`() {
        val posProductId = createMatchedProduct()
        val faireToken = getSingleFaireProductToken()
        val posOptionId = getMatchedPosOptionId(faireToken)
        markImportMetadataAsPaused(posOptionId)
        softDeleteFaireProductReplica(faireToken, recomputeMatches = true)

        assertThat(getMatchStatus(faireToken)).isEqualTo(MatchStatus.DELETED_FROM_FAIRE)

        runBackfill()

        assertThat(getImportMetadataPaused(posOptionId)).isFalse()
        val publishedJobs = jobPublisher.takePublishedJobs<CreateFaireBrandProductJob>()
        assertThat(publishedJobs).hasSize(1)
        assertThat(publishedJobs.single().posProductId).isEqualTo(posProductId)
        assertThat(publishedJobs.single().brandLinkToken).isEqualTo(brandsPosTester.brandLinkToken)
    }

    @Test
    fun `skips a healthy product and publishes no job`() {
        createMatchedProduct()
        val faireToken = getSingleFaireProductToken()
        val posOptionId = getMatchedPosOptionId(faireToken)
        markImportMetadataAsPaused(posOptionId)

        runBackfill()

        assertThat(getMatchStatus(faireToken)).isEqualTo(MatchStatus.MATCHED)
        assertThat(getImportMetadataPaused(posOptionId)).isTrue()
        assertThat(jobPublisher.takePublishedJobs<CreateFaireBrandProductJob>()).isEmpty()
    }

    @Test
    fun `dry run makes no writes and publishes no job`() {
        createMatchedProduct()
        val faireToken = getSingleFaireProductToken()
        val posOptionId = getMatchedPosOptionId(faireToken)
        markImportMetadataAsPaused(posOptionId)
        softDeleteFaireProductReplica(faireToken, recomputeMatches = false)

        jobPublisher.clearJobs<CreateFaireBrandProductJob>()
        backfila.createDryRun<ResurrectOrphanedShopifyProductsBackfill>(
            parameters = ResurrectOrphanedShopifyProductsBackfill.Params(
                brandLinkToken = brandsPosTester.brandLinkToken!!.id,
            ),
        ).execute()

        assertThat(getMatchStatus(faireToken)).isEqualTo(MatchStatus.DELETED_FROM_FAIRE)
        assertThat(getImportMetadataPaused(posOptionId)).isTrue()
        assertThat(jobPublisher.takePublishedJobs<CreateFaireBrandProductJob>()).isEmpty()
    }

    @Test
    fun `skips a never-matched product and publishes no job`() {
        createUnmatchedProduct()

        runBackfill()

        assertThat(jobPublisher.takePublishedJobs<CreateFaireBrandProductJob>()).isEmpty()
    }

    private fun runBackfill() {
        jobPublisher.clearJobs<CreateFaireBrandProductJob>()
        backfila.createWetRun<ResurrectOrphanedShopifyProductsBackfill>(
            parameters = ResurrectOrphanedShopifyProductsBackfill.Params(
                brandLinkToken = brandsPosTester.brandLinkToken!!.id,
            ),
        ).execute()
    }

    private fun createMatchedProduct(productId: Long = 1): Id<DbPosProduct> {
        shopifyClient.addProduct(TestShopifyProducts.buildValidShopifyProduct(productId = productId))
        shopifyIntegrationTester.runPullTasks()
        brandsPosTester.createBrandCatalogImport(
            TestShopifyProducts.makeBrandCatalogImport(productSelectionType = ALL_PRODUCTS, productCreationLifecycleState = DRAFT),
        )
        return transactor.callPrimaryReadOnly { session ->
            PosProductQueries.singleByExternalId(session, brandsPosTester.posLinkId!!, productId.toString()).id
        }
    }

    private fun createUnmatchedProduct(productId: Long = 2): Id<DbPosProduct> {
        shopifyClient.addProduct(TestShopifyProducts.buildValidShopifyProduct(productId = productId))
        shopifyIntegrationTester.runPullTasks()
        return transactor.callPrimaryReadOnly { session ->
            PosProductQueries.singleByExternalId(session, brandsPosTester.posLinkId!!, productId.toString()).id
        }
    }

    private fun getSingleFaireProductToken(): Token<PRODUCT> {
        return brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).single().token!!.toToken()
    }

    private fun getMatchedPosOptionId(faireProductToken: Token<PRODUCT>): Id<DbPosProductOption> {
        return transactor.callPrimaryReadOnly { session ->
            BrandProductOptionMatchQueries.findByBrandLinkId(session, brandsPosTester.getBrandLinkId())
                .first { it.faire_product_option.productToken == faireProductToken }
                .pos_product_option!!.id
        }
    }

    private fun markImportMetadataAsPaused(posProductOptionId: Id<DbPosProductOption>) {
        transactor.callPrimary { session ->
            val brandLinkId = brandsPosTester.getBrandLinkId()
            val existing = BrandPosProductOptionImportMetadataQueries.getImportMetadataForPosProductOptionIds(
                session = session,
                brandLinkId = brandLinkId,
                posProductOptionIds = listOf(posProductOptionId),
            )[posProductOptionId]
            if (existing != null) {
                existing.wasMatchedAfterLastMadeAvailable = true
                session.update(existing)
            } else {
                session.save(
                    DbBrandPosProductOptionImportMetadata().apply {
                        brandLink = session.load(brandLinkId)
                        posProductOption = session.load(posProductOptionId)
                        wasMatchedAfterLastMadeAvailable = true
                    },
                )
            }
        }
    }

    private fun getImportMetadataPaused(posProductOptionId: Id<DbPosProductOption>): Boolean {
        return transactor.callReplicaReadOnly { session ->
            BrandPosProductOptionImportMetadataQueries.getImportMetadataForPosProductOptionIds(
                session = session,
                brandLinkId = brandsPosTester.getBrandLinkId(),
                posProductOptionIds = listOf(posProductOptionId),
            ).getValue(posProductOptionId).wasMatchedAfterLastMadeAvailable
        }
    }

    private fun softDeleteFaireProductReplica(faireProductToken: Token<PRODUCT>, recomputeMatches: Boolean) {
        serviceEventFixture.deleteProduct(
            brandToken = brandsPosTester.brandToken,
            productToken = faireProductToken,
        )
        transactor.callPrimary { session ->
            val dbFaireProduct = FaireBrandProductQueries.findByToken(session, faireProductToken)
            dbFaireProduct.options.forEach { option ->
                option.lifecycle_state2 = SOFT_DELETED
                session.update(option)
            }
            dbFaireProduct.lifecycle_state2 = SOFT_DELETED
            session.update(dbFaireProduct)
            if (recomputeMatches) {
                BrandProductOptionMatchQueries.findByBrandLinkId(session, brandsPosTester.getBrandLinkId())
                    .filter { it.faire_product_option.productToken == faireProductToken }
                    .forEach { match ->
                        match.recomputeMatchStatus()
                        session.update(match)
                    }
            }
        }
    }

    private fun getMatchStatus(faireProductToken: Token<PRODUCT>): MatchStatus {
        return transactor.callReplicaReadOnly { session ->
            BrandProductOptionMatchQueries.findByBrandLinkId(session, brandsPosTester.getBrandLinkId())
                .first { it.faire_product_option.productToken == faireProductToken }
                .match_status
        }
    }
}
