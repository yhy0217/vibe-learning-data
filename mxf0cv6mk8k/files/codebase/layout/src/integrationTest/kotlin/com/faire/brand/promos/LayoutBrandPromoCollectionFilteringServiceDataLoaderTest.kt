package com.faire.brand.promos

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_PROMO_COLLECTION
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.crm.brand.createBrandPromoCollectionRetailerTarget
import com.faire.layout.TestLayoutAppModule
import com.google.inject.Module
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_PROMOS)
internal class LayoutBrandPromoCollectionFilteringServiceDataLoaderTest {
    @MiskTestModule
    val module: Module = TestLayoutAppModule()

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var dataLoader: LayoutBrandPromoCollectionFilteringServiceDataLoader

    @Inject
    private lateinit var clock: Clock

    @Inject
    private lateinit var abandonedCartExpiryProvider: AbandonedCartExpiryProvider

    @Test
    fun `returns collection tokens for retailer with non-deleted rows`() {
        val retailerToken = Token.generate<RETAILER>()
        val collection1 = Token.generate<BRAND_PROMO_COLLECTION>()
        val collection2 = Token.generate<BRAND_PROMO_COLLECTION>()

        serviceEventFixture.createBrandPromoCollectionRetailerTarget(
            brandPromoCollectionToken = collection1,
            retailerToken = retailerToken,
            deleted = false,
        )
        serviceEventFixture.createBrandPromoCollectionRetailerTarget(
            brandPromoCollectionToken = collection2,
            retailerToken = retailerToken,
            deleted = false,
        )

        val result = dataLoader.getEligibleTargetedCollectionTokens(retailerToken)

        assertThat(result).containsExactlyInAnyOrder(collection1, collection2)
    }

    @Test
    fun `excludes deleted rows`() {
        val retailerToken = Token.generate<RETAILER>()
        val activeCollection = Token.generate<BRAND_PROMO_COLLECTION>()
        val deletedCollection = Token.generate<BRAND_PROMO_COLLECTION>()

        serviceEventFixture.createBrandPromoCollectionRetailerTarget(
            brandPromoCollectionToken = activeCollection,
            retailerToken = retailerToken,
            deleted = false,
        )
        serviceEventFixture.createBrandPromoCollectionRetailerTarget(
            brandPromoCollectionToken = deletedCollection,
            retailerToken = retailerToken,
            deleted = true,
        )

        val result = dataLoader.getEligibleTargetedCollectionTokens(retailerToken)

        assertThat(result).containsExactly(activeCollection)
    }

    @Test
    fun `getTargetedCollectionTokensWithFutureExpiry keeps only non-null future expiries`() {
        val retailerToken = Token.generate<RETAILER>()
        val futureExpiry = Token.generate<BRAND_PROMO_COLLECTION>()
        val nullExpiry = Token.generate<BRAND_PROMO_COLLECTION>()
        val pastExpiry = Token.generate<BRAND_PROMO_COLLECTION>()

        serviceEventFixture.createBrandPromoCollectionRetailerTarget(
            brandPromoCollectionToken = futureExpiry,
            retailerToken = retailerToken,
            deleted = false,
            expiresAt = clock.currentDateTime().plusDays(1),
        )
        serviceEventFixture.createBrandPromoCollectionRetailerTarget(
            brandPromoCollectionToken = nullExpiry,
            retailerToken = retailerToken,
            deleted = false,
            expiresAt = null,
        )
        serviceEventFixture.createBrandPromoCollectionRetailerTarget(
            brandPromoCollectionToken = pastExpiry,
            retailerToken = retailerToken,
            deleted = false,
            expiresAt = clock.currentDateTime().minusMinutes(1),
        )

        // Only the non-null, still-future window qualifies for honoring a deactivated promo.
        assertThat(dataLoader.getTargetedCollectionTokensWithFutureExpiry(retailerToken))
            .containsExactly(futureExpiry)
        // The null-expiry (windowless) target still counts for the active-promo filter path.
        assertThat(dataLoader.getEligibleTargetedCollectionTokens(retailerToken))
            .containsExactlyInAnyOrder(futureExpiry, nullExpiry)
    }

    @Test
    fun `abandoned cart expiry provider returns the replicated per-retailer expiry`() {
        val retailerToken = Token.generate<RETAILER>()
        val collectionToken = Token.generate<BRAND_PROMO_COLLECTION>()
        val expiresAt = clock.currentDateTime().plusDays(3).withMillisOfSecond(0)

        serviceEventFixture.createBrandPromoCollectionRetailerTarget(
            brandPromoCollectionToken = collectionToken,
            retailerToken = retailerToken,
            deleted = false,
            expiresAt = expiresAt,
        )

        assertThat(abandonedCartExpiryProvider.getExpiry(retailerToken, collectionToken)?.millis)
            .isEqualTo(expiresAt.millis)
    }
}
