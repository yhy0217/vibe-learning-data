package com.faire.shipments.event_consumers

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.RETAILER
import com.faire.common.toDateTime
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.orders.events.BrandOrderEvent
import com.faire.persistence.CrdbReadWrite
import com.faire.persistence.FaireCockroachDbPersistenceTestRule
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.BrandOrder
import com.faire.session.TestWriteModeAdjudicatorModule
import com.faire.shipments.ShippingAppName.SHIPPING_CRDB_MIGRATION_PATH
import com.faire.shipments.ShippingCrdbSchemaSuppressionsModule
import com.faire.shipping.persistence.ShippingCrdbReplicationEntitiesModule
import com.faire.shipping.persistence.entities.DbShippingBrandOrder
import com.faire.shipping.persistence.entities.DbShippingBrandOrderTable
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

private val EVENT_CREATED_AT = 1_700_000_000_000L.toDateTime()

@TagProductArea(ProductArea.SHIPPING)
internal class ShippingBrandOrderBatchReplicatedEntityEventConsumerTest : DbShippingBrandOrderConsumerTestSupport() {
    @get:Rule
    val rule: FaireTestRule = FaireCockroachDbPersistenceTestRule.Builder()
        .withMigrationResourcePath(SHIPPING_CRDB_MIGRATION_PATH)
        .extraModules(
            ShippingCrdbReplicationEntitiesModule,
            ShippingCrdbSchemaSuppressionsModule,
            TestWriteModeAdjudicatorModule,
        )
        .build()

    @Inject
    private lateinit var consumer: ShippingBrandOrderBatchReplicatedEntityEventConsumer

    @Inject
    @CrdbReadWrite
    override lateinit var transactor: Transactor

    @Test
    fun `consumeBatch writes a new brand order to the shipping CRDB table`() {
        val orderToken = Token.generate<BRAND_ORDER>()
        val orderBrandToken = Token.generate<BRAND>()

        consumer.consumeBatch(
            listOf(
                brandOrderEvent(
                    token = orderToken,
                    brandToken = orderBrandToken,
                    version = 1,
                    state = BrandOrder.State.PROCESSING,
                ),
            ),
        )

        with(load(orderToken)) {
            assertThat(token).isEqualTo(orderToken)
            assertThat(brandToken).isEqualTo(orderBrandToken)
            assertThat(state).isEqualTo(BrandOrder.State.PROCESSING)
            assertThat(sourceVersion).isEqualTo(1L)
        }
    }

    @Test
    fun `consumeBatch updates the existing row when a higher version event arrives`() {
        val token = Token.generate<BRAND_ORDER>()
        val brandToken = Token.generate<BRAND>()
        consumer.consumeBatch(
            listOf(
                brandOrderEvent(
                    token = token,
                    brandToken = brandToken,
                    version = 1,
                    state = BrandOrder.State.PROCESSING,
                ),
            ),
        )

        consumer.consumeBatch(
            listOf(
                brandOrderEvent(
                    token = token,
                    brandToken = brandToken,
                    version = 2,
                    state = BrandOrder.State.SHIPPED,
                ),
            ),
        )

        with(load(token)) {
            assertThat(state).isEqualTo(BrandOrder.State.SHIPPED)
            assertThat(sourceVersion).isEqualTo(2L)
        }
    }

    @Test
    fun `consumeBatch ignores a stale event with a lower version than the stored row`() {
        val token = Token.generate<BRAND_ORDER>()
        val brandToken = Token.generate<BRAND>()
        consumer.consumeBatch(
            listOf(
                brandOrderEvent(
                    token = token,
                    brandToken = brandToken,
                    version = 2,
                    state = BrandOrder.State.SHIPPED,
                ),
            ),
        )

        consumer.consumeBatch(
            listOf(
                brandOrderEvent(
                    token = token,
                    brandToken = brandToken,
                    version = 1,
                    state = BrandOrder.State.PROCESSING,
                ),
            ),
        )

        with(load(token)) {
            assertThat(state).isEqualTo(BrandOrder.State.SHIPPED)
            assertThat(sourceVersion).isEqualTo(2L)
        }
    }

    private fun brandOrderEvent(
        token: Token<BRAND_ORDER>,
        brandToken: Token<BRAND>,
        version: Long,
        state: BrandOrder.State,
    ): BrandOrderEvent {
        return BrandOrderEvent(
            token = token,
            retailerToken = Token.generate<RETAILER>(),
            brandToken = brandToken,
            state = state,
            items = listOf(),
            isPurchaseOrder = false,
            isSampleOrder = false,
            isElevateOrder = false,
            version = version,
            createdAt = EVENT_CREATED_AT,
            updatedAt = EVENT_CREATED_AT,
            brandContactedAt = null,
            shippedAt = null,
            isInvoiceOrder = false,
            shippingAddressCountry = Country.USA,
            shipFromCountry = Country.USA,
            brandDiscounts = listOf(),
            deliveredAt = null,
            fulfilledBy = BrandOrder.FulfilledBy.BRAND,
        )
    }
}

internal abstract class DbShippingBrandOrderConsumerTestSupport {
    protected abstract val transactor: Transactor

    protected fun load(token: Token<BRAND_ORDER>): DbShippingBrandOrder =
        transactor.callPrimaryReadOnly { fetch(it, token) }

    private fun fetch(session: ReadSession, token: Token<BRAND_ORDER>): DbShippingBrandOrder {
        return session.createYawnCriteria(DbShippingBrandOrderTable) {
            addEq(it.token, token)
        }.uniqueResult()!!
    }
}
