package com.faire.layout.actions

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.events.ImpressionTester
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.logging.BrandContainerVariant
import com.faire.proto.logging.BrandSurfaceContainer
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class InternalLayoutServiceRpcTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var impressionTester: ImpressionTester

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun beforeEach() {
        retailerUser = retailerUserTesterFactory.create()
    }

    @Test
    fun `can call fetch product tiles endpoint`() {
        val brand = testSetupHelper.createBrand()

        val product1 = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            name = "Sky Blue Jeans",
        )

        val product2 = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            name = "Blood Red Shorts",
        )

        with(retailerUser.fetchProductTiles(setOf())) {
            assertThat(requestId).isNotNull()
            assertThat(products).isEmpty()
            assertThat(brands).isEmpty()
        }

        val requestIds = mutableListOf<String>()

        with(retailerUser.fetchProductTiles(setOf(product2.token))) {
            assertThat(requestId).isNotNull()
            requestIds.add(requestId!!)

            assertThat(products.single().product!!.name).isEqualTo("Blood Red Shorts")
            assertThat(brands.entries.single().key).isEqualTo(brand.token.id)
        }

        with(retailerUser.fetchProductTiles(setOf(product1.token, product2.token))) {
            assertThat(requestId).isNotNull()
            requestIds.add(requestId!!)

            assertThat(products.map { it.product!!.name }).containsExactly("Sky Blue Jeans", "Blood Red Shorts")
            assertThat(brands.entries.single().key).isEqualTo(brand.token.id)
        }

        assertThat(impressionTester.getImpressionRequests()).allSatisfy { it.path == "internal-fetch-lean-product-tiles" }

        val productImpressions = impressionTester.getProductImpressions()
        assertThat(productImpressions).hasSize(3)
        assertThat(productImpressions).allSatisfy { impression ->
            assertThat(impression.requestId).isIn(requestIds)
            assertThat(impression.productToken).isIn(product1.token.id, product2.token.id)
            assertThat(impression.retailerToken).isEqualTo(retailerUser.token.id)
            assertThat(impression.requestId).isNotNull()
            assertThat(impression.impressionId).isNotNull()
        }
    }

    @Test
    fun `can call fetch brand tiles endpoint`() {
        val brand1 = testSetupHelper.createBrand(name = "Brand 1")
        val brand2 = testSetupHelper.createBrand(name = "Brand 2")

        with(retailerUser.fetchBrandTiles(setOf())) {
            assertThat(requestId).isNotNull()
            assertThat(brands).isEmpty()
        }

        val requestIds = mutableListOf<String>()

        with(retailerUser.fetchBrandTiles(setOf(brand2.token))) {
            assertThat(requestId).isNotNull()
            requestIds.add(requestId!!)

            assertThat(brands.single().token).isEqualTo(brand2.token.id)
        }

        with(retailerUser.fetchBrandTiles(setOf(brand1.token, brand2.token))) {
            assertThat(requestId).isNotNull()
            requestIds.add(requestId!!)

            assertThat(brands.map { it.name }).containsExactly("Brand 1", "Brand 2")
        }

        assertThat(impressionTester.getImpressionRequests()).allSatisfy { it.path == "internal-fetch-brand-tiles" }

        val brandImpressions = impressionTester.getBrandImpressions()
        assertThat(brandImpressions).hasSize(3)
        assertThat(brandImpressions).allSatisfy { impression ->
            assertThat(impression.requestId).isIn(requestIds)
            assertThat(impression.brandToken).isIn(brand1.token.id, brand2.token.id)
            assertThat(impression.retailerToken).isEqualTo(retailerUser.token.id)
            assertThat(impression.requestId).isNotNull()
            assertThat(impression.dataFetchCandidateId).isNotNull()
        }
    }

    @Test
    fun `can call fetch brand tiles endpoint with brand container definition`() {
        val brand1 = testSetupHelper.createBrand(name = "Container Brand 1")
        val brand2 = testSetupHelper.createBrand(name = "Container Brand 2")

        val response = retailerUser.fetchBrandTiles(
            brandTokens = setOf(brand1.token, brand2.token),
            brandSurfaceContainer = BrandSurfaceContainer.SEARCH_BRAND_RESULTS_PRIMARY_RESULTS,
            brandContainerVariant = BrandContainerVariant.BRAND_CONTAINER_VARIANT_EMPTY,
        )
        with(response) {
            assertThat(requestId).isNotNull()
            assertThat(brands.map { it.name }).containsExactly("Container Brand 1", "Container Brand 2")
            assertThat(brands.map { it.impressionId }).doesNotContainNull()
        }

        val impressionRequest = impressionTester.getImpressionRequests()
        assertThat(impressionRequest).hasSize(1)
        assertThat(impressionRequest.single().requestId).isEqualTo(response.requestId)
        assertThat(impressionRequest.single().path).isEqualTo("internal-fetch-brand-tiles")

        val brandImpressions = impressionTester.getBrandImpressions()
        assertThat(brandImpressions).hasSize(2)
        val responseImpressionIds = response.brands.map { it.impressionId }
        assertThat(brandImpressions.map { it.dataFetchCandidateId }).containsExactlyInAnyOrderElementsOf(responseImpressionIds)
        assertThat(brandImpressions.map { it.brandToken }).containsExactlyInAnyOrder(brand1.token.id, brand2.token.id)
        assertThat(brandImpressions).allSatisfy { impression ->
            assertThat(impression.retailerToken).isEqualTo(retailerUser.token.id)
        }
    }
}
