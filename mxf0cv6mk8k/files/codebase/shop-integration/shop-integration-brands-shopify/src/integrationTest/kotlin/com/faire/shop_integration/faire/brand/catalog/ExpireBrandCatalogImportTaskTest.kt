package com.faire.shop_integration.faire.brand.catalog

import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.shop_integration.BrandCatalogImport.BrandCatalogImportState.CREATED
import com.faire.shop_integration.BrandCatalogImport.BrandCatalogImportState.EXPIRED
import com.faire.shop_integration.BrandCatalogImport.BrandCatalogImportState.RETRY
import com.faire.shop_integration.BrandCatalogImport.BrandCatalogImportState.SUCCEEDED
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState.DRAFT
import com.faire.shop_integration.BrandCatalogImport.ProductSelectionType.PRODUCT_TAGS
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.faire.brand.catalog.ExpireBrandCatalogImportTask.Companion.BRAND_CATALOG_IMPORT_EXPIRE_THRESHOLD
import com.faire.tasks.TestTaskRunner
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class ExpireBrandCatalogImportTaskTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var brandsPosTester1: BrandsPosTester
    private lateinit var brandsPosTester2: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester1 = shopifySalesChannelBrandLinkTesterBuilder.get().shopifyStoreId("store-1").completeIntegrationOnboarding().buildBrandTester()
        brandsPosTester2 = shopifySalesChannelBrandLinkTesterBuilder.get().shopifyStoreId("store-2").completeIntegrationOnboarding().buildBrandTester()
    }

    @Test
    fun `expire imports which are created before the threshold`() {
        jobPublisher.runJobs(false)
        val import1 = brandsPosTester1.createBrandCatalogImport(
            TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = PRODUCT_TAGS,
                productCreationLifecycleState = DRAFT,
                productTags = listOf("haha", "hihi"),
            ),
        )
        clock.advance(BRAND_CATALOG_IMPORT_EXPIRE_THRESHOLD.standardDays, TimeUnit.DAYS)
        val import2 = brandsPosTester2.createBrandCatalogImport(
            TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = PRODUCT_TAGS,
                productCreationLifecycleState = DRAFT,
                productTags = listOf("haha", "hihi"),
            ),
        )

        jobPublisher.runJobs(true)
        taskRunner.runTask<ExpireBrandCatalogImportTask>()
        // Expired imports are not returned to the user
        assertThat(brandsPosTester1.getBrandCatalogImports()).isEmpty()
        transactor.callReplicaReadOnly { session ->
            val dbImport1 = BrandCatalogImportQueries.findByToken(
                session = session,
                brandLinkId = brandsPosTester1.getBrandLinkId(),
                token = import1.token!!.toToken(),
            )
            assertThat(dbImport1.state).isEqualTo(EXPIRED)
        }
        with(brandsPosTester2.getBrandCatalogImports().single { it.token == import2.token }) {
            assertThat(state).isEqualTo(CREATED)
        }

        clock.advance(BRAND_CATALOG_IMPORT_EXPIRE_THRESHOLD.standardDays, TimeUnit.DAYS)
        taskRunner.runTask<ExpireBrandCatalogImportTask>()
        // Expired imports are not returned to the user
        assertThat(brandsPosTester2.getBrandCatalogImports()).isEmpty()
        transactor.callReplicaReadOnly { session ->
            val dbImport2 = BrandCatalogImportQueries.findByToken(
                session = session,
                brandLinkId = brandsPosTester2.getBrandLinkId(),
                token = import2.token!!.toToken(),
            )
            assertThat(dbImport2.state).isEqualTo(EXPIRED)
        }
    }

    @Test
    fun `expire imports which are stuck in retry state`() {
        jobPublisher.runJobs(false)
        val createdImport = brandsPosTester1.createBrandCatalogImport(
            TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = PRODUCT_TAGS,
                productCreationLifecycleState = DRAFT,
                productTags = listOf("haha", "hihi"),
            ),
        )

        // Cancel import to be able to retry it
        brandsPosTester1.cancelBrandCatalogImport(createdImport.token!!.toToken())
        val retryImport = brandsPosTester1.retryBrandCatalogImport(createdImport.token!!.toToken())
        assertThat(retryImport.state).isEqualTo(RETRY)

        clock.advance(BRAND_CATALOG_IMPORT_EXPIRE_THRESHOLD.standardDays, TimeUnit.DAYS)

        jobPublisher.runJobs(true)
        taskRunner.runTask<ExpireBrandCatalogImportTask>()
        // Expired imports are not returned to the user
        assertThat(brandsPosTester1.getBrandCatalogImports()).isEmpty()
        transactor.callReplicaReadOnly { session ->
            val dbImport = BrandCatalogImportQueries.findByToken(
                session = session,
                brandLinkId = brandsPosTester1.getBrandLinkId(),
                token = createdImport.token!!.toToken(),
            )
            assertThat(dbImport.state).isEqualTo(EXPIRED)
        }
    }

    @Test
    fun `won't expire imports in final states`() {
        val import1 = brandsPosTester1.createBrandCatalogImport(
            TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = PRODUCT_TAGS,
                productCreationLifecycleState = DRAFT,
                productTags = listOf("haha", "hihi"),
            ),
        )
        with(brandsPosTester1.getBrandCatalogImports().single { it.token == import1.token }) {
            assertThat(state).isEqualTo(SUCCEEDED)
        }

        clock.advance(BRAND_CATALOG_IMPORT_EXPIRE_THRESHOLD.standardDays, TimeUnit.DAYS)
        taskRunner.runTask<ExpireBrandCatalogImportTask>()
        with(brandsPosTester1.getBrandCatalogImports().single { it.token == import1.token }) {
            assertThat(state).isEqualTo(SUCCEEDED)
        }
    }
}
