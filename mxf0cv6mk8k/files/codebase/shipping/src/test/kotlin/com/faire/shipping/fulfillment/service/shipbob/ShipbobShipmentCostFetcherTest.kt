package com.faire.shipping.fulfillment.service.shipbob

import com.faire.api.isBadRequest
import com.faire.api.isIllegalStateException
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.settings.FakeSettings
import com.faire.settings.FulfillmentSetting
import com.faire.settings.FulfillmentSetting.ENABLE_SHIPBOB_BATCH_TRANSACTIONS_QUERY_260820
import com.faire.shipping.fulfillment.jobs.ShipbobShipmentCost
import com.faire.shipping.fulfillment.jobs.ShipbobShipmentSurcharge
import com.faire.shipping.fulfillment.service.shipbob.ShipbobShipmentCostResolver.Resolution
import com.faire.vendor.shipbob.FakeShipbobServiceApi
import com.faire.vendor.shipbob.models.ShipbobSearchTransactionsRequest
import com.faire.vendor.shipbob.models.ShipbobTransaction
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPBOB)
internal class ShipbobShipmentCostFetcherTest {
    private val shipbobServiceApi = FakeShipbobServiceApi()
    private val shipbobTransactionsClient = mockk<ShipbobTransactionsClient>()
    private val settings = FakeSettings.create(definitions = setOf(FulfillmentSetting))
    private val clock = TestClock(DateTime(2026, 10, 24, 12, 0, 0, DateTimeZone.UTC))
    private lateinit var fetcher: ShipbobShipmentCostFetcher

    @BeforeEach
    fun setUp() {
        shipbobServiceApi.setSearchTransactionsPageSize(null)
        settings.writeSingleValue(ENABLE_SHIPBOB_BATCH_TRANSACTIONS_QUERY_260820, true)
        every {
            shipbobTransactionsClient.searchTransactions(any<ShipbobSearchTransactionsRequest>())
        } answers {
            shipbobServiceApi.searchTransactions(
                authorization = "",
                request = firstArg(),
                cursor = null,
            ).execute().body()!!
        }
        every {
            shipbobTransactionsClient.searchTransactions(any<String>())
        } answers {
            shipbobServiceApi.searchTransactions(
                authorization = "",
                request = ShipbobSearchTransactionsRequest(),
                cursor = firstArg(),
            ).execute().body()!!
        }
        fetcher = ShipbobShipmentCostFetcher(
            shipbobTransactionsClient = shipbobTransactionsClient,
            settings = settings,
            clock = clock,
        )
    }

    @Test
    fun `empty shipment ids return without settings or ShipBob lookup`() {
        assertThat(fetcher.fetchShipmentCosts(listOf())).isEmpty()
        assertThat(fetcher.fetchAvailableShipmentCosts(listOf())).isEmpty()
        assertThat(fetcher.fetchShipmentBilling(listOf())).isEmpty()
        assertThat(shipbobServiceApi.getSearchTransactionsCalls()).isEmpty()
    }

