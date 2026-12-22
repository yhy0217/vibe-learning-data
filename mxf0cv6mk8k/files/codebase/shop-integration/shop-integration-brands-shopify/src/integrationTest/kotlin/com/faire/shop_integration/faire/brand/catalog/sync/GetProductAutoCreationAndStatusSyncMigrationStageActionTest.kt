package com.faire.shop_integration.faire.brand.catalog.sync

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.GetProductAutoCreationAndStatusSyncMigrationStageResponse
import com.faire.shop_integration.ProductAutoCreationAndStatusSyncCompleteMigrationStageRequest
import com.faire.shop_integration.ProductAutoCreationAndStatusSyncMigrationStage
import com.faire.shop_integration.ProductAutoCreationAndStatusSyncMigrationStage.INTRO_FINISHED
import com.faire.shop_integration.ProductAutoCreationAndStatusSyncMigrationStage.MIGRATION_NOT_STARTED
import com.faire.shop_integration.ProductAutoCreationAndStatusSyncMigrationStage.PUBLISHING_REVIEW_FINISHED
import com.faire.shop_integration.ProductAutoCreationAndStatusSyncMigrationStage.REAUTHORIZATION_FINISHED
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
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

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class GetProductAutoCreationAndStatusSyncMigrationStageActionTest {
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
    fun `can read migration stage for a brand properly`() {
        // No record exists on migrationStage table initially
        assertThat(getApiCall(brandPosTester).lastCompletedStage!!).isEqualTo(
            MIGRATION_NOT_STARTED,
        )

        // INTRO_FINISHED was recorded on migrationStage table
        brandPosTester.completeBrandProductAutoCreationAndStatusSyncMigrationStage(
            request = constructUpdateMigrationStageRequest(INTRO_FINISHED),
        )
        assertThat(getApiCall(brandPosTester).lastCompletedStage!!).isEqualTo(
            INTRO_FINISHED,
        )

        // REAUTHORIZATION_FINISHED was recorded on migrationStage table
        brandPosTester.completeBrandProductAutoCreationAndStatusSyncMigrationStage(
            request = constructUpdateMigrationStageRequest(REAUTHORIZATION_FINISHED),
        )
        assertThat(getApiCall(brandPosTester).lastCompletedStage!!).isEqualTo(
            REAUTHORIZATION_FINISHED,
        )

        // PUBLISHING_REVIEW_FINISHED was recorded on migrationStage table
        brandPosTester.completeBrandProductAutoCreationAndStatusSyncMigrationStage(
            request = constructUpdateMigrationStageRequest(PUBLISHING_REVIEW_FINISHED),
        )
        assertThat(getApiCall(brandPosTester).lastCompletedStage!!).isEqualTo(
            PUBLISHING_REVIEW_FINISHED,
        )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `can read the highest precedent migration stage for a brand`() {
        // No record exists on migrationStage table initially
        assertThat(getApiCall(brandPosTester).lastCompletedStage!!).isEqualTo(
            MIGRATION_NOT_STARTED,
        )

        // PUBLISHING_REVIEW_FINISHED was recorded on migrationStage table
        brandPosTester.completeBrandProductAutoCreationAndStatusSyncMigrationStage(
            request = constructUpdateMigrationStageRequest(PUBLISHING_REVIEW_FINISHED),
        )
        assertThat(getApiCall(brandPosTester).lastCompletedStage!!).isEqualTo(
            PUBLISHING_REVIEW_FINISHED,
        )

        // INTRO_FINISHED was recorded on migrationStage table after PUBLISHING_REVIEW_FINISHED
        brandPosTester.completeBrandProductAutoCreationAndStatusSyncMigrationStage(
            request = constructUpdateMigrationStageRequest(INTRO_FINISHED),
        )
        assertThat(getApiCall(brandPosTester).lastCompletedStage!!).isEqualTo(
            PUBLISHING_REVIEW_FINISHED,
        )
    }

    private fun constructUpdateMigrationStageRequest(
        completeMigrationStage: ProductAutoCreationAndStatusSyncMigrationStage,
    ): ProductAutoCreationAndStatusSyncCompleteMigrationStageRequest {
        return ProductAutoCreationAndStatusSyncCompleteMigrationStageRequest(
            stageToComplete = completeMigrationStage,
        )
    }

    private fun getApiCall(brandPosTester: BrandsPosTester): GetProductAutoCreationAndStatusSyncMigrationStageResponse {
        return brandPosTester.getProductAutoCreationAndStatusSyncMigrationStage()
    }
}
