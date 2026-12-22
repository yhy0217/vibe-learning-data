package com.faire.shipping.trackers.actions

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.persistence.Transactor
import com.faire.proto.data.ShipmentTrackingValidity
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingCarrier
import com.faire.shipments.DbShipmentTrackingValidity
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.ShipmentTrackingValidityQueries
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.faire.shipping.proto.CreateOrUpdateShipmentTrackingValidityRpcRequest
import com.faire.shipping.proto.CreateOrUpdateShipmentTrackingValidityRpcRequest.ShipmentTrackingValidityInput
import com.faire.shipping.proto.CreateOrUpdateShipmentTrackingValidityRpcResponse
import com.faire.vendor.easypost.FakeEasyPostServiceApi
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val SHIPMENTS_ACROSS_SEVERAL_CHUNKS = 20

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class CreateOrUpdateShipmentTrackingValidityRPCActionIntegrationTest {
    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var action: CreateOrUpdateShipmentTrackingValidityRPCAction

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var dbShipmentFactory: DbShippingShipment.Factory

    @Inject
    private lateinit var dbShipmentTrackingValidityFactory: DbShipmentTrackingValidity.Factory

    @Inject
    private lateinit var easyPostServiceApi: FakeEasyPostServiceApi

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Test
    fun `skips EasyPost for a shipment already validated with the same tracking code and carrier`() {
        val validatedShipmentToken = createShipment("FEDEX0001")
        saveValidity(validatedShipmentToken, trackingCode = "FEDEX0001", result = ShipmentTrackingValidity.VALID)
        val newShipmentToken = createShipment("FEDEX0002")

        val response = validate(
            request(validatedShipmentToken to "FEDEX0001", newShipmentToken to "FEDEX0002"),
        )

        assertThat(easyPostServiceApi.trackerCreationAttempts.map { it.trackingCode }).containsExactly("FEDEX0002")
        assertThat(response.results.map { it.shipmentToken to it.validationResult }).containsExactly(
            validatedShipmentToken.toString() to ShipmentTrackingValidity.VALID,
            newShipmentToken.toString() to ShipmentTrackingValidity.VALID,
        )
    }

    @Test
    fun `validates again when the tracking code changed or the saved result may clear on a retry`() {
        val changedCodeShipmentToken = createShipment("FEDEX0003")
        saveValidity(changedCodeShipmentToken, trackingCode = "FEDEX0004", result = ShipmentTrackingValidity.VALID)
        val transientErrorShipmentToken = createShipment("FEDEX0005")
        saveValidity(
            transientErrorShipmentToken,
            trackingCode = "FEDEX0005",
            result = ShipmentTrackingValidity.TRANSIENT_ERROR,
        )

        validate(
            request(changedCodeShipmentToken to "FEDEX0003", transientErrorShipmentToken to "FEDEX0005"),
        )

        assertThat(easyPostServiceApi.trackerCreationAttempts.map { it.trackingCode })
            .containsExactlyInAnyOrder("FEDEX0003", "FEDEX0005")
        assertThat(findSavedValidities(listOf(changedCodeShipmentToken, transientErrorShipmentToken))).containsExactlyInAnyOrder(
            "FEDEX0003" to ShipmentTrackingValidity.VALID,
            "FEDEX0005" to ShipmentTrackingValidity.VALID,
        )
    }

    @Test
    fun `saves every result when the request spans several chunks`() {
        val trackingCodeByShipmentToken = (1..SHIPMENTS_ACROSS_SEVERAL_CHUNKS).associate { index ->
            val trackingCode = "FEDEX1%03d".format(index)
            createShipment(trackingCode) to trackingCode
        }

        val response = validate(
            request(*trackingCodeByShipmentToken.toList().toTypedArray()),
        )

        assertThat(response.results).hasSize(SHIPMENTS_ACROSS_SEVERAL_CHUNKS)
        assertThat(findSavedValidities(trackingCodeByShipmentToken.keys.toList()).map { it.first })
            .containsExactlyInAnyOrderElementsOf(trackingCodeByShipmentToken.values)
    }

    private fun validate(
        request: CreateOrUpdateShipmentTrackingValidityRpcRequest,
    ): CreateOrUpdateShipmentTrackingValidityRpcResponse =
        actionScopedRequestInformationProvider.enteringActionScope {
            action.CreateOrUpdateShipmentTrackingValidity(request)
        }

    private fun createShipment(trackingCode: String): Token<SHIPMENT> {
        return transactor.callPrimary { session ->
            dbShipmentFactory.create(session, trackingCode = trackingCode, brandOwnerToken = Token.generate()).token
        }
    }

    private fun saveValidity(shipmentToken: Token<SHIPMENT>, trackingCode: String, result: ShipmentTrackingValidity) {
        transactor.callPrimary { session ->
            dbShipmentTrackingValidityFactory.create(
                session = session,
                shipmentToken = shipmentToken,
                trackingCode = trackingCode,
                carrier = ShipmentTrackingCarrier.FEDEX,
                validationResult = result,
            )
        }
    }

    private fun findSavedValidities(
        shipmentTokens: List<Token<SHIPMENT>>,
    ): List<Pair<String, ShipmentTrackingValidity>> {
        return transactor.callPrimaryReadOnly { session ->
            ShipmentTrackingValidityQueries.findByShipmentTokens(session, shipmentTokens)
                .map { it.trackingCode to it.validationResult }
        }
    }

    private fun request(
        vararg trackingCodesByShipmentToken: Pair<Token<SHIPMENT>, String>,
    ): CreateOrUpdateShipmentTrackingValidityRpcRequest {
        return CreateOrUpdateShipmentTrackingValidityRpcRequest(
            shipments = trackingCodesByShipmentToken.map { (shipmentToken, trackingCode) ->
                ShipmentTrackingValidityInput(
                    shipmentToken = shipmentToken.toString(),
                    trackingCode = trackingCode,
                    brandProvidedCarrier = ShipmentCarrier.FEDEX.toClientString(),
                )
            },
        )
    }
}
