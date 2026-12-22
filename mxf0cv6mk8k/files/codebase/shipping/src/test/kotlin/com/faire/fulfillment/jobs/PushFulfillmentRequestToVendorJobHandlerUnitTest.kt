@file:Suppress("MustHaveTypedSessionWithDbEntity")

package com.faire.fulfillment.jobs

import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.FULFILLMENT_ORDER
import com.faire.common.TokenType.FULFILLMENT_PRODUCT_VENDOR_MATCHES
import com.faire.common.TokenType.FULFILLMENT_REQUEST
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.cache.WireAdapter
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.KReadOnlySessionCall
import com.faire.persistence.KSessionCall
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.resilience.Resilience
import com.faire.resilience.Retry
import com.faire.shipments.backend_views.ShippingAddressQueries
import com.faire.shipping.fulfillment.jobs.PushFulfillmentRequestToVendorJob
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentProductVendorMatches
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentRequest
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentRequestItem
import com.faire.shipping.fulfillment.persistence.entities.PrepackRecipe
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentProductVendorMatchesQueries
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentRequestQueries
import com.faire.shipping.fulfillment.service.FaireAccount
import com.faire.shipping.fulfillment.service.FulfillmentCreateOrderRequest
import com.faire.shipping.fulfillment.service.FulfillmentCreateOrderResponse
import com.faire.shipping.fulfillment.service.FulfillmentCredentialContext
import com.faire.shipping.fulfillment.service.FulfillmentCredentialContext.ParentAccount
import com.faire.shipping.fulfillment.service.FulfillmentSyncSettingsService
import com.faire.shipping.fulfillment.service.FulfillmentVendorClient
import com.faire.shipping.proto.FulfillmentItem.FulfillmentRequestItemType
import com.faire.shipping.proto.FulfillmentRequest.PushStatus
import com.faire.users.DbShippingAddressView
import io.mockk.Called
import io.mockk.confirmVerified
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.slot
import io.mockk.unmockkObject
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatIllegalStateException
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val EXTERNAL_ORDER_ID = "ext-123"

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class PushFulfillmentRequestToVendorJobHandlerUnitTest {
    private val transactor = mockk<Transactor>()
    private val fulfillmentVendorClient = mockk<FulfillmentVendorClient>()
    private val catalogsServiceClient = mockk<CatalogsServiceClient>()
    private val fulfillmentSyncSettingsService = mockk<FulfillmentSyncSettingsService>()
    private val resilience = mockk<Resilience>(relaxed = true)
    private val wireAdapter = mockk<WireAdapter>()
    private val clock = mockk<Clock>(relaxed = true)
    private val retry = mockk<Retry>()

    private lateinit var handler: PushFulfillmentRequestToVendorJobHandler

    @BeforeEach
    fun setup() {
        every { transactor.callReplicaReadOnly(any<KReadOnlySessionCall<Any>>()) } answers {
            val block = firstArg<KReadOnlySessionCall<Any>>()
            block.invoke(mockk(relaxed = true))
        }
        every { transactor.callPrimary(any(), any<KSessionCall<Any>>()) } answers {
            val session = mockk<WriteSession>(relaxed = true)
            every { session.update(any<DbFulfillmentRequest>()) } answers { firstArg() }
            every { session.save(any<DbFulfillmentRequest>()) } answers { firstArg() }
            secondArg<KSessionCall<Any>>().invoke(session)
        }
        every { resilience.retry(maxAttempts = 3, initialIntervalMs = 1000L) } returns retry
        every { retry.execute<FulfillmentCreateOrderResponse>(any(), any()) } answers {
            secondArg<() -> FulfillmentCreateOrderResponse>().invoke()
        }

        mockkObject(FulfillmentRequestQueries)
        mockkObject(FulfillmentProductVendorMatchesQueries)
        mockkObject(ShippingAddressQueries)
        every { ShippingAddressQueries.findByToken(any(), any<Token<ADDRESS>>()) } returns mockk(relaxed = true)
        every { wireAdapter.toWire(any<DbShippingAddressView>()) } returns mockk(relaxed = true)

        handler = PushFulfillmentRequestToVendorJobHandler(
            transactor = transactor,
            fulfillmentVendorClient = fulfillmentVendorClient,
            catalogsServiceClient = catalogsServiceClient,
            fulfillmentSyncSettingsService = fulfillmentSyncSettingsService,
            resilience = resilience,
            wireAdapter = wireAdapter,
            clock = clock,
        )
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(FulfillmentRequestQueries)
        unmockkObject(FulfillmentProductVendorMatchesQueries)
        unmockkObject(ShippingAddressQueries)
    }

    @Test
    fun `skips fulfillment request in CANCELED push status`() {
        val fulfillmentRequestToken = Token.generate<FULFILLMENT_REQUEST>()
        val dbFulfillmentRequest = stubDbFulfillmentRequest(
            fulfillmentRequestToken = fulfillmentRequestToken,
            pushStatus = PushStatus.CANCELED,
        )

        every { FulfillmentRequestQueries.findByToken(any(), fulfillmentRequestToken) } returns dbFulfillmentRequest

        val result = handler.handle(PushFulfillmentRequestToVendorJob(fulfillmentRequestToken))

        with(result) {
            assertThat(state).isEqualTo(RunState.SKIPPED)
            assertThat(message).isEqualTo("Fulfillment request is CANCELED")
        }

        verifyVendorAndDependenciesNotCalled()
    }

    @Test
    fun `skips fulfillment request in PUSHED push status`() {
        val fulfillmentRequestToken = Token.generate<FULFILLMENT_REQUEST>()
        val dbFulfillmentRequest = stubDbFulfillmentRequest(
            fulfillmentRequestToken = fulfillmentRequestToken,
            pushStatus = PushStatus.PUSHED,
        )

        every { FulfillmentRequestQueries.findByToken(any(), fulfillmentRequestToken) } returns dbFulfillmentRequest

        val result = handler.handle(PushFulfillmentRequestToVendorJob(fulfillmentRequestToken))

        with(result) {
            assertThat(state).isEqualTo(RunState.SKIPPED)
            assertThat(message).isEqualTo("Request already pushed")
        }

        verifyVendorAndDependenciesNotCalled()
    }

    @Test
    fun `pushes fulfillment-order-referenced request via parent account without brand lookup`() {
        val fulfillmentOrderToken = Token.generate<FULFILLMENT_ORDER>()
        val fulfillmentRequestToken = Token.generate<FULFILLMENT_REQUEST>()
        val dbReplicaFulfillmentRequest = stubDbFulfillmentRequest(
            fulfillmentRequestToken = fulfillmentRequestToken,
            fulfillmentOrderToken = fulfillmentOrderToken,
            pushStatus = PushStatus.NOT_PUSHED,
            sourceOrderReferenceId = fulfillmentOrderToken.id,
        )
        val dbPrimaryFulfillmentRequest = stubDbFulfillmentRequest(
            fulfillmentRequestToken = fulfillmentRequestToken,
            fulfillmentOrderToken = fulfillmentOrderToken,
            pushStatus = PushStatus.NOT_PUSHED,
            sourceOrderReferenceId = fulfillmentOrderToken.id,
        )

        every { FulfillmentRequestQueries.findByToken(any(), fulfillmentRequestToken) } returns dbReplicaFulfillmentRequest
        every {
            FulfillmentRequestQueries.findByTokenForUpdate(any(), fulfillmentRequestToken)
        } returns dbPrimaryFulfillmentRequest
        every { fulfillmentVendorClient.createOrder(any(), any()) } returns FulfillmentCreateOrderResponse(
            externalOrderId = EXTERNAL_ORDER_ID,
        )

        val result = handler.handle(PushFulfillmentRequestToVendorJob(fulfillmentRequestToken))

        assertThat(result.state).isEqualTo(RunState.DONE)

        val credentialSlot = slot<FulfillmentCredentialContext>()
        verify(exactly = 1) {
            fulfillmentVendorClient.createOrder(capture(credentialSlot), any())
        }
        assertThat(credentialSlot.captured).isEqualTo(ParentAccount(FaireAccount.SHIPBOB))
    }

    @Test
    fun `throws when sourceOrderReferenceId references a different fulfillment order`() {
        val fulfillmentOrderToken = Token.generate<FULFILLMENT_ORDER>()
        val otherFulfillmentOrderToken = Token.generate<FULFILLMENT_ORDER>()
        val fulfillmentRequestToken = Token.generate<FULFILLMENT_REQUEST>()
        val dbFulfillmentRequest = stubDbFulfillmentRequest(
            fulfillmentRequestToken = fulfillmentRequestToken,
            fulfillmentOrderToken = fulfillmentOrderToken,
            pushStatus = PushStatus.NOT_PUSHED,
            sourceOrderReferenceId = otherFulfillmentOrderToken.id,
        )

        every { FulfillmentRequestQueries.findByToken(any(), fulfillmentRequestToken) } returns dbFulfillmentRequest

        assertThatThrownBy { handler.handle(PushFulfillmentRequestToVendorJob(fulfillmentRequestToken)) }
            .isInstanceOf(IllegalStateException::class.java)
            .hasMessage(
                "Fulfillment request ${fulfillmentRequestToken.id} belongs to fulfillment order " +
                    "${fulfillmentOrderToken.id} but its sourceOrderReferenceId references a " +
                    "different fulfillment order ${otherFulfillmentOrderToken.id}",
            )

        verifyVendorAndDependenciesNotCalled()
    }

    @Test
    fun `pushes soft-deleted prepack vendor match`() {
        val fulfillmentOrderToken = Token.generate<FULFILLMENT_ORDER>()
        val fulfillmentRequestToken = Token.generate<FULFILLMENT_REQUEST>()
        val productToken = Token.generate<PRODUCT>()
        val packMatchToken = Token.generate<FULFILLMENT_PRODUCT_VENDOR_MATCHES>()
        val dbPackItem = mockk<DbFulfillmentRequestItem>(relaxed = true) {
            every { fulfillmentProductVendorMatchToken } returns packMatchToken
            every { fulfillmentQuantity } returns 1L
            every { itemType } returns FulfillmentRequestItemType.REGULAR
        }
        val dbReplicaFulfillmentRequest = stubDbFulfillmentRequest(
            fulfillmentRequestToken = fulfillmentRequestToken,
            fulfillmentOrderToken = fulfillmentOrderToken,
            pushStatus = PushStatus.NOT_PUSHED,
            sourceOrderReferenceId = fulfillmentOrderToken.id,
            items = listOf(dbPackItem),
        )
        val dbPrimaryFulfillmentRequest = stubDbFulfillmentRequest(
            fulfillmentRequestToken = fulfillmentRequestToken,
            fulfillmentOrderToken = fulfillmentOrderToken,
            pushStatus = PushStatus.NOT_PUSHED,
            sourceOrderReferenceId = fulfillmentOrderToken.id,
        )
        val dbPackMatch = stubPrepackMatch(packMatchToken, productToken, isDeleted = true)

        every { FulfillmentRequestQueries.findByToken(any(), fulfillmentRequestToken) } returns dbReplicaFulfillmentRequest
        every {
            FulfillmentRequestQueries.findByTokenForUpdate(any(), fulfillmentRequestToken)
        } returns dbPrimaryFulfillmentRequest
        every {
            FulfillmentProductVendorMatchesQueries.findAllByTokens(any(), listOf(packMatchToken))
        } returns listOf(dbPackMatch)
        every { fulfillmentVendorClient.createOrder(any(), any()) } returns FulfillmentCreateOrderResponse(
            externalOrderId = EXTERNAL_ORDER_ID,
        )

        val result = handler.handle(PushFulfillmentRequestToVendorJob(fulfillmentRequestToken))

        assertThat(result.state).isEqualTo(RunState.DONE)
        val orderRequestSlot = slot<FulfillmentCreateOrderRequest>()
        verify(exactly = 1) {
            fulfillmentVendorClient.createOrder(any(), capture(orderRequestSlot))
        }
        with(orderRequestSlot.captured.items.single()) {
            assertThat(prepackVendorMatchToken).isEqualTo(packMatchToken)
            assertThat(quantity).isEqualTo(1L)
        }
    }

    @Test
    fun `rejects soft-deleted loose option vendor match`() {
        val fulfillmentOrderToken = Token.generate<FULFILLMENT_ORDER>()
        val fulfillmentRequestToken = Token.generate<FULFILLMENT_REQUEST>()
        val productToken = Token.generate<PRODUCT>()
        val optionToken = Token.generate<PRODUCT_OPTION>()
        val looseMatchToken = Token.generate<FULFILLMENT_PRODUCT_VENDOR_MATCHES>()
        val dbLooseItem = mockk<DbFulfillmentRequestItem>(relaxed = true) {
            every { fulfillmentProductVendorMatchToken } returns looseMatchToken
            every { fulfillmentQuantity } returns 2L
            every { itemType } returns FulfillmentRequestItemType.REGULAR
        }
        val dbFulfillmentRequest = stubDbFulfillmentRequest(
            fulfillmentRequestToken = fulfillmentRequestToken,
            fulfillmentOrderToken = fulfillmentOrderToken,
            pushStatus = PushStatus.NOT_PUSHED,
            sourceOrderReferenceId = fulfillmentOrderToken.id,
            items = listOf(dbLooseItem),
        )
        val dbLooseMatch = mockk<DbFulfillmentProductVendorMatches>(relaxed = true) {
            every { token } returns looseMatchToken
            every { this@mockk.productToken } returns productToken
            every { productOptionToken } returns optionToken
            every { prepackRecipe } returns null
            every { vendorInventoryId } returns "inv-2"
            every { isDeleted } returns true
        }

        every { FulfillmentRequestQueries.findByToken(any(), fulfillmentRequestToken) } returns dbFulfillmentRequest
        every {
            FulfillmentProductVendorMatchesQueries.findAllByTokens(any(), listOf(looseMatchToken))
        } returns listOf(dbLooseMatch)

        assertThatIllegalStateException().isThrownBy {
            handler.handle(PushFulfillmentRequestToVendorJob(fulfillmentRequestToken))
        }.withMessage(
            "FulfillmentProductVendorMatch ${looseMatchToken.id} is deleted (isDeleted=true); cannot push " +
                "fulfillment request ${fulfillmentRequestToken.id}",
        )

        verifyVendorAndDependenciesNotCalled()
    }

    private fun verifyVendorAndDependenciesNotCalled() {
        verify { fulfillmentVendorClient wasNot Called }
        verify { catalogsServiceClient wasNot Called }
        verify { fulfillmentSyncSettingsService wasNot Called }
        confirmVerified(fulfillmentVendorClient, catalogsServiceClient, fulfillmentSyncSettingsService)
    }

    private fun stubPrepackMatch(
        vendorMatchToken: Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>,
        productToken: Token<PRODUCT>,
        isDeleted: Boolean,
    ): DbFulfillmentProductVendorMatches {
        return mockk(relaxed = true) {
            every { token } returns vendorMatchToken
            every { this@mockk.productToken } returns productToken
            every { productOptionToken } returns null
            every { prepackRecipe } returns PrepackRecipe(mapOf(Token.generate<PRODUCT_OPTION>() to 2L))
            every { vendorInventoryId } returns "inv-1"
            every { this@mockk.isDeleted } returns isDeleted
        }
    }

    private fun stubDbFulfillmentRequest(
        fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>,
        fulfillmentOrderToken: Token<FULFILLMENT_ORDER> = Token.generate(),
        pushStatus: PushStatus,
        sourceOrderReferenceId: String? = null,
        items: List<DbFulfillmentRequestItem> = listOf(),
    ): DbFulfillmentRequest {
        return mockk(relaxed = true) {
            every { token } returns fulfillmentRequestToken
            every { this@mockk.fulfillmentOrderToken } returns fulfillmentOrderToken
            every { this@mockk.pushStatus } returns pushStatus
            every { this@mockk.sourceOrderReferenceId } returns sourceOrderReferenceId
            every { getFulfillmentRequestItems() } returns items
        }
    }
}
