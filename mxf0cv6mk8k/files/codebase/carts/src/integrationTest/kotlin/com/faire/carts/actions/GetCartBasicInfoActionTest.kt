package com.faire.carts.actions

import com.faire.brands.BrandEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.persistence.DbRetailerTable
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.BrandBuilder
import com.faire.carts.test.ProductBuilder
import com.faire.carts.test.TestSetupProduct
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.carts.UpdateCartRequestV2
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class GetCartBasicInfoActionTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: Clock

    lateinit var retailerUserTester: RetailerUserTester
    lateinit var brand: BrandEvent
    lateinit var product: TestSetupProduct

    @BeforeEach
    fun setup() {
        retailerUserTester = retailerUserTesterFactory.create()
        brand = brandBuilderProvider.get()
            .setAllowsScheduledOrders(true)
            .build()
        product = productBuilderProvider.get()
            .build(brand)
    }

    @Test
    fun `with single brand`() {
        val scheduledOrderDates = mutableMapOf<String, Long>()
        val thirtyDaysAhead = clock.currentDateTime().plusDays(30).millis
        scheduledOrderDates[brand.token.id] = thirtyDaysAhead

        retailerUserTester.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    UpdateCartRequestV2.CartItemForUpdate(
                        productOptionToken = product.options.first().token.id,
                        quantity = 1L,
                    ),
                ),
                requestedShipDates = scheduledOrderDates,
            ),
        )

        with(retailerUserTester.getCartBasicInfo()) {
            assertThat(token).isEqualTo(retailerUserTester.cartToken.id)
            assertThat(retailerToken).isEqualTo(retailerUserTester.retailerToken.id)
            assertThat(active).isTrue()
            assertThat(requestedShipDates).isEqualTo(mapOf(brand.token.id to thirtyDaysAhead))
            assertThat(isForPurchaseOrder).isFalse()
            assertThat(version).isEqualTo(0L)
        }
    }

    @Test
    fun `with multiple brands and nullable request ship dates`() {
        val brand2 = brandBuilderProvider.get()
            .build()
        val product2 = productBuilderProvider.get()
            .build(brand2)

        val scheduledOrderDates = mutableMapOf<String, Long>()
        val thirtyDaysAhead = clock.currentDateTime().plusDays(30).millis
        scheduledOrderDates[brand.token.id] = thirtyDaysAhead

        retailerUserTester.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    UpdateCartRequestV2.CartItemForUpdate(
                        productOptionToken = product.options.first().token.id,
                        quantity = 1L,
                    ),
                    UpdateCartRequestV2.CartItemForUpdate(
                        productOptionToken = product2.options.first().token.id,
                        quantity = 1L,
                    ),
                ),
                requestedShipDates = scheduledOrderDates,
            ),
        )

        with(retailerUserTester.getCartBasicInfo()) {
            assertThat(token).isEqualTo(retailerUserTester.cartToken.id)
            assertThat(retailerToken).isEqualTo(retailerUserTester.retailerToken.id)
            assertThat(active).isTrue()
            assertThat(requestedShipDates).isEqualTo(mapOf(brand.token.id to thirtyDaysAhead))
            assertThat(isForPurchaseOrder).isFalse()
            assertThat(version).isEqualTo(0L)
        }
    }

    @Test
    @RunJobs
    fun `get cart basic info with retailer not yet replicated`() {
        // delete recently created retailer user tester from database using transactor and the retailerToken
        transactor.callPrimary { session ->
            val retailer = session.createYawnCriteria(DbRetailerTable) { retailers ->
                addEq(retailers.token, retailerUserTester.retailerToken)
            }
                .uniqueResult()!!
            session.delete(retailer)
        }

        with(retailerUserTester.getCartBasicInfo()) {
            assertThat(token).isEqualTo(retailerUserTester.cartToken.id)
        }
    }
}
