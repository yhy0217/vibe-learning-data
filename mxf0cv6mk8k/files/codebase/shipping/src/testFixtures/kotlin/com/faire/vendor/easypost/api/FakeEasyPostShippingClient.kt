package com.faire.vendor.easypost.api

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.test.ResettableFake
import com.faire.proto.easypost.EasyPostCreateEndShipperRequest
import com.faire.proto.easypost.EasyPostCreateOrderRequest
import com.faire.proto.easypost.EasyPostEndShipper
import com.faire.proto.easypost.EasyPostOrder
import com.faire.proto.easypost.EasyPostShipment
import com.faire.proto.easypost.EasyPostUpdateEndShipperRequest
import com.faire.proto.easypost.EasyPostUserType
import com.faire.shipments.ShipmentCarrier
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.util.concurrent.CopyOnWriteArrayList

@Singleton
internal class FakeEasyPostShippingClient @Inject constructor() : EasyPostShippingClient, ResettableFake {
    private val recordedEndShipperUpdates = CopyOnWriteArrayList<EndShipperUpdate>()

    val endShipperUpdates: List<EndShipperUpdate>
        get() = recordedEndShipperUpdates.toList()

    override fun updateEndShipper(
        request: EasyPostUpdateEndShipperRequest,
        userToken: String,
        endShipperId: String,
    ): EasyPostEndShipper {
        recordedEndShipperUpdates += EndShipperUpdate(endShipperId = endShipperId, request = request)
        return EasyPostEndShipper(endShipperId = endShipperId, userToken = userToken)
    }

    override fun getShipment(userType: EasyPostUserType, shipmentId: String): EasyPostShipment? =
        error("getShipment is not supported by FakeEasyPostShippingClient")

    override fun createOrder(request: EasyPostCreateOrderRequest, brandToken: Token<BRAND>?): EasyPostOrder =
        error("createOrder is not supported by FakeEasyPostShippingClient")

    override fun buyOrder(
        easyPostOrderId: String,
        service: String,
        carrier: String,
        userType: EasyPostUserType,
        brandToken: Token<BRAND>?,
    ): EasyPostOrder = error("buyOrder is not supported by FakeEasyPostShippingClient")

    override fun buyOrder(
        order: EasyPostOrder,
        service: String,
        carrier: ShipmentCarrier,
        brandToken: Token<BRAND>?,
    ): EasyPostOrder = error("buyOrder is not supported by FakeEasyPostShippingClient")

    override fun createEndShipper(request: EasyPostCreateEndShipperRequest, userToken: String): EasyPostEndShipper =
        error("createEndShipper is not supported by FakeEasyPostShippingClient")

    override fun refundShipment(userType: EasyPostUserType, shipmentId: String): EasyPostShipment =
        error("refundShipment is not supported by FakeEasyPostShippingClient")

    override fun createUpsDapCarrierAccount(
        brandToken: Token<BRAND>,
        addressToken: Token<ADDRESS>,
        brandEmailAddress: String?,
        userFullName: String?,
    ): EasyPostShippingClient.UpsDapCarrierAccountCreationResult =
        error("createUpsDapCarrierAccount is not supported by FakeEasyPostShippingClient")

    override fun getUpsDapCarrierAccountNumber(carrierAccountId: String): String? =
        error("getUpsDapCarrierAccountNumber is not supported by FakeEasyPostShippingClient")

    override fun reset() {
        recordedEndShipperUpdates.clear()
    }

    data class EndShipperUpdate(
        val endShipperId: String,
        val request: EasyPostUpdateEndShipperRequest,
    )
}
