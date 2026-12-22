package com.faire.shipping.fulfillment.service.shipbob

import com.faire.common.Money
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.toAlpha2
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.data.Address
import com.faire.shipping.fulfillment.service.FulfillmentCreateOrderItem
import com.faire.shipping.fulfillment.service.FulfillmentCreateOrderRequest
import com.faire.shipping.proto.FulfillmentItem.FulfillmentRequestItemType
import com.faire.vendor.shipbob.models.ShipbobCreateOrderRequest
import com.faire.vendor.shipbob.models.ShipbobOrderAddress
import com.faire.vendor.shipbob.models.ShipbobOrderFinancials
import com.faire.vendor.shipbob.models.ShipbobOrderProduct
import com.faire.vendor.shipbob.models.ShipbobOrderRecipient
import com.faire.vendor.shipbob.models.ShipbobOrderTag
import com.faire.vendor.shipbob.models.ShipbobOrderType
import com.faire.vendor.shipbob.models.ShipbobRetailerProgramData
import com.faire.vendor.shipbob.models.ShipbobShippingTerms
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.exceptions.BadRequestException

@Singleton
@TagProductArea(ProductArea.SHIPBOB)
class ShipbobOrderRequestConverter @Inject constructor() {

    fun convert(request: FulfillmentCreateOrderRequest): ShipbobCreateOrderRequest {
        val products = buildProducts(request.items)
        val totalQuantity = request.items.sumOf { it.quantity }
        // Shipbob vendor imposed requirement: we need order type to be B2B if over a set threshold
        // B2B type requires some additional fields to be populated in the request
        val isB2B = totalQuantity > B2B_PRODUCT_THRESHOLD

        return ShipbobCreateOrderRequest(
            products = products,
            recipient = buildRecipient(request.shippingAddress, request.recipientName),
            financials = ShipbobOrderFinancials(
                totalPrice = extractTotalPriceInUsd(request),
            ),
            referenceId = request.fulfillmentRequestToken.id,
            orderNumber = request.sourceOrderReferenceId!!,
            shippingMethod = DEFAULT_SHIPPING_METHOD,
            type = if (isB2B) ShipbobOrderType.B2B else ShipbobOrderType.DTC,
            shippingTerms = if (isB2B) buildShippingTerms() else null,
            retailerProgramData = if (isB2B) buildRetailerProgramData(request) else null,
            purchaseDate = request.startFulfillmentAt.toDate(),
            locationId = null,
            salesChannel = FAIRE_SALES_CHANNEL,
            tags = buildTags(request),
        )
    }

    private fun buildProducts(items: List<FulfillmentCreateOrderItem>): List<ShipbobOrderProduct> {
        return items.mapIndexed { index, item ->
            val referenceId = when {
                item.prepackVendorMatchToken != null ->
                    "$PACK_PRODUCT_REFERENCE_ID_PREFIX${item.prepackVendorMatchToken.id.lowercase()}"
                item.itemType == FulfillmentRequestItemType.TESTER ->
                    "$TESTER_PRODUCT_REFERENCE_ID_PREFIX${item.productOptionToken!!.id.lowercase()}"
                else -> item.productOptionToken!!.id.lowercase()
            }
            ShipbobOrderProduct(
                referenceId = referenceId,
                quantity = item.quantity,
                externalLineId = index.toLong(),
            )
        }
    }

    private fun extractTotalPriceInUsd(request: FulfillmentCreateOrderRequest): Double {
        require(request.totalOrderValue.currency == CurrencyUnit.USD.toString()) {
            "totalOrderValue.currency must be USD (Shipbob API Requirement), but was ${request.totalOrderValue.currency}"
        }
        val amountCents = request.totalOrderValue.amountCents
            ?: throw BadRequestException("totalOrderValue.amountCents is required")
        return Money.toBigDecimal(amountCents).toDouble()
    }

    private fun buildRecipient(address: Address, recipientName: String?): ShipbobOrderRecipient {
        return ShipbobOrderRecipient(
            name = address.name?.takeIf { it.isNotBlank() }
                ?: recipientName
                ?: throw BadRequestException("address.name is required"),
            phoneNumber = address.phoneNumber,
            address = ShipbobOrderAddress(
                address1 = address.address1 ?: throw BadRequestException("address.address1 is required"),
                address2 = address.address2,
                city = address.city ?: throw BadRequestException("address.city is required"),
                state = address.state,
                zipCode = address.postalCode ?: throw BadRequestException("address.postalCode is required"),
                country = (address.iso3CountryCode ?: throw BadRequestException("address.iso3CountryCode is required"))
                    .toAlpha2().name, // Shipbob expects the country in Alpha-2 format
            ),
        )
    }

    private fun buildShippingTerms(): ShipbobShippingTerms {
        return ShipbobShippingTerms(
            carrierType = DEFAULT_CARRIER_TYPE,
            paymentTerm = DEFAULT_PAYMENT_TERM,
        )
    }

    private fun buildRetailerProgramData(request: FulfillmentCreateOrderRequest): ShipbobRetailerProgramData {
        return ShipbobRetailerProgramData(
            purchaseOrderNumber = request.sourceOrderReferenceId!!,
            retailerProgramType = B2B_RETAILER_PROGRAM_TYPE,
        )
    }

    private fun buildTags(request: FulfillmentCreateOrderRequest): List<ShipbobOrderTag> {
        if (request.orderTags.isEmpty()) {
            return listOf()
        }

        return request.orderTags.map { tag ->
            ShipbobOrderTag(
                name = tag,
                value = ShipbobOrderTag.FLAG_VALUE,
            )
        }
    }

    companion object {
        const val DEFAULT_SHIPPING_METHOD = "Standard"
        const val B2B_PRODUCT_THRESHOLD = 75
        const val B2B_RETAILER_PROGRAM_TYPE = "SB-B2B"
        const val TESTER_PRODUCT_REFERENCE_ID_PREFIX = "tester-"
        const val PACK_PRODUCT_REFERENCE_ID_PREFIX = "pack-"
        const val FAIRE_SALES_CHANNEL = "faire"
        private const val DEFAULT_CARRIER_TYPE = "Parcel"
        private const val DEFAULT_PAYMENT_TERM = "Prepaid"
    }
}
