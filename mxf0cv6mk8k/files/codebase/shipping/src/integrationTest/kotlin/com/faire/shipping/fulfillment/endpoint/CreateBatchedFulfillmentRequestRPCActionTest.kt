package com.faire.shipping.fulfillment.endpoint

import com.faire.api.isBadRequest
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.FaireMoney
import com.faire.shipping.TestShippingCrdbAppModule
import com.faire.shipping.backend_views.ShippingAddressSeeder
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentProductVendorMatches
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentRequestTable
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentRequestQueries
import com.faire.shipping.proto.CreateBatchedFulfillmentRequestRpcRequest
import com.faire.shipping.proto.FulfillmentItem
import com.faire.shipping.proto.FulfillmentRequest.PushStatus
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

private const val VENDOR_PRODUCT_ID = "123"
private const val VENDOR_INVENTORY_ID = "456"
private const val ORDER_AMOUNT_CENTS = 15000L
private const val ITEM_QUANTITY = 3L

@MiskTest(startService = true)
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class CreateBatchedFulfillmentRequestRPCActionTest {
    @MiskTestModule
    private val module = TestShippingCrdbAppModule()

    @Inject
    private lateinit var action: CreateBatchedFulfillmentRequestRPCAction

    @Inject
    @CrdbDefaultCustom
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var shippingAddressSeeder: ShippingAddressSeeder

    @Inject
    private lateinit var dbFulfillmentProductVendorMatchesFactory: DbFulfillmentProductVendorMatches.Factory

    @Test
    fun `persists a NOT_PUSHED fulfillment request referenced by fulfillment order`() {
        val fulfillmentOrderToken = Token.generate<TokenType.FULFILLMENT_ORDER>()
        val productOptionToken = Token.generate<TokenType.PRODUCT_OPTION>()
        transactor.callPrimary { session ->
            dbFulfillmentProductVendorMatchesFactory.create(
                session = session,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                productToken = Token.generate<TokenType.PRODUCT>(),
                productOptionToken = productOptionToken,
                vendorProductId = VENDOR_PRODUCT_ID,
                vendorInventoryId = VENDOR_INVENTORY_ID,
                syncedAt = clock.currentDateTime(),
            )
        }
        val request = CreateBatchedFulfillmentRequestRpcRequest(
            fulfillmentOrderToken = fulfillmentOrderToken.id,
            startFulfillmentAt = clock.currentTimeMillis(),
            totalOrderValue = FaireMoney(
                amountCents = ORDER_AMOUNT_CENTS,
                currency = "USD",
            ),
            fulfillmentItems = listOf(
                FulfillmentItem(
                    productOptionToken = productOptionToken.id,
                    quantity = ITEM_QUANTITY,
                ),
            ),
            shippingAddressToken = shippingAddressSeeder.create().id,
            sourceOrderReferenceId = fulfillmentOrderToken.id,
        )

        actionScopedRequestInformationProvider.enteringActionScope {
            action.CreateBatchedFulfillmentRequest(request)
        }

        transactor.callPrimaryReadOnly { session ->
            val rows = session.createYawnCriteria(DbFulfillmentRequestTable) { fulfillmentRequest ->
                addEq(fulfillmentRequest.fulfillmentOrderToken, fulfillmentOrderToken)
            }.list()
            assertThat(rows).hasSize(1)
            val persistedRequest = rows.single()
            assertThat(persistedRequest.fulfillmentOrderToken).isEqualTo(fulfillmentOrderToken)
            with(persistedRequest) {
                assertThat(sourceOrderReferenceId).isEqualTo(fulfillmentOrderToken.id)
                assertThat(pushStatus).isEqualTo(PushStatus.NOT_PUSHED)
            }
            val items = persistedRequest.getFulfillmentRequestItems()
            assertThat(items).hasSize(1)
            assertThat(items.single().fulfillmentQuantity).isEqualTo(ITEM_QUANTITY)
        }
    }

    @Test
    fun `rejects sourceOrderReferenceId that does not equal fulfillmentOrderToken`() {
        val fulfillmentOrderToken = Token.generate<TokenType.FULFILLMENT_ORDER>()
        val productOptionToken = Token.generate<TokenType.PRODUCT_OPTION>()
        transactor.callPrimary { session ->
            dbFulfillmentProductVendorMatchesFactory.create(
                session = session,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                productToken = Token.generate<TokenType.PRODUCT>(),
                productOptionToken = productOptionToken,
                vendorProductId = VENDOR_PRODUCT_ID,
                vendorInventoryId = VENDOR_INVENTORY_ID,
                syncedAt = clock.currentDateTime(),
            )
        }
        val request = CreateBatchedFulfillmentRequestRpcRequest(
            fulfillmentOrderToken = fulfillmentOrderToken.id,
            startFulfillmentAt = clock.currentTimeMillis(),
            totalOrderValue = FaireMoney(
                amountCents = ORDER_AMOUNT_CENTS,
                currency = "USD",
            ),
            fulfillmentItems = listOf(
                FulfillmentItem(
                    productOptionToken = productOptionToken.id,
                    quantity = ITEM_QUANTITY,
                ),
            ),
            shippingAddressToken = shippingAddressSeeder.create().id,
            sourceOrderReferenceId = Token.generate<TokenType.BRAND_ORDER>().id,
        )

        assertThatThrownBy {
            actionScopedRequestInformationProvider.enteringActionScope {
                action.CreateBatchedFulfillmentRequest(request)
            }
        }.isBadRequest("sourceOrderReferenceId must equal fulfillmentOrderToken for batched requests")

        transactor.callPrimaryReadOnly { session ->
            assertThat(
                FulfillmentRequestQueries.existsByFulfillmentOrderToken(session, fulfillmentOrderToken),
            ).isFalse()
        }
    }
}
