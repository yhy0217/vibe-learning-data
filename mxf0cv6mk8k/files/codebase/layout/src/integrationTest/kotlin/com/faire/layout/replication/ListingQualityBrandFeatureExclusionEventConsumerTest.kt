package com.faire.layout.replication

import com.faire.catalogs.product_listing_quality.createListingQualityBrandFeatureExclusion
import com.faire.catalogs.product_listing_quality.updateListingQualityBrandFeatureExclusion
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.ListingQualityBrandFeatureExclusionQueries
import com.faire.persistence.Transactor
import com.faire.proto.product_listing_quality.BrandFeatureExclusionState
import com.faire.proto.product_listing_quality.BrandFeatureExclusionType
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class ListingQualityBrandFeatureExclusionEventConsumerTest {
    @MiskTestModule
    private val module = TestLayoutAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Test
    fun `active exclusion applies only to its brand and feature type`() {
        val brandToken = testSetupHelper.createBrand().token

        serviceEventFixture.createListingQualityBrandFeatureExclusion(
            brandToken = brandToken,
            featureType = BrandFeatureExclusionType.DESCRIPTION_FORMATTING,
        )

        assertThat(isExcluded(brandToken, BrandFeatureExclusionType.DESCRIPTION_FORMATTING)).isTrue()
        assertThat(isExcluded(brandToken, BrandFeatureExclusionType.DESCRIPTION_RECOMMENDATIONS)).isFalse()
        assertThat(isExcluded(testSetupHelper.createBrand().token, BrandFeatureExclusionType.DESCRIPTION_FORMATTING)).isFalse()
    }

    @Test
    fun `inactive exclusion does not apply`() {
        val brandToken = testSetupHelper.createBrand().token

        serviceEventFixture.createListingQualityBrandFeatureExclusion(
            brandToken = brandToken,
            featureType = BrandFeatureExclusionType.DESCRIPTION_FORMATTING,
            state = BrandFeatureExclusionState.INACTIVE,
        )

        assertThat(isExcluded(brandToken, BrandFeatureExclusionType.DESCRIPTION_FORMATTING)).isFalse()
    }

    @Test
    fun `deactivating an exclusion lifts it in the replica`() {
        val brandToken = testSetupHelper.createBrand().token

        serviceEventFixture.createListingQualityBrandFeatureExclusion(
            brandToken = brandToken,
            featureType = BrandFeatureExclusionType.DESCRIPTION_FORMATTING,
        )
        assertThat(isExcluded(brandToken, BrandFeatureExclusionType.DESCRIPTION_FORMATTING)).isTrue()

        serviceEventFixture.updateListingQualityBrandFeatureExclusion(
            brandToken = brandToken,
            featureType = BrandFeatureExclusionType.DESCRIPTION_FORMATTING,
        ) { event ->
            event.copy(state = BrandFeatureExclusionState.INACTIVE)
        }

        assertThat(isExcluded(brandToken, BrandFeatureExclusionType.DESCRIPTION_FORMATTING)).isFalse()
    }

    private fun isExcluded(
        brandToken: Token<BRAND>,
        featureType: BrandFeatureExclusionType,
    ): Boolean = transactor.callReplicaReadOnly { session ->
        ListingQualityBrandFeatureExclusionQueries.isExcluded(session, brandToken, featureType)
    }
}
