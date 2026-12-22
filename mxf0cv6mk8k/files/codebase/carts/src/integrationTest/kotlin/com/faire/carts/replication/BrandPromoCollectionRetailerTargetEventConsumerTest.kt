package com.faire.carts.replication

import com.faire.brand.promos.CartsAbandonedCartExpiryProvider
import com.faire.brand.promos.CartsBrandPromoCollectionFilteringServiceDataLoader
import com.faire.carts.TestCartsAppModule
import com.faire.carts.persistence.DbBrandPromoCollectionRetailerTargetTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_PROMO_COLLECTION
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.crm.brand.createBrandPromoCollectionRetailerTarget
import com.faire.crm.brand.updateBrandPromoCollectionRetailerTarget
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_PROMOS)
internal class BrandPromoCollectionRetailerTargetEventConsumerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var dataLoader: CartsBrandPromoCollectionFilteringServiceDataLoader

    @Inject
    private lateinit var abandonedCartExpiryProvider: CartsAbandonedCartExpiryProvider

    @Inject
    private lateinit var clock: TestClock

    private val brandPromoCollectionToken = Token.of("bpc_test123", BRAND_PROMO_COLLECTION)
    private val retailerToken = Token.of("r_test456", RETAILER)

    @Test
    fun `should create replica when event is received`() {
        serviceEventFixture.createBrandPromoCollectionRetailerTarget(
            brandPromoCollectionToken = brandPromoCollectionToken,
            retailerToken = retailerToken,
            usageCount = 0,
            deleted = false,
        )

        transactor.callReplicaReadOnly { session ->
            val entity = session.createYawnCriteria(DbBrandPromoCollectionRetailerTargetTable) { c ->
                addEq(c.cid.brandPromoCollectionToken, brandPromoCollectionToken)
                addEq(c.cid.retailerToken, retailerToken)
            }.uniqueResult()

            assertThat(entity).isNotNull()
            with(entity!!) {
                assertThat(cid.brandPromoCollectionToken).isEqualTo(brandPromoCollectionToken)
                assertThat(cid.retailerToken).isEqualTo(retailerToken)
                assertThat(usageCount).isEqualTo(0)
                assertThat(deleted).isFalse()
            }
        }
    }

    @Test
    fun `should update existing replica when a newer event is received`() {
        serviceEventFixture.createBrandPromoCollectionRetailerTarget(
            brandPromoCollectionToken = brandPromoCollectionToken,
            retailerToken = retailerToken,
            usageCount = 0,
        )

        serviceEventFixture.updateBrandPromoCollectionRetailerTarget(
            brandPromoCollectionToken = brandPromoCollectionToken,
            retailerToken = retailerToken,
        ) { existing ->
            existing.copy(usageCount = 3)
        }

        transactor.callReplicaReadOnly { session ->
            val entity = session.createYawnCriteria(DbBrandPromoCollectionRetailerTargetTable) { c ->
                addEq(c.cid.brandPromoCollectionToken, brandPromoCollectionToken)
                addEq(c.cid.retailerToken, retailerToken)
            }.uniqueResult()

            assertThat(entity).isNotNull()
            assertThat(entity!!.usageCount).isEqualTo(3)
            assertThat(entity.deleted).isFalse()
        }
    }

    @Test
    fun `should replicate deleted=true when retailer target is soft-deleted`() {
        serviceEventFixture.createBrandPromoCollectionRetailerTarget(
            brandPromoCollectionToken = brandPromoCollectionToken,
            retailerToken = retailerToken,
        )

        serviceEventFixture.updateBrandPromoCollectionRetailerTarget(
            brandPromoCollectionToken = brandPromoCollectionToken,
            retailerToken = retailerToken,
        ) { existing ->
            existing.copy(deleted = true)
        }

        transactor.callReplicaReadOnly { session ->
            val entity = session.createYawnCriteria(DbBrandPromoCollectionRetailerTargetTable) { c ->
                addEq(c.cid.brandPromoCollectionToken, brandPromoCollectionToken)
                addEq(c.cid.retailerToken, retailerToken)
            }.uniqueResult()

            assertThat(entity).isNotNull()
            assertThat(entity!!.deleted).isTrue()
        }
    }

    @Test
    fun `should replicate multiple retailer targets for the same promo collection`() {
        val retailerToken2 = Token.of("r_test789", RETAILER)

        serviceEventFixture.createBrandPromoCollectionRetailerTarget(
            brandPromoCollectionToken = brandPromoCollectionToken,
            retailerToken = retailerToken,
        )
        serviceEventFixture.createBrandPromoCollectionRetailerTarget(
            brandPromoCollectionToken = brandPromoCollectionToken,
            retailerToken = retailerToken2,
        )

        transactor.callReplicaReadOnly { session ->
            val entities = session.createYawnCriteria(DbBrandPromoCollectionRetailerTargetTable) { c ->
                addEq(c.cid.brandPromoCollectionToken, brandPromoCollectionToken)
            }.list()

            assertThat(entities).hasSize(2)
            assertThat(entities.map { it.cid.retailerToken })
                .containsExactlyInAnyOrder(retailerToken, retailerToken2)
        }
    }

    @Test
    fun `getExpiry surfaces expiresAt replicated from the event`() {
        val collection = Token.generate<BRAND_PROMO_COLLECTION>()
        val retailer = Token.generate<RETAILER>()
        // Use a fixed UTC instant to avoid TIMESTAMP precision drift between CRDB and joda-time.
        val expiry = DateTime(2026, 6, 1, 12, 0, DateTimeZone.UTC)

        serviceEventFixture.createBrandPromoCollectionRetailerTarget(
            brandPromoCollectionToken = collection,
            retailerToken = retailer,
            expiresAt = expiry,
        )

        assertThat(abandonedCartExpiryProvider.getExpiry(retailer, collection)).isEqualTo(expiry)
    }

    @Test
    fun `cache is invalidated when target event is received`() {
        val collection = Token.generate<BRAND_PROMO_COLLECTION>()
        val retailer = Token.generate<RETAILER>()

        serviceEventFixture.createBrandPromoCollectionRetailerTarget(
            brandPromoCollectionToken = collection,
            retailerToken = retailer,
            deleted = false,
        )

        val initialResult = dataLoader.getEligibleTargetedCollectionTokens(retailer)
        assertThat(initialResult).containsExactly(collection)

        serviceEventFixture.updateBrandPromoCollectionRetailerTarget(
            brandPromoCollectionToken = collection,
            retailerToken = retailer,
        ) { it.copy(deleted = true) }

        val updatedResult = dataLoader.getEligibleTargetedCollectionTokens(retailer)
        assertThat(updatedResult).isEmpty()
    }

    @Test
    fun `collection with future expiry is included in eligible set`() {
        val collection = Token.generate<BRAND_PROMO_COLLECTION>()
        val retailer = Token.generate<RETAILER>()
        val now = clock.currentDateTime()

        serviceEventFixture.createBrandPromoCollectionRetailerTarget(
            brandPromoCollectionToken = collection,
            retailerToken = retailer,
            expiresAt = now.plusDays(1),
        )

        assertThat(dataLoader.getEligibleTargetedCollectionTokens(retailer)).containsExactly(collection)
    }

    @Test
    fun `collection with past expiry is dropped from eligible set at read time`() {
        val collection = Token.generate<BRAND_PROMO_COLLECTION>()
        val retailer = Token.generate<RETAILER>()
        val now = clock.currentDateTime()

        serviceEventFixture.createBrandPromoCollectionRetailerTarget(
            brandPromoCollectionToken = collection,
            retailerToken = retailer,
            expiresAt = now.minusMinutes(1),
        )

        assertThat(dataLoader.getEligibleTargetedCollectionTokens(retailer)).isEmpty()
    }

    @Test
    fun `collection with null expiry is kept (non-automation targets carry no expiry)`() {
        val collection = Token.generate<BRAND_PROMO_COLLECTION>()
        val retailer = Token.generate<RETAILER>()

        serviceEventFixture.createBrandPromoCollectionRetailerTarget(
            brandPromoCollectionToken = collection,
            retailerToken = retailer,
            expiresAt = null,
        )

        assertThat(dataLoader.getEligibleTargetedCollectionTokens(retailer)).containsExactly(collection)
    }

    @Test
    fun `collection becomes ineligible when clock advances past its expiry`() {
        val collection = Token.generate<BRAND_PROMO_COLLECTION>()
        val retailer = Token.generate<RETAILER>()
        val now = clock.currentDateTime()

        serviceEventFixture.createBrandPromoCollectionRetailerTarget(
            brandPromoCollectionToken = collection,
            retailerToken = retailer,
            expiresAt = now.plusHours(1),
        )

        assertThat(dataLoader.getEligibleTargetedCollectionTokens(retailer)).containsExactly(collection)

        clock.advance(2, TimeUnit.HOURS)

        assertThat(dataLoader.getEligibleTargetedCollectionTokens(retailer)).isEmpty()
    }

    @Test
    fun `expired and live targets coexisting only returns live ones`() {
        val liveCollection = Token.generate<BRAND_PROMO_COLLECTION>()
        val expiredCollection = Token.generate<BRAND_PROMO_COLLECTION>()
        val retailer = Token.generate<RETAILER>()
        val now = clock.currentDateTime()

        serviceEventFixture.createBrandPromoCollectionRetailerTarget(
            brandPromoCollectionToken = liveCollection,
            retailerToken = retailer,
            expiresAt = now.plusDays(1),
        )
        serviceEventFixture.createBrandPromoCollectionRetailerTarget(
            brandPromoCollectionToken = expiredCollection,
            retailerToken = retailer,
            expiresAt = now.minusDays(1),
        )

        assertThat(dataLoader.getEligibleTargetedCollectionTokens(retailer)).containsExactly(liveCollection)
    }
}