    @Test
    fun `batched fetch follows opaque next cursors via query parameter with an empty later body`() {
        shipbobServiceApi.setSearchTransactionsPageSize(1)

        shipbobServiceApi.addTransaction(shippingTransaction(shipmentId = 10, amount = 5.0))
        shipbobServiceApi.addTransaction(shippingTransaction(shipmentId = 20, amount = 8.75))
        shipbobServiceApi.addTransaction(shippingTransaction(shipmentId = 30, amount = 12.25))

        val costs = fetcher.fetchShipmentCosts(listOf(10, 20, 30))

        assertThat(costs).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                10 to cost(5.0),
                20 to cost(8.75),
                30 to cost(12.25),
            ),
        )

        val calls = shipbobServiceApi.getSearchTransactionsCalls()
        assertThat(calls).hasSize(3)
        with(calls[0]) {
            assertThat(cursor).isNull()
            assertThat(request.referenceIds).containsExactly("10", "20", "30")
            assertThat(request.pageSize).isEqualTo(ShipbobShipmentCostFetcher.TRANSACTIONS_PAGE_SIZE)
        }
        with(calls[1]) {
            assertThat(request).isEqualTo(ShipbobSearchTransactionsRequest())
            assertThat(cursor).isNotBlank()
            assertThat(cursor).doesNotContain("transactions:query")
            assertThat(cursor).contains("pageNumber")
        }
        with(calls[2]) {
            assertThat(request).isEqualTo(ShipbobSearchTransactionsRequest())
            assertThat(cursor).isNotBlank()
            assertThat(cursor).doesNotContain("transactions:query")
            assertThat(cursor).isNotEqualTo(calls[1].cursor)
        }
    }

    @Test
    fun `batched fetch queries the last 90 days up to now`() {
        shipbobServiceApi.addTransaction(shippingTransaction(shipmentId = 10, amount = 5.0))

        fetcher.fetchShipmentCosts(listOf(10))

        assertSingleCallQueriedLast90Days()
    }

    @Test
    fun `disabled setting queries the last 90 days up to now for each shipment`() {
        settings.writeSingleValue(ENABLE_SHIPBOB_BATCH_TRANSACTIONS_QUERY_260820, false)
        shipbobServiceApi.addTransaction(shippingTransaction(shipmentId = 10, amount = 5.0))

        assertThat(fetcher.fetchShipmentCostOrNull(10L)).isNotNull()

        assertSingleCallQueriedLast90Days()
    }

    @Test
    fun `batched fetchShipmentCosts returns 400 when any shipment is missing after the full batch`() {
        shipbobServiceApi.addTransaction(shippingTransaction(shipmentId = 20, amount = 8.75))

        assertThatThrownBy {
            fetcher.fetchShipmentCosts(listOf(10, 20))
        }.isBadRequest("Billing data not yet available for shipment 10")

        val calls = shipbobServiceApi.getSearchTransactionsCalls()
        assertThat(calls).hasSize(1)
        assertThat(calls.single().request.referenceIds).containsExactly("10", "20")
    }

    @Test
    fun `batched fetchAvailableShipmentCosts omits shipments with no billing data`() {
        shipbobServiceApi.addTransaction(shippingTransaction(shipmentId = 20, amount = 8.75))

        val costs = fetcher.fetchAvailableShipmentCosts(listOf(10L, 20L))

        assertThat(costs).containsExactlyEntriesOf(
            mapOf(20L to cost(8.75)),
        )
        assertThat(shipbobServiceApi.getSearchTransactionsCalls()).hasSize(1)
    }

    @Test
    fun `batched fetch throws when multiple shipping transactions exist for one shipment`() {
        shipbobServiceApi.addTransaction(shippingTransaction(shipmentId = 10, amount = 5.0, transactionId = "txn_10a"))
        shipbobServiceApi.addTransaction(shippingTransaction(shipmentId = 10, amount = 6.0, transactionId = "txn_10b"))

        assertThatThrownBy {
            fetcher.fetchShipmentCosts(listOf(10))
        }.isIllegalStateException(
            "Multiple shipping transactions found for shipment 10, count: 2",
        )
    }

    @Test
    fun `fetchShipmentBilling reports unusable billing without throwing`() {
        shipbobServiceApi.addTransaction(shippingTransaction(shipmentId = 10, amount = 5.0, transactionId = "txn_10a"))
        shipbobServiceApi.addTransaction(shippingTransaction(shipmentId = 10, amount = 6.0, transactionId = "txn_10b"))
        shipbobServiceApi.addTransaction(shippingTransaction(shipmentId = 20, amount = 8.75))

        val billing = fetcher.fetchShipmentBilling(listOf(10L, 20L, 30L))

        assertThat(billing).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                10L to Resolution.Unusable("Multiple shipping transactions found for shipment 10, count: 2"),
                20L to Resolution.Billed(cost(8.75)),
                30L to Resolution.Unbilled,
            ),
        )
        assertThat(shipbobServiceApi.getSearchTransactionsCalls()).hasSize(1)
    }

    @Test
    fun `fetchShipmentBilling queries each shipment when the batch query is off`() {
        settings.writeSingleValue(ENABLE_SHIPBOB_BATCH_TRANSACTIONS_QUERY_260820, false)
        shipbobServiceApi.addTransaction(shippingTransaction(shipmentId = 20, amount = 8.75))

        val billing = fetcher.fetchShipmentBilling(listOf(10L, 20L))

        assertThat(billing).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                10L to Resolution.Unbilled,
                20L to Resolution.Billed(cost(8.75)),
            ),
        )
        assertThat(shipbobServiceApi.getSearchTransactionsCalls().map { it.request.referenceIds })
            .containsExactly(listOf("10"), listOf("20"))
    }

    @Test
    fun `queries charges and refunds for the shipping and surcharge fees`() {
        shipbobServiceApi.addTransaction(shippingTransaction(shipmentId = 10, amount = 20.0))
        shipbobServiceApi.addTransaction(
            shippingTransaction(
                shipmentId = 10,
                amount = 0.8,
                transactionId = "fuel_10",
                transactionFee = "Outsourced Fuel Surcharge",
            ),
        )

        val costs = fetcher.fetchShipmentCosts(listOf(10))

        assertThat(costs).containsExactlyEntriesOf(
            mapOf(
                10 to cost(
                    amount = 20.0,
                    surcharges = listOf(ShipbobShipmentSurcharge(amount = 0.8, currencyCode = "USD")),
                ),
            ),
        )
        with(shipbobServiceApi.getSearchTransactionsCalls().single().request) {
            assertThat(transactionFees).containsExactly(
                "Shipping",
                "Outsourced Fuel Surcharge",
                "WMS - Fuel Surcharge",
                "Residential Surcharge",
                "Delivery Area Surcharge",
                "Dimensions Non-Standard Non-Compliance Fee",
                "Signature Required Surcharge",
                "Peak Season Surcharge",
            )
            assertThat(transactionTypes).containsExactly("Charge", "Refund")
        }
    }

    @Test
    fun `disabled setting queries one shipment per request without pagination`() {
        settings.writeSingleValue(ENABLE_SHIPBOB_BATCH_TRANSACTIONS_QUERY_260820, false)
        shipbobServiceApi.setSearchTransactionsPageSize(1)

        shipbobServiceApi.addTransaction(shippingTransaction(shipmentId = 10, amount = 5.0))
        shipbobServiceApi.addTransaction(shippingTransaction(shipmentId = 20, amount = 8.75))

        val costs = fetcher.fetchShipmentCosts(listOf(10, 20))

        assertThat(costs).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                10 to cost(5.0),
                20 to cost(8.75),
            ),
        )
        val calls = shipbobServiceApi.getSearchTransactionsCalls()
        assertThat(calls).hasSize(2)
        assertThat(calls.map { it.request.referenceIds })
            .containsExactly(listOf("10"), listOf("20"))
        assertThat(calls.map { it.cursor }).containsExactly(null, null)
        assertThat(calls.map { it.request.pageSize }).containsExactly(null, null)
    }

    @Test
    fun `a single-shipment lookup with more pages does not confirm the residential surcharge is missing`() {
        shipbobServiceApi.setSearchTransactionsPageSize(1)
        shipbobServiceApi.addTransaction(shippingTransaction(shipmentId = 10, amount = 5.0))
        shipbobServiceApi.addTransaction(
            shippingTransaction(
                shipmentId = 10,
                amount = 3.06,
                transactionId = "residential_10",
                transactionFee = "Residential Surcharge",
            ),
        )

        assertThat(fetcher.fetchShipmentCostOrNull(10))
            .isEqualTo(cost(5.0).copy(residentialSurchargeMissing = false))
    }

    @Test
    fun `disabled fetchAvailableShipmentCosts continues after missing shipment`() {
        settings.writeSingleValue(ENABLE_SHIPBOB_BATCH_TRANSACTIONS_QUERY_260820, false)
        shipbobServiceApi.addTransaction(shippingTransaction(shipmentId = 20, amount = 8.75))

        val costs = fetcher.fetchAvailableShipmentCosts(listOf(10L, 20L))

        assertThat(costs).containsExactlyEntriesOf(
            mapOf(20L to cost(8.75)),
        )
        val calls = shipbobServiceApi.getSearchTransactionsCalls()
        assertThat(calls).hasSize(2)
        assertThat(calls.map { it.request.referenceIds })
            .containsExactly(listOf("10"), listOf("20"))
    }

    @Test
    fun `disabled setting stops after missing first shipment without querying later ones`() {
        settings.writeSingleValue(ENABLE_SHIPBOB_BATCH_TRANSACTIONS_QUERY_260820, false)

        shipbobServiceApi.addTransaction(shippingTransaction(shipmentId = 20, amount = 8.75))

        assertThatThrownBy {
            fetcher.fetchShipmentCosts(listOf(10, 20))
        }.isBadRequest("Billing data not yet available for shipment 10")

        val calls = shipbobServiceApi.getSearchTransactionsCalls()
        assertThat(calls).hasSize(1)
        assertThat(calls.single().request.referenceIds).containsExactly("10")
    }

    @Test
    fun `disabled setting queries duplicate shipment ids sequentially`() {
        settings.writeSingleValue(ENABLE_SHIPBOB_BATCH_TRANSACTIONS_QUERY_260820, false)

        shipbobServiceApi.addTransaction(shippingTransaction(shipmentId = 10, amount = 5.0))

        val costs = fetcher.fetchShipmentCosts(listOf(10, 10))

        assertThat(costs).containsEntry(10, cost(5.0))
        assertThat(shipbobServiceApi.getSearchTransactionsCalls()).hasSize(2)
        assertThat(shipbobServiceApi.getSearchTransactionsCalls().map { it.request.referenceIds })
            .containsExactly(listOf("10"), listOf("10"))
    }

    private fun cost(amount: Double, surcharges: List<ShipbobShipmentSurcharge> = listOf()): ShipbobShipmentCost =
        ShipbobShipmentCost(
            amount = amount,
            currencyCode = "USD",
            surcharges = surcharges,
            residentialSurchargeMissing = true,
        )

    private fun assertSingleCallQueriedLast90Days() {
        with(shipbobServiceApi.getSearchTransactionsCalls().single().request) {
            assertThat(fromDate).isEqualTo("2026-07-26T12:00:00.000Z")
            assertThat(toDate).isEqualTo("2026-10-24T12:00:00.000Z")
        }
    }

    private fun shippingTransaction(
        shipmentId: Int,
        amount: Double,
        transactionId: String = "txn_$shipmentId",
        transactionFee: String = "Shipping",
    ): ShipbobTransaction {
        return ShipbobTransaction(
            transactionId = transactionId,
            amount = amount,
            currencyCode = "USD",
            referenceId = shipmentId.toString(),
            referenceType = "Shipment",
            transactionFee = transactionFee,
            transactionType = "Charge",
            chargeDate = null,
            invoiceDate = null,
            invoiceId = null,
            invoiceType = null,
            invoicedStatus = null,
            fulfillmentCenter = null,
            additionalDetails = null,
            taxes = null,
        )
    }
}
