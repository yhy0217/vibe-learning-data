package com.faire.shop_integration.faire.brand.catalog.pipeline

import com.faire.common.Token
import com.faire.common.TokenType.FAIRE_SYNC_CATALOG_IMPORT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.test.shop_integration.TestBrandsShopifyModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val SHOPIFY_PRODUCT_ID = "8000000001"
private const val FAILURE_MESSAGE = "All retries failed"

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class BrandShopifyCatalogImportProgressPersistenceTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var databaseResetter: TestDatabaseResetter

    @Inject
    private lateinit var testHelper: BrandShopifyCatalogImportTestHelper

    private val completedAt = DateTime(2026, 11, 23, 9, 30, 15, 123, DateTimeZone.UTC)

    @BeforeEach
    fun setUp() {
        databaseResetter.resetDatabase()
    }

    @Test
    fun `a new progress row starts running at the pull products stage`() {
        val importToken = Token.generate<FAIRE_SYNC_CATALOG_IMPORT>()

        testHelper.createProgress(importToken)

        testHelper.readProgress(importToken) {
            assertThat(currentStage).isEqualTo(BrandShopifyCatalogImportStage.PULL_PRODUCTS)
            assertThat(status).isEqualTo(BrandShopifyCatalogImportProgressStatus.RUNNING)
            assertThat(pullProductsProductCount).isEqualTo(0)
            assertThat(linkBySkuLastShopifyProductId).isNull()
            assertThat(chosenPath).isNull()
            assertThat(createFaireProductsLastShopifyProductId).isNull()
            assertThat(lastFailureMessage).isNull()
        }
    }

    @Test
    fun `every stage column round-trips`() {
        val importToken = Token.generate<FAIRE_SYNC_CATALOG_IMPORT>()
        testHelper.createProgress(importToken)

        testHelper.updateProgress(importToken) {
            currentStage = BrandShopifyCatalogImportStage.CREATE_FAIRE_PRODUCTS
            status = BrandShopifyCatalogImportProgressStatus.FAILED
            pullProductsProductCount = 1
            pullProductsCompletedAt = completedAt
            linkBySkuLastShopifyProductId = SHOPIFY_PRODUCT_ID
            linkBySkuProductCount = 2
            linkBySkuCompletedAt = completedAt
            unlinkedFaireOptionCount = 3
            chosenPath = BrandShopifyCatalogImportPath.CREATE_FAIRE_PRODUCTS
            chosenAt = completedAt
            createFaireProductsLastShopifyProductId = SHOPIFY_PRODUCT_ID
            createFaireProductsCreatedCount = 4
            createFaireProductsSkippedCount = 5
            createFaireProductsFailedCount = 6
            createFaireProductsCompletedAt = completedAt
            lastFailureMessage = FAILURE_MESSAGE
        }

        testHelper.readProgress(importToken) {
            assertThat(currentStage).isEqualTo(BrandShopifyCatalogImportStage.CREATE_FAIRE_PRODUCTS)
            assertThat(status).isEqualTo(BrandShopifyCatalogImportProgressStatus.FAILED)
            assertThat(pullProductsProductCount).isEqualTo(1)
            assertThat(pullProductsCompletedAt).isEqualTo(completedAt)
            assertThat(linkBySkuLastShopifyProductId).isEqualTo(SHOPIFY_PRODUCT_ID)
            assertThat(linkBySkuProductCount).isEqualTo(2)
            assertThat(linkBySkuCompletedAt).isEqualTo(completedAt)
            assertThat(unlinkedFaireOptionCount).isEqualTo(3)
            assertThat(chosenPath).isEqualTo(BrandShopifyCatalogImportPath.CREATE_FAIRE_PRODUCTS)
            assertThat(chosenAt).isEqualTo(completedAt)
            assertThat(createFaireProductsLastShopifyProductId).isEqualTo(SHOPIFY_PRODUCT_ID)
            assertThat(createFaireProductsCreatedCount).isEqualTo(4)
            assertThat(createFaireProductsSkippedCount).isEqualTo(5)
            assertThat(createFaireProductsFailedCount).isEqualTo(6)
            assertThat(createFaireProductsCompletedAt).isEqualTo(completedAt)
            assertThat(lastFailureMessage).isEqualTo(FAILURE_MESSAGE)
            assertThat(version).isEqualTo(1)
        }
    }
}
