package com.faire.carts.replication

import com.faire.brand.promos.BrandPromoCollectionFilteringService
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.DbBrandOrderTable
import com.faire.carts.persistence.DbBrandPromoCollectionTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.orders.RetailerOrderedBrandsCache
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.BrandOrder.CreationReason.NEW_ORDER
import com.faire.proto.data.BrandPromoCollection
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit.DAYS
import java.util.concurrent.TimeUnit.HOURS

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class BrandOrderEventConsumerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var brandPromoCollectionFilteringServiceDataLoader: BrandPromoCollectionFilteringService.DataLoader

    @Inject
    private lateinit var retailerOrderedBrandsCache: RetailerOrderedBrandsCache

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var wireAdapter: WireAdapter

    @Test
    fun `retailer places an order for brand with promotion`() {
        val brandToken = Token.generate<BRAND>()
        val retailerToken = Token.generate<RETAILER>()
        val brandPromoCollectionEvent = testSetupHelper.createBrandPromoCollection(
            brandToken = brandToken,
            type = BrandPromoCollection.Type.TIERED,
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    discountAmounts = listOf(
                        moneyOf(14_00L, CurrencyUnit.GBP),
                    ),
                ),
            ),
        )
        val brandPromoCollections = transactor.callReplicaReadOnly { session ->
            val dbBrandPromoCollections = session.createYawnCriteria(DbBrandPromoCollectionTable) { promoCollections ->
                addEq(promoCollections.token, brandPromoCollectionEvent.token)
            }.list()
            wireAdapter.toWire(dbBrandPromoCollections)
        }

        testSetupHelper.createBrandOrder(retailerToken, brandToken)

        assertThat(
            brandPromoCollectionFilteringServiceDataLoader.getBrandsWithUncanceledOrders(
                brandPromoCollections = brandPromoCollections,
                retailerToken = retailerToken,
            ),
        ).containsExactly(brandToken)
    }

    @Test
    fun `retailer ordered brands`() {
        val brandToken = Token.generate<BRAND>()
        val sampleOrderBrandToken = Token.generate<BRAND>()
        val canceledOrderBrandToken = Token.generate<BRAND>()
        val multipleOrderBrandToken = Token.generate<BRAND>()
        val retailerToken = Token.generate<RETAILER>()

        val time1 = clock.currentDateTime()

        testSetupHelper.createBrand(token = brandToken)
        testSetupHelper.createBrand(token = multipleOrderBrandToken, active = false)

        testSetupHelper.createBrandOrder(retailerToken, brandToken)

        val brandOrder = testSetupHelper.createBrandOrder(retailerToken, canceledOrderBrandToken)
        testSetupHelper.cancelOrder(brandOrder.token)

        testSetupHelper.createBrandOrder(retailerToken, sampleOrderBrandToken, isSampleOrder = true)

        clock.advance(1, HOURS)

        val time2 = clock.currentDateTime()

        testSetupHelper.createBrandOrder(retailerToken, multipleOrderBrandToken)
        testSetupHelper.createBrandOrder(retailerToken, multipleOrderBrandToken, isSampleOrder = true)

        assertThat(
            retailerOrderedBrandsCache.getBrandsOrderedByRetailer(
                retailerToken,
                lastOrderAt = time1.millis,
                cutoffDate = null,
            ),
        ).containsExactlyInAnyOrder(brandToken, multipleOrderBrandToken)

        val brandInfos = retailerOrderedBrandsCache.getInfoOfBrandsOrderedByRetailer(
            retailerToken,
            lastOrderedAt = time1.millis,
            cutoffDate = null,
        )
        assertThat(brandInfos).hasSize(2)
        with(brandInfos.single { it.token == brandToken }) {
            assertThat(name).isEqualTo("Brand 1")
            assertThat(firstOrderedAt).isEqualTo(time1)
            assertThat(active).isTrue()
        }
        with(brandInfos.single { it.token == multipleOrderBrandToken }) {
            assertThat(name).isEqualTo("Brand 2")
            assertThat(firstOrderedAt).isEqualTo(time2)
            assertThat(active).isFalse()
        }

        clock.advance(7, DAYS)

        assertThat(
            retailerOrderedBrandsCache.getBrandsOrderedByRetailer(
                retailerToken,
                lastOrderAt = time2.millis,
                cutoffDate = clock.currentDateTime().minusDays(9),
            ),
        ).isEmpty()

        assertThat(
            retailerOrderedBrandsCache.getInfoOfBrandsOrderedByRetailer(
                retailerToken,
                lastOrderedAt = time2.millis,
                cutoffDate = clock.currentDateTime().minusDays(9),
            ),
        ).isEmpty()
    }

    @Test
    fun `retailer places an order with preorder products`() {
        val brandToken = Token.generate<BRAND>()
        val retailerToken = Token.generate<RETAILER>()

        val createdBrandOrder = testSetupHelper.createBrandOrder(
            retailerToken = retailerToken,
            brandToken = brandToken,
        )

        transactor.callReplicaReadOnly { session ->
            val dbBrandOrder = session.createYawnCriteria(DbBrandOrderTable) { brandOrder ->
                addEq(brandOrder.cid.token, createdBrandOrder.token)
            }.uniqueResult()

            assertThat(dbBrandOrder!!.isPreorder).isFalse()
        }

        val createdPreorderBrandOrder = testSetupHelper.createBrandOrder(
            retailerToken = retailerToken,
            brandToken = brandToken,
            originalPreorderShipDate = clock.currentDateTime().plusDays(7),
        )

        transactor.callReplicaReadOnly { session ->
            val dbBrandOrder = session.createYawnCriteria(DbBrandOrderTable) { brandOrder ->
                addEq(brandOrder.cid.token, createdPreorderBrandOrder.token)
            }.uniqueResult()

            assertThat(dbBrandOrder!!.isPreorder).isTrue()
        }
    }

    @Test
    fun `replicates is faire source and creation reason`() {
        val retailerToken = Token.generate<RETAILER>()

        val faireSourceBrandOrder = testSetupHelper.createBrandOrder(
            retailerToken = retailerToken,
            brandToken = Token.generate(),
            isFaireSource = true,
        )
        val marketplaceBrandOrder = testSetupHelper.createBrandOrder(
            retailerToken = retailerToken,
            brandToken = Token.generate(),
        )

        transactor.callReplicaReadOnly { session ->
            val dbBrandOrders = session.createYawnCriteria(DbBrandOrderTable) { brandOrder ->
                addEq(brandOrder.cid.retailerToken, retailerToken)
            }.list().associateBy { it.token }

            assertThat(dbBrandOrders.getValue(faireSourceBrandOrder.token).isFaireSource).isTrue()
            assertThat(dbBrandOrders.getValue(faireSourceBrandOrder.token).creationReason).isEqualTo(NEW_ORDER)
            assertThat(dbBrandOrders.getValue(marketplaceBrandOrder.token).isFaireSource).isFalse()
        }
    }
}
