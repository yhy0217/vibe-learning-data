package com.faire.shop_integration.faire.brand.catalog

import com.faire.common.TokenType.FAIRE_SYNC_CATALOG_IMPORT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.shop_integration.BrandCatalogImport
import com.faire.shop_integration.BrandCatalogImport.BrandCatalogImportState.CANCELLED
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState.DRAFT
import com.faire.shop_integration.BrandCatalogImport.ProductSelectionType.PRODUCT_TAGS
import com.faire.shop_integration.CancelBrandCatalogImportRequest
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.isBadRequestContaining
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class CancelBrandCatalogImportActionTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandCatalogImportTestHelper: BrandCatalogImportTestHelper

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
    }

    @Test
    fun `throws error on empty token`() {
        assertThatThrownBy {
            brandsPosTester.directlyCallCancelBrandCatalogImportAction(CancelBrandCatalogImportRequest())
        }.isBadRequestContaining("token must be specified")
    }

    @Test
    fun `cancels pending import`() {
        // turn off job running so we can cancel the job before it runs
        jobPublisher.runJobs(false)
        val brandLinkId = brandsPosTester.getBrandLinkId()

        val creationTime = clock.currentDateTime()
        val createdImport = brandsPosTester.createBrandCatalogImport(
            TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = PRODUCT_TAGS,
                productCreationLifecycleState = DRAFT,
                productTags = listOf("haha", "hihi"),
            ),
        )
        val importToken = createdImport.token!!.toToken<FAIRE_SYNC_CATALOG_IMPORT>()

        clock.advance(1, TimeUnit.MINUTES)
        val cancellationTime = clock.currentDateTime()
        val cancelledImport = brandsPosTester.cancelBrandCatalogImport(createdImport.token!!.toToken())

        clock.advance(1, TimeUnit.MINUTES)

        with(cancelledImport) {
            assertThat(state).isEqualTo(CANCELLED)
        }

        // assert timestamps before trying to run the job
        transactor.callPrimary { session ->
            val dbBrandCatalogImport = BrandCatalogImportQueries.findByToken(session, brandLinkId, importToken)

            with(dbBrandCatalogImport) {
                assertThat(createdAt).isEqualTo(creationTime)
                assertThat(updatedAt).isEqualTo(cancellationTime)
            }
        }

        // run the job
        assertThat(jobPublisher.publishedJobsCount<BrandCatalogImportJob>()).isEqualTo(1)
        assertThat(jobPublisher.processJobsOfType<BrandCatalogImportJob>()).isEqualTo(1)

        // assert updated_at didn't change after running the job
        transactor.callPrimary { session ->
            val dbBrandCatalogImport = BrandCatalogImportQueries.findByToken(session, brandLinkId, importToken)

            with(dbBrandCatalogImport) {
                assertThat(createdAt).isEqualTo(creationTime)
                assertThat(updatedAt).isEqualTo(cancellationTime)
            }
        }
    }

    @Test
    fun `throws error on invalid state transition`() {
        val createdImport = brandsPosTester.createBrandCatalogImport(
            TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = PRODUCT_TAGS,
                productCreationLifecycleState = DRAFT,
                productTags = listOf("haha", "hihi"),
            ),
        )

        brandCatalogImportTestHelper.advanceBrandCatalogImportTo(
            token = createdImport.token!!.toToken(),
            newState = BrandCatalogImport.BrandCatalogImportState.SUCCEEDED,
            brandLinkId = brandsPosTester.getBrandLinkId(),
        )

        assertThatThrownBy {
            brandsPosTester.cancelBrandCatalogImport(createdImport.token!!.toToken())
        }.isBadRequestContaining("Can not cancel import in state SUCCEEDED")
    }
}
