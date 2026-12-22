package com.faire.vendor.easypost.api

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.proto.easypost.EasyPostCreateEndShipperRequest
import com.faire.proto.easypost.EasyPostCreateOrderRequest
import com.faire.proto.easypost.EasyPostEndShipper
import com.faire.proto.easypost.EasyPostOrder
import com.faire.proto.easypost.EasyPostShipment
import com.faire.proto.easypost.EasyPostUpdateEndShipperRequest
import com.faire.proto.easypost.EasyPostUserType
import com.faire.shipments.ShipmentCarrier

internal interface EasyPostShippingClient {
    fun getShipment(userType: EasyPostUserType, shipmentId: String): EasyPostShipment?

    fun createOrder(request: EasyPostCreateOrderRequest, brandToken: Token<BRAND>? = null): EasyPostOrder

    fun buyOrder(
        easyPostOrderId: String,
        service: String,
        carrier: String,
        userType: EasyPostUserType,
        brandToken: Token<BRAND>? = null,
    ): EasyPostOrder

    fun buyOrder(
        order: EasyPostOrder,
        service: String,
        carrier: ShipmentCarrier,
        brandToken: Token<BRAND>? = null,
    ): EasyPostOrder

    fun createEndShipper(request: EasyPostCreateEndShipperRequest, userToken: String): EasyPostEndShipper

    fun updateEndShipper(
        request: EasyPostUpdateEndShipperRequest,
        userToken: String,
        endShipperId: String,
    ): EasyPostEndShipper

    fun refundShipment(userType: EasyPostUserType, shipmentId: String): EasyPostShipment

    fun createUpsDapCarrierAccount(
        brandToken: Token<BRAND>,
        addressToken: Token<ADDRESS>,
        brandEmailAddress: String?,
        userFullName: String?,
    ): UpsDapCarrierAccountCreationResult

    /** Retrieves the UPS account number for an existing UPS DAP carrier account, or null if it can't be found. */
    fun getUpsDapCarrierAccountNumber(carrierAccountId: String): String?

    companion object {
        // Invoices (name references to our signature and letterhead; provided by EasyPost)
        const val EASYPOST_COMMERCIAL_INVOICE_SIGNATURE = "IMAGE_1"
        const val EASYPOST_COMMERCIAL_INVOICE_LETTERHEAD = "IMAGE_2"
        const val CUSTOM_ITEM_DESCRIPTION_MAX_CHAR_LENGTH = 250
    }

    data class UpsDapCarrierAccountCreationResult(
        val carrierAccountId: String? = null,
        val accountNumber: String? = null,
        val errorMessage: String? = null,
    )
}
