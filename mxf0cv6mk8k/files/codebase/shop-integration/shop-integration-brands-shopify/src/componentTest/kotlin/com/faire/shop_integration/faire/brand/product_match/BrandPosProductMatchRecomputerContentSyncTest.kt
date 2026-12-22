package com.faire.shop_integration.faire.brand.product_match

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.persistence.load
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.faire.brand.sync.content_sync.FaireProductContentChangedJob
import com.faire.shop_integration.faire.brand.sync.content_sync.FaireProductImagesChangedJob
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductTable
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyWebhookService
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val SHOPIFY_PRODUCT_ID = 123L

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_CONTENT_SYNC)
internal class BrandPosProductMatchRecomputerContentSyncTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var shopifyWebhookService: FakeShopifyWebhookService

    @Inject
    private lateinit var brandPosProductMatchRecomputer: BrandPosProductMatchRecomputer

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var databaseResetter: TestDatabaseResetter

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var posProductId: Id<DbPosProduct>

    @BeforeEach
    fun setup() {
        databaseResetter.resetDatabase()
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandsPosTester.enableContentSyncFields(pushImages = true, pushSku = true, pushUpc = true)

        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.createProduct(
                TestShopifyProducts.buildValidShopifyProduct(
                    productId = SHOPIFY_PRODUCT_ID,
                    numberOfVariants = 1,
                ),
            )
        }

        posProductId = transactor.callPrimaryReadOnly { session ->
            session.createYawnProjectedCriteria(DbPosProductTable) { posProduct ->
                addEq(posProduct.pos_link, brandsPosTester.posLinkId!!)
                project(posProduct.id)
            }.uniqueResult()!!
        }
        assertThat(matchStatuses()).containsOnly(MatchStatus.MATCHED)
    }

    @Test
    fun `rematching a re-published Shopify product pushes all content and images to Faire`() {
        setPosProductDeleted(deleted = true)
        recompute()
        assertThat(matchStatuses()).containsOnly(MatchStatus.UNMATCHED)

        clearContentSyncJobs()

        setPosProductDeleted(deleted = false)
        recompute()

        assertThat(matchStatuses()).containsOnly(MatchStatus.MATCHED)
        assertThat(
            jobPublisher.publishedJobs<FaireProductContentChangedJob>()
                .filter { it.posProductId == posProductId && it.pushAllContent },
        ).hasSize(1)
        assertThat(
            jobPublisher.publishedJobs<FaireProductImagesChangedJob>()
                .filter { it.posProductId == posProductId && it.pushAllImages },
        ).hasSize(1)
    }

    @Test
    fun `rematching does not push content or images when content sync is disabled`() {
        brandsPosTester.disableContentSync()
        setPosProductDeleted(deleted = true)
        recompute()

        clearContentSyncJobs()

        setPosProductDeleted(deleted = false)
        recompute()

        assertThat(matchStatuses()).containsOnly(MatchStatus.MATCHED)
        assertThat(jobPublisher.publishedJobs<FaireProductContentChangedJob>()).isEmpty()
        assertThat(jobPublisher.publishedJobs<FaireProductImagesChangedJob>()).isEmpty()
    }

    private fun clearContentSyncJobs() {
        jobPublisher.clearJobs<FaireProductContentChangedJob>()
        jobPublisher.clearJobs<FaireProductImagesChangedJob>()
    }

    private fun recompute() {
        brandPosProductMatchRecomputer.recomputeMatchStatusesForPosProduct(
            posLinkToken = brandsPosTester.posLinkToken!!,
            posProductId = posProductId,
        )
    }

    private fun setPosProductDeleted(deleted: Boolean) {
        transactor.callPrimary { session ->
            val dbPosProduct = session.load(posProductId)
            dbPosProduct.deleted = deleted
            dbPosProduct.options.forEach { dbPosProductOption ->
                if (deleted) dbPosProductOption.delete() else dbPosProductOption.undelete(clock)
            }
        }
    }

    private fun matchStatuses(): List<MatchStatus> {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnProjectedCriteria(DbBrandProductOptionMatchTable) { matches ->
                val posProductOptions = join(matches.pos_product_option)
                addEq(posProductOptions.product, posProductId)
                project(matches.match_status)
            }.list()
        }
    }
}
