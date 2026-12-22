package com.faire.product

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.events.publishEvent
import com.faire.persistence.Transactor
import com.faire.proto.data.Brand
import com.faire.proto.data.UserEvent
import com.faire.retailers.RetailerQueries
import com.faire.test.BrandBuilder
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.ShareInjectorByModule
import com.faire.users.RetailerUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.TimeUnit

@TagProductArea(ProductArea.PRODUCTS)
@ShareInjectorByModule(moduleName = "ProductIntegrationTestModules")
internal class RetailerBrandVisitQueriesTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .withRealEmailSender()
        .addOverrideModules(ProductIntegrationTestModules)
        .build()

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Test
    fun `verify recently viewed sorting`() {
        val retailerUser = retailerUserTesterFactory.signUp()

        // Add random brands
        val brandList = ArrayList<Brand>()

        repeat(10) {
            brandList.add(brandBuilderProvider.get().build())
        }

        // Shuffle brands list and view 2 random brands
        brandList.shuffle()

        // Check out random brands
        for (i in 0..1) {
            val thisBrand = brandList[i]
            clock.advance(10, TimeUnit.MINUTES)

            // Publish each event a couple of extra times
            repeat(5) {
                clock.advance(1, TimeUnit.MINUTES)
                retailerUser.publishEvent(UserEvent(path = "/api/brand/${thisBrand.token}/products"))
            }
        }

        // Verify recently viewed brands match
        transactor.callPrimary { session ->
            val retailer = RetailerQueries.findByToken(session, retailerUser.retailerToken)
            val recentlyViewed = RetailerBrandVisitQueries.recentlyViewedBrandTokens(
                session,
                retailer.token,
                clock.currentDateTime().minusDays(30),
            )

            val targetTokens = brandList
                .take(2)
                .map { brand -> brand.token }

            assertThat(recentlyViewed.map { it.id }).containsExactlyInAnyOrderElementsOf(targetTokens)
        }
    }
}
