package com.faire.shipping.fulfillment.service.shipbob

import com.faire.common.RedactedString
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.secret_config_vars.BackendSecretConfigKey
import com.faire.secret_config_vars.SecretConfigVars
import com.faire.vendor.shipbob.FakeShipbobServiceApi
import com.faire.vendor.shipbob.models.ShipbobSearchTransactionsRequest
import com.faire.vendor.shipbob.models.ShipbobTransaction
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPBOB)
internal class ShipbobTransactionsClientTest {
    private val shipbobServiceApi = FakeShipbobServiceApi()
    private val secretConfigVars = mockk<SecretConfigVars>()
    private val shipbobTransactionsClient = ShipbobTransactionsClient(
        shipbobServiceApi = shipbobServiceApi,
        shipbobAuthorizationResolver = ShipbobAuthorizationResolver(
            fulfillmentAuthenticationService = mockk(),
            secretConfigVars = secretConfigVars,
        ),
    )

    @BeforeEach
    fun setup() {
        every {
            secretConfigVars.getSecretOrThrow(BackendSecretConfigKey.SHIPBOB_PAT_TOKEN)
        } returns RedactedString("test-pat-token")
    }

    @Test
    fun `searchTransactions returns transactions filtered by referenceIds`() {
        // Given - Transactions in the fake API
        shipbobServiceApi.addTransaction(createTransaction("txn-1", "ref-123"))
        shipbobServiceApi.addTransaction(createTransaction("txn-2", "ref-456"))
        shipbobServiceApi.addTransaction(createTransaction("txn-3", "ref-789"))

        val response = shipbobTransactionsClient.searchTransactions(
            request = ShipbobSearchTransactionsRequest(
                referenceIds = listOf("ref-123", "ref-789"),
            ),
        )

        with(response) {
            assertThat(items).hasSize(2)
            assertThat(items!!.map { it.transactionId }).containsExactlyInAnyOrder("txn-1", "txn-3")
        }
    }

    @Test
    fun `searchTransactions paginates via opaque Cursor with an empty later request body`() {
        shipbobServiceApi.addTransaction(createTransaction("txn-1", "ref-1"))
        shipbobServiceApi.addTransaction(createTransaction("txn-2", "ref-2"))
        shipbobServiceApi.addTransaction(createTransaction("txn-3", "ref-3"))

        val firstPageRequest = ShipbobSearchTransactionsRequest(pageSize = 1)
        val firstPage = shipbobTransactionsClient.searchTransactions(request = firstPageRequest)
        val firstPageNext = firstPage.next!!
        assertThat(firstPage.items!!.map { it.transactionId }).containsExactly("txn-1")
        assertThat(firstPageNext).isNotBlank().doesNotContain("transactions:query")

        val secondPage = shipbobTransactionsClient.searchTransactions(cursor = firstPageNext)
        assertThat(secondPage.items!!.map { it.transactionId }).containsExactly("txn-2")
        assertThat(secondPage.next).isNotBlank()

        val recordedCalls = shipbobServiceApi.getSearchTransactionsCalls()
        assertThat(recordedCalls).hasSize(2)
        with(recordedCalls[0]) {
            assertThat(request).isEqualTo(firstPageRequest)
            assertThat(cursor).isNull()
        }
        with(recordedCalls[1]) {
            assertThat(request).isEqualTo(ShipbobSearchTransactionsRequest())
            assertThat(cursor).isEqualTo(firstPageNext)
        }
    }

    private fun createTransaction(transactionId: String, referenceId: String): ShipbobTransaction {
        return ShipbobTransaction(
            transactionId = transactionId,
            amount = 10.0,
            chargeDate = "2025-01-01",
            invoiceDate = null,
            invoiceId = null,
            invoiceType = "Shipping",
            invoicedStatus = false,
            currencyCode = "USD",
            fulfillmentCenter = "Test FC",
            referenceId = referenceId,
            referenceType = "Shipment",
            transactionFee = "Shipping",
            transactionType = "Charge",
            additionalDetails = null,
            taxes = null,
        )
    }
}
