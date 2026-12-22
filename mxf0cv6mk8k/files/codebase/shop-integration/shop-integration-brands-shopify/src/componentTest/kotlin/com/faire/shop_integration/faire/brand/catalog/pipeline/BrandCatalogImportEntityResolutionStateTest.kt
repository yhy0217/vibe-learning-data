package com.faire.shop_integration.faire.brand.catalog.pipeline

import com.faire.api.isBadRequest
import com.faire.common.Token
import com.faire.common.TokenType.FAIRE_SYNC_CATALOG_IMPORT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.shop_integration.BrandCatalogImport.BrandCatalogImportState
import com.faire.shop_integration.faire.brand.catalog.ExpireBrandCatalogImportJob
import com.faire.shop_integration.faire.brand.catalog.ExpireBrandCatalogImportJobHandler
import com.faire.shop_integration.faire.brand.catalog.ExpireBrandCatalogImportTask
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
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

private const val DAYS_PAST_EXPIRY = 8L

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class BrandCatalogImportEntityResolutionStateTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var databaseResetter: TestDatabaseResetter

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var expireTask: ExpireBrandCatalogImportTask

    @Inject
    private lateinit var expireJobHandler: ExpireBrandCatalogImportJobHandler

    @Inject
    private lateinit var testHelper: BrandShopifyCatalogImportTestHelper

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var importToken: Token<FAIRE_SYNC_CATALOG_IMPORT>

    @BeforeEach
    fun setUp() {
        databaseResetter.resetDatabase()
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().buildBrandTester()
        jobPublisher.runJobs(false)
        importToken = testHelper.createImport(brandsPosTester)
        testHelper.updateImport(brandsPosTester, importToken) {
            markStarted()
            markPullingFromShopify()
            markPulledFromShopify()
            markEntityResolution()
        }
    }

    @Test
    fun `an import in entity resolution blocks a second import`() {
        assertThatThrownBy { testHelper.createImport(brandsPosTester) }
            .isBadRequest("Can not create import. 1 imports are pending.")
    }

    @Test
    fun `an import in entity resolution expires`() {
        clock.advance(DAYS_PAST_EXPIRY, TimeUnit.DAYS)

        expireTask.doWork()
        jobPublisher.publishedJobs<ExpireBrandCatalogImportJob>().forEach { expireJobHandler.handle(it) }

        assertThat(testHelper.readImport(brandsPosTester, importToken) { state }).isEqualTo(BrandCatalogImportState.EXPIRED)
    }

    @Test
    fun `an import in entity resolution can be cancelled`() {
        brandsPosTester.cancelBrandCatalogImport(importToken)

        assertThat(testHelper.readImport(brandsPosTester, importToken) { state }).isEqualTo(BrandCatalogImportState.CANCELLED)
    }
}
