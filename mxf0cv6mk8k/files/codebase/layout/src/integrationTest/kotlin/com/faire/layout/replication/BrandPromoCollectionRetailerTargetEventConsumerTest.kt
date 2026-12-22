package com.faire.layout.replication

import com.faire.brand.promos.LayoutBrandPromoCollectionFilteringServiceDataLoader
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_PROMO_COLLECTION
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.crm.brand.createBrandPromoCollectionRetailerTarget
import com.faire.crm.brand.updateBrandPromoCollectionRetailerTarget
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.persistence.DbBrandPromoCollectionRetailerTargetTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_PROMOS)
internal class BrandPromoCollectionRetailerTargetEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var dataLoader: LayoutBrandPromoCollectionFilteringServiceDataLoader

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
    fun `should invalidate targeted promo cache when replicated targets change`() {
        val firstCollectionToken = Token.of("bpc_cache_1", BRAND_PROMO_COLLECTION)
        val secondCollectionToken = Token.of("bpc_cache_2", BRAND_PROMO_COLLECTION)

        serviceEventFixture.createBrandPromoCollectionRetailerTarget(
            brandPromoCollectionToken = firstCollectionToken,
            retailerToken = retailerToken,
            deleted = false,
        )

        val initialResult = dataLoader.getEligibleTargetedCollectionTokens(retailerToken)
        assertThat(initialResult).containsExactly(firstCollectionToken)

        serviceEventFixture.createBrandPromoCollectionRetailerTarget(
            brandPromoCollectionToken = secondCollectionToken,
            retailerToken = retailerToken,
            deleted = false,
        )

        val refreshedResult = dataLoader.getEligibleTargetedCollectionTokens(retailerToken)
        assertThat(refreshedResult).containsExactlyInAnyOrder(firstCollectionToken, secondCollectionToken)
    }

    @Test
    fun `drops collections whose expiry is at or before now from the eligible set`() {
        val liveCollectionToken = Token.of("bpc_live", BRAND_PROMO_COLLECTION)
        val expiredCollectionToken = Token.of("bpc_expired", BRAND_PROMO_COLLECTION)

        serviceEventFixture.createBrandPromoCollectionRetailerTarget(
            brandPromoCollectionToken = liveCollectionToken,
            retailerToken = retailerToken,
            deleted = false,
            expiresAt = clock.currentDateTime().plusDays(1),
        )
        serviceEventFixture.createBrandPromoCollectionRetailerTarget(
            brandPromoCollectionToken = expiredCollectionToken,
            retailerToken = retailerToken,
            deleted = false,
            expiresAt = clock.currentDateTime().minusMinutes(1),
        )

        val result = dataLoader.getEligibleTargetedCollectionTokens(retailerToken)

        assertThat(result).containsExactly(liveCollectionToken)
    }

    @Test
    fun `keeps collections with a null expiry`() {
        serviceEventFixture.createBrandPromoCollectionRetailerTarget(
            brandPromoCollectionToken = brandPromoCollectionToken,
            retailerToken = retailerToken,
            deleted = false,
            expiresAt = null,
        )

        val result = dataLoader.getEligibleTargetedCollectionTokens(retailerToken)

        assertThat(result).containsExactly(brandPromoCollectionToken)
    }
}
