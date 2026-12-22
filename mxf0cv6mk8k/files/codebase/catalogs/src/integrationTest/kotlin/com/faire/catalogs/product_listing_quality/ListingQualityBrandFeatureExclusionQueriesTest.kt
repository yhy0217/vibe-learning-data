package com.faire.catalogs.product_listing_quality

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.product_listing_quality.queries.ListingQualityBrandFeatureExclusionQueries
import com.faire.common.TokenType
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.proto.product_listing_quality.BrandFeatureExclusionState
import com.faire.proto.product_listing_quality.BrandFeatureExclusionType
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class ListingQualityBrandFeatureExclusionQueriesTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Test
    fun `can fetch multiple matching exclusions by entity keys`() {
        val brandToken1 = "b_123".toToken<TokenType.BRAND>()
        val brandToken2 = "b_456".toToken<TokenType.BRAND>()
        val featureType1 = BrandFeatureExclusionType.DESCRIPTION_RECOMMENDATIONS
        val featureType2 = BrandFeatureExclusionType.TITLE_RECOMMENDATIONS

        serviceEventFixture.createListingQualityBrandFeatureExclusion(
            brandToken = brandToken1,
            featureType = featureType1,
            state = BrandFeatureExclusionState.ACTIVE,
        )

        serviceEventFixture.createListingQualityBrandFeatureExclusion(
            brandToken = brandToken1,
            featureType = featureType2,
            state = BrandFeatureExclusionState.ACTIVE,
        )

        serviceEventFixture.createListingQualityBrandFeatureExclusion(
            brandToken = brandToken2,
            featureType = featureType1,
            state = BrandFeatureExclusionState.ACTIVE,
        )

        transactor.callPrimaryReadOnly { session ->
            val entityKeys = listOf(
                ListingQualityBrandFeatureExclusionQueries.BrandFeatureExclusionKey(
                    brandToken = brandToken1,
                    featureType = featureType1,
                ),
                ListingQualityBrandFeatureExclusionQueries.BrandFeatureExclusionKey(
                    brandToken = brandToken2,
                    featureType = featureType1,
                ),
            )

            val exclusions = ListingQualityBrandFeatureExclusionQueries.getAllByEntityKeys(session, entityKeys)

            assertThat(exclusions).hasSize(2)

            val expectedKeys = entityKeys.toSet()
            val actualKeys = exclusions.mapToSet { exclusion ->
                ListingQualityBrandFeatureExclusionQueries.BrandFeatureExclusionKey(
                    brandToken = exclusion.brandToken,
                    featureType = exclusion.featureType,
                )
            }

            assertThat(actualKeys).isEqualTo(expectedKeys)
        }
    }

    @Test
    fun `getAllByEntityKeys doesn't fetch unmatching ones`() {
        val brandToken = "b_123".toToken<TokenType.BRAND>()
        val featureType = BrandFeatureExclusionType.DESCRIPTION_RECOMMENDATIONS

        serviceEventFixture.createListingQualityBrandFeatureExclusion(
            brandToken = brandToken,
            featureType = featureType,
            state = BrandFeatureExclusionState.ACTIVE,
        )

        serviceEventFixture.createListingQualityBrandFeatureExclusion(
            brandToken = "b_test".toToken(),
            featureType = featureType,
            state = BrandFeatureExclusionState.ACTIVE,
        )

        transactor.callPrimaryReadOnly { session ->
            val entityKeys = listOf(
                ListingQualityBrandFeatureExclusionQueries.BrandFeatureExclusionKey(
                    brandToken = brandToken,
                    featureType = featureType,
                ),
                ListingQualityBrandFeatureExclusionQueries.BrandFeatureExclusionKey(
                    brandToken = "b_nonexistent".toToken(),
                    featureType = featureType,
                ),
            )

            val exclusions = ListingQualityBrandFeatureExclusionQueries.getAllByEntityKeys(session, entityKeys)

            assertThat(exclusions).hasSize(1)
            assertThat(exclusions.first().brandToken).isEqualTo(brandToken)
            assertThat(exclusions.first().featureType).isEqualTo(featureType)
            assertThat(exclusions.first().state).isEqualTo(BrandFeatureExclusionState.ACTIVE)
        }
    }
}
