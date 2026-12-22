package com.faire.shop_integration.faire.brand.catalog.sync

import com.faire.api.BadRequestException
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState.PUBLISHED
import com.faire.shop_integration.ProductAutoCreationAndStatusSyncCompleteMigrationStageRequest
import com.faire.shop_integration.ProductAutoCreationAndStatusSyncMigrationStage.INTRO_FINISHED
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

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class CompleteProductAutoCreationAndStatusSyncMigrationStageActionTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    private lateinit var brandPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
    }

    @Test
    fun `delegates a valid request to the migration stage helper`() {
        val response = brandPosTester.completeBrandProductAutoCreationAndStatusSyncMigrationStage(
            ProductAutoCreationAndStatusSyncCompleteMigrationStageRequest(
                stageToComplete = INTRO_FINISHED,
                importProductsToFaireAs = PUBLISHED,
            ),
        )

        assertThat(response.lastCompletedStage).isEqualTo(INTRO_FINISHED)
    }

    @Test
    fun `should not complete migration stage for a brand if new migration stage is null`() {
        assertThatThrownBy {
            brandPosTester.completeBrandProductAutoCreationAndStatusSyncMigrationStage(
                ProductAutoCreationAndStatusSyncCompleteMigrationStageRequest(),
            )
        }.isInstanceOf(BadRequestException::class.java).hasMessage(
            "The value for migration stage to complete must not be null.",
        )
    }
}
