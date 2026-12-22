package com.faire.layout.recommendations.brand.ranker_applier

import com.faire.address.Country
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.recommendations.RecommenderRetailer
import com.faire.recommendations.recommenders.brand.ranker_applier.InferenceBrandRankerApplier
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_PAGE_RECOMMENDATIONS)
internal class LayoutInferenceBrandRankerApplierTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var factory: InferenceBrandRankerApplier.Factory

    private lateinit var recommenderRetailer: RecommenderRetailer

    @BeforeEach
    fun setUp() {
        val retailer = testSetupHelper.createRetailer()
        recommenderRetailer = RecommenderRetailer(
            token = retailer.token,
            name = retailer.name,
            identityConfirmed = true,
            country = Country.USA,
            lastOrderAt = null,
            activeCartToken = null,
            bestAddress = null,
            isOnlineOnly = false,
            isSocialSeller = false,
            isReseller = true,
            stateForInsider = null,
            latestMembershipVersion = null,
            latestMembershipState = null,
            latestMembershipFreeShippingAll = false,
            createdAt = null,
            isFaireEmployeeRetailer = false,
        )
    }

    @Test
    fun `rank returns ranked brands`() {
        val brand1 = testSetupHelper.createBrand()
        val brand2 = testSetupHelper.createBrand()

        val applier = factory.create(
            audience = recommenderRetailer,
            data = InferenceBrandRankerApplier.InferenceBrandRankerApplierData(
                requestId = "test-request",
                maxBrandsToTake = 10,
            ),
        )

        val result = applier.rank(
            rawEntities = listOf(brand1.token, brand2.token),
            sourceName = "test",
        )

        assertThat(result).containsExactlyInAnyOrderElementsOf(listOf(brand1.token, brand2.token))
    }

    @Test
    fun `rank handles empty input`() {
        val applier = factory.create(
            audience = recommenderRetailer,
            data = InferenceBrandRankerApplier.InferenceBrandRankerApplierData(
                requestId = "test-request",
                maxBrandsToTake = 10,
            ),
        )

        val result = applier.rank(
            rawEntities = listOf(),
            sourceName = "test",
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `rank with source brand token`() {
        val sourceBrand = testSetupHelper.createBrand()
        val brand1 = testSetupHelper.createBrand()

        val applier = factory.create(
            audience = recommenderRetailer,
            data = InferenceBrandRankerApplier.InferenceBrandRankerApplierData(
                requestId = "test-request",
                maxBrandsToTake = 10,
                sourceBrandToken = sourceBrand.token,
            ),
        )

        val result = applier.rank(
            rawEntities = listOf(brand1.token),
            sourceName = "test",
        )

        assertThat(result).containsExactly(brand1.token)
    }
}
