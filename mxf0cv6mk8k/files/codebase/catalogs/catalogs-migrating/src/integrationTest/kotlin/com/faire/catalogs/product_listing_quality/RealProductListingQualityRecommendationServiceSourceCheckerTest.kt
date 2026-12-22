package com.faire.catalogs.product_listing_quality

import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.env.FakeEnvModule
import com.faire.core.env.ServiceName
import com.faire.core.inject.FaireTest
import com.faire.core.inject.FaireTestModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product_listing_quality.ProductListingQualityRecommendationCreationSource.OFFLINE
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.Type.HERO_IMAGE_AUTO_CROP
import com.faire.settings.DefaultSettingsModule
import com.google.inject.util.Modules
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val CATALOGS_SERVICE_NAME = ServiceName(CatalogsMigratingListingQualityModule.CATALOGS_APP_NAME)
private val BACKEND_SERVICE_NAME = ServiceName("backend")

private val brandToken = "b_000001".toToken<BRAND>()

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
@FaireTest
internal class RealProductListingQualityRecommendationServiceSourceCheckerTest {
    @FaireTestModule
    val testModule = Modules.combine(
        DefaultSettingsModule(),
        FakeEnvModule,
    )

    @Test
    fun `verify offline hero image auto crop enabled in catalogs always returns true`() {
        val sourceChecker = RealListingQualityRecommendationSourceOfTruthChecker(CATALOGS_SERVICE_NAME)
        val backendSourceChecker = RealListingQualityRecommendationSourceOfTruthChecker(BACKEND_SERVICE_NAME)

        assertThat(
            sourceChecker.isSourceOfTruth(
                brandToken = brandToken,
                recommendationType = HERO_IMAGE_AUTO_CROP,
                recommendationCreationSource = OFFLINE,
            ),
        ).isTrue()

        assertThat(
            backendSourceChecker.isSourceOfTruth(
                brandToken = brandToken,
                recommendationType = HERO_IMAGE_AUTO_CROP,
                recommendationCreationSource = OFFLINE,
            ),
        ).isFalse()
    }
}
