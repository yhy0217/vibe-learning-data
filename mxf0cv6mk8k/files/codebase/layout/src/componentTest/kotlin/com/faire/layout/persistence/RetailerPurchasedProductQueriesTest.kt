package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.toDateTime
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LayoutEntitiesModule
import com.faire.layout.LayoutIndexSuppressionsTestModule
import com.faire.orders.events.OrderItemEvent
import com.faire.persistence.FairePersistenceTestRule
import com.faire.persistence.TestCockroachDbModule
import com.faire.persistence.Transactor
import com.faire.proto.data.OrderItem
import com.faire.session.TestWriteModeAdjudicatorModule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.Rule
import org.junit.Test
import java.sql.Timestamp

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class RetailerPurchasedProductQueriesTest {
    @get:Rule
    val rule = FairePersistenceTestRule.Builder()
        .withoutMysqlModule()
        .withNoDisplayableEntityFinderBinding()
        .extraModules(
            // Layout has no H2 migrations; its baseline and STORING indexes require CockroachDB.
            TestCockroachDbModule(serviceName = "layout"),
            LayoutEntitiesModule,
            TestWriteModeAdjudicatorModule,
            LayoutIndexSuppressionsTestModule,
        )
        .build()

    @Inject
    private lateinit var transactor: Transactor

    private val retailer = Token.generate<RETAILER>()
    private val brand = Token.generate<BRAND>()

    @Test
    fun `legacy null purchase state cannot move the journey anchor`() {
        transactor.callPrimary { session ->
            session.doWork { connection ->
                connection.prepareStatement(
                    """
                        INSERT INTO retailer_purchased_products
                            (retailer_token, product_token, brand_token, last_ordered_at)
                        VALUES (?, ?, ?, ?)
                    """.trimIndent(),
                ).use { statement ->
                    statement.setString(1, retailer.id)
                    statement.setString(2, Token.generate<PRODUCT>().id)
                    statement.setString(3, brand.id)
                    statement.setTimestamp(4, Timestamp(9000L))
                    statement.executeUpdate()
                }
            }
        }

        with(read()) {
            assertThat(hasOrdered).isFalse()
            assertThat(anchor).isNull()
        }
    }

    @Test
    fun `empty and pending-only history is new to brand`() {
        assertThat(read().hasOrdered).isFalse()
        seed(state = OrderItem.State.WAITING_ON_ORDER, at = 1000L.toDateTime())

        with(read()) {
            assertThat(hasOrdered).isFalse()
            assertThat(anchor).isNull()
        }
    }

    @Test
    fun `ordered history uses the maximum ordered timestamp`() {
        seed(state = OrderItem.State.SHIPPED, at = 1000L.toDateTime())
        seed(state = OrderItem.State.DELIVERED, at = 2000L.toDateTime())
        seed(state = OrderItem.State.WAITING_ON_ORDER, at = 3000L.toDateTime())

        with(read()) {
            assertThat(hasOrdered).isTrue()
            assertThat(anchor).isEqualTo(2000L.toDateTime())
        }
    }

    @Test
    fun `pending rows retain historical ordered timestamps in the anchor`() {
        seed(state = OrderItem.State.SHIPPED, at = 1000L.toDateTime())
        seed(
            state = OrderItem.State.WAITING_ON_ORDER,
            at = 3000L.toDateTime(),
            retainedOrderedAt = 2000L.toDateTime(),
        )

        with(read()) {
            assertThat(hasOrdered).isTrue()
            assertThat(anchor).isEqualTo(2000L.toDateTime())
        }
    }

    @Test
    fun `purchase history is scoped to retailer and brand`() {
        seed(state = OrderItem.State.DELIVERED, at = 2000L.toDateTime(), retailerToken = Token.generate())
        seed(state = OrderItem.State.DELIVERED, at = 3000L.toDateTime(), brandToken = Token.generate())

        with(read()) {
            assertThat(hasOrdered).isFalse()
            assertThat(anchor).isNull()
        }
    }

    private fun read(): RetailerPurchasedProductQueries.BrandJourneyRow {
        return transactor.callPrimaryReadOnly {
            RetailerPurchasedProductQueries.findBrandJourneyRowByRetailerAndBrand(it, retailer, brand)
        }
    }

    private fun seed(
        state: OrderItem.State,
        at: DateTime,
        retailerToken: Token<RETAILER> = retailer,
        brandToken: Token<BRAND> = brand,
        retainedOrderedAt: DateTime? = null,
    ) {
        transactor.callPrimary { session ->
            val dbPurchase = DbRetailerPurchasedProduct(
                OrderItemEvent(
                    token = Token.generate(),
                    productToken = Token.generate<PRODUCT>(),
                    productOptionToken = Token.generate(),
                    retailerToken = retailerToken,
                    brandToken = brandToken,
                    brandOrderToken = Token.generate(),
                    productCollectionToken = null,
                    quantity = 1,
                    state = state,
                    type = OrderItem.Type.PRODUCT,
                    version = 1,
                    createdAt = at,
                    updatedAt = at,
                    brandPriceMinor = 100,
                    brandCurrency = "USD",
                ),
            )
            if (retainedOrderedAt != null) dbPurchase.lastOrderedAt = retainedOrderedAt
            session.save(dbPurchase)
        }
    }
}
