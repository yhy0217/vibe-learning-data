package com.faire.shop_integration.faire.brand.catalog.sync

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801
import com.faire.shop_integration.GetBrandAutoCreationAndStatusSyncReleaseStatusResponse
import com.faire.shop_integration.GetBrandAutoCreationAndStatusSyncReleaseStatusResponse.ReleaseStatusBucket
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource

@Suppress("TypealiasIsBanned") // typealias is used to make the code more readable
private typealias ApiCall = (brandPosTester: BrandsPosTester) -> GetBrandAutoCreationAndStatusSyncReleaseStatusResponse

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class GetProductAutoCreationAndStatusSyncReleaseStatusActionTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @ParameterizedTest
    @MethodSource("getApiCalls")
    fun `returns the brand's release status through the ingress endpoint`(apiCall: ApiCall) {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801, true)
        val brandPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()

        val response = apiCall(brandPosTester)

        assertThat(response.isReleased).isTrue()
        assertThat(response.releaseStatusBucket).isEqualTo(ReleaseStatusBucket.NEW_INTEGRATIONS)
        assertThat(response.lowRiskExistingIntegrationsMigrationFlow).isNull()
        assertThat(response.requiresPostForceMigrationTasks).isFalse()
    }

    companion object {
        @JvmStatic
        fun getApiCalls(): List<ApiCall> = listOf(
            { it.getBrandAutoCreationAndStatusSyncReleaseStatus() },
            { it.getBrandAutoCreationAndStatusSyncReleaseStatusForBrandPortal() },
        )
    }
}
