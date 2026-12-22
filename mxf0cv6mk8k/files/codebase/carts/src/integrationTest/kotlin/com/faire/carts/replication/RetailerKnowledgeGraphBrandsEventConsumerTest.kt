package com.faire.carts.replication

import com.faire.address.LegacyStateOrProvince
import com.faire.brand.restrictions.BrandRestrictionRules
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.BrandBuilder
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Address
import com.faire.proto.data.RetailerRestriction
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class RetailerKnowledgeGraphBrandsEventConsumerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var brandRestrictionRules: BrandRestrictionRules

    @Test
    fun `no restriction when there is a knowledge graph connection`() {
        val availableEverywhereBrand =
            brandBuilderProvider.get().build()
        val forbiddenInOntarioBrand =
            brandBuilderProvider.get().addForbiddenState(LegacyStateOrProvince.ON).build()

        val retailerUserTester = retailerUserTesterFactory.create()
        retailerUserTester.setRetailerAddress(
            Address(
                country = "CAN",
                state = "ON",
                city = "Kitchener",
                address1 = "165 King Street West",
                postalCode = "N2G 1A7",
            ),
        )

        val brandRestrictions = brandRestrictionRules.getRestrictionDataForRetailer(
            retailerUserTester.retailerToken,
            setOf(
                availableEverywhereBrand.token,
                forbiddenInOntarioBrand.token,
            ),
        )

        assertThat(brandRestrictions.getValue(forbiddenInOntarioBrand.token).single().restriction).isEqualTo(
            RetailerRestriction.REGION_BANNED,
        )
        assertThat(brandRestrictions.getValue(availableEverywhereBrand.token)).isEmpty()

        // Add a relationship between the retailer and 2 brands.
        testSetupHelper.addKnowledgeGraphConnection(
            retailerUserTester.retailerToken,
            listOf(
                availableEverywhereBrand.token,
                forbiddenInOntarioBrand.token,
            ),
        )

        // When there's a relationship between the brand and the retailer, no restrictions are applied.
        val newBrandRestrictions = brandRestrictionRules.getRestrictionDataForRetailer(
            retailerUserTester.retailerToken,
            setOf(
                availableEverywhereBrand.token,
                forbiddenInOntarioBrand.token,
            ),
        )
        assertThat(newBrandRestrictions.values).allMatch { it.isEmpty() }
    }
}
