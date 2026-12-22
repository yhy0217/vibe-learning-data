package com.faire.shipments.factory

import com.faire.api.ApiException
import com.faire.api.ApiException.Companion.badRequest
import com.faire.common.Money
import com.faire.common.TokenType.BRAND
import com.faire.common.toCurrencyUnit
import com.faire.common.toToken
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.persistence.WriteSession
import com.faire.proto.data.Shipment
import com.faire.proto.easypost.EasyPostCreateOrderRequest
import com.faire.proto.easypost.EasyPostOrder
import com.faire.proto.easypost.EasyPostShipment
import com.faire.proto.easypost.EasyPostUserType
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.ShipmentEvent
import com.faire.shipments.brand_orders.BrandOrderConversionRates
import com.faire.shipments.rates.toEasyPostAddress
import com.faire.shipments.service.toEasyPostParcel
import com.faire.shipping.proto.BuyAndCreateBuybackShipmentsRpcRequest
import com.faire.vendor.easypost.EasyPostCarrierOptions.DEFAULT_CARRIER_OPTIONS
import com.faire.vendor.easypost.api.EasyPostShippingClient
import com.faire.vendor.easypost.service.EasyPostShipmentServiceException
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.SHIPPING)

/** Mirrors `RealEasyPostUtils.isReturnSetForCarrier`: FedEx doesn't like using isReturn(true). */
private val CARRIERS_WITHOUT_IS_RETURN = setOf(
    ShipmentCarrier.FEDEX,
    ShipmentCarrier.UPS,
    ShipmentCarrier.SENDLE,
)

/**
 * Buys an EasyPost warehouse-to-maker buyback shipment and creates the resulting DbShipment via
 * [DbShipmentFactory.createForBuyback].
 *
 * The two phases must run separately: [buyEasyPostShipments] performs the vendor API calls
 * (createOrder + buyOrder) and must run outside the database transaction;
 * [createShipmentsForBoughtShipments] writes one DbShipment per bought shipment and must run
 * inside a transaction.
 */
@Singleton
@TagProductArea(ProductArea.SHIPPING)
class BuybackShipmentBuyer @Inject internal constructor(
    private val easyPostClient: EasyPostShippingClient,
    private val dbShipmentFactory: DbShipmentFactory,
) {
    fun buyEasyPostShipments(
        request: BuyAndCreateBuybackShipmentsRpcRequest,
    ): List<EasyPostShipment> {
        val makerBuybackReturnToken = request.makerBuybackReturnToken
        val carrier = ShipmentCarrier.carrierFromString(request.carrier)
            ?: throw badRequest("Invalid outbound shipping provider setting ${request.carrier}")
        val service = checkNotNull(request.carrierService) { "carrierService is required" }

        val createOrderRequest = request.toEasyPostCreateOrderRequest(carrier)

        val createdOrder = try {
            easyPostClient.createOrder(createOrderRequest)
        } catch (e: ApiException) {
            logger.error(e, "Failed to create EasyPost Order for $makerBuybackReturnToken")
            throw e
        } catch (e: EasyPostShipmentServiceException) {
            logger.error(e, "Failed to create EasyPost Order for $makerBuybackReturnToken")
            throw e
        }

        val rates = createdOrder.shipments.asSequence().flatMap { it.rates.asSequence() }
            .filter { it.carrier == carrier.easyPostName }
            .filter { it.service == service }
            .toList()

        if (rates.isEmpty()) {
            throw ApiException.unprocessableEntity(
                "No ${carrier.displayName}/$service rates available for $makerBuybackReturnToken.",
            )
        }

        val boughtOrder = try {
            easyPostClient.buyOrder(createdOrder, service, carrier)
        } catch (e: ApiException) {
            logger.error(e, "Failed to buy EasyPost Order ${createdOrder.id} for $makerBuybackReturnToken")
            throw e
        } catch (e: EasyPostShipmentServiceException) {
            logger.error(e, "Failed to buy EasyPost Order ${createdOrder.id} for $makerBuybackReturnToken")
            throw e
        }
        return boughtOrder.shipments
    }

    fun createShipmentsForBoughtShipments(
        session: WriteSession,
        request: BuyAndCreateBuybackShipmentsRpcRequest,
        boughtShipments: List<EasyPostShipment>,
    ): List<ShipmentEvent> {
        val brandOwnerToken = checkNotNull(request.brandOwnerToken) { "brandOwnerToken is required" }.toToken<BRAND>()
        val brandCurrency = checkNotNull(request.brandCurrency?.toCurrencyUnit()) { "brandCurrency is required" }
        val conversionRates = BrandOrderConversionRates(
            brandToUsd = checkNotNull(request.brandToUsdRate) { "brandToUsdRate is required" },
        )

        return boughtShipments.map { boughtShipment ->
            // This endpoint is only available to warehouse workers which we only have in the USA.
            val faireCost = boughtShipment.selected_rate!!.rate?.let { amount ->
                moneyOf(
                    amount = amount,
                    currencyCode = boughtShipment.selected_rate!!.currency ?: "USD",
                )
            }
            val selectedRate = boughtShipment.selected_rate!!
            val shipment = Shipment(
                easyPostShipmentId = boughtShipment.id,
                easyPostTracker = boughtShipment.tracker,
                shippingLabelUrl = boughtShipment.postage_label!!.label_url,
                provider = selectedRate.carrier,
                service = selectedRate.service,
                trackingCode = boughtShipment.tracking_code,
                faireCostInBrandCurrency = faireCost,
                easyPostEstimatedRetailRate = Money.toCents(selectedRate.list_rate)?.let { moneyOf(it, "USD") },
                easyPostOriginalRetailRate = Money.toCents(selectedRate.original_retail_rate)
                    ?.let { moneyOf(it, "USD") },
                easyPostOriginalListRate = Money.toCents(selectedRate.original_list_rate)
                    ?.let { moneyOf(it, "USD") },
                easyPostOriginalRate = Money.toCents(selectedRate.original_rate)?.let { moneyOf(it, "USD") },
                easyPostInflatedRate = if (selectedRate.rate != selectedRate.uninflated_rate) {
                    Money.toCents(selectedRate.rate)?.let { moneyOf(it, "USD") }
                } else {
                    null
                },
            )
            dbShipmentFactory.createForBuyback(
                session = session,
                shipment = shipment,
                conversionRates = conversionRates,
                brandToken = brandOwnerToken,
                brandCurrency = brandCurrency,
            )
        }
    }

    private fun BuyAndCreateBuybackShipmentsRpcRequest.toEasyPostCreateOrderRequest(
        carrier: ShipmentCarrier,
    ): EasyPostCreateOrderRequest {
        val fromAddress = checkNotNull(senderAddress) { "senderAddress is required" }.toEasyPostAddress()
        val toAddress = checkNotNull(recipientAddress) { "recipientAddress is required" }.toEasyPostAddress()
        val parcel = checkNotNull(parcel) { "parcel is required" }.toEasyPostParcel()
        val easyPostShipment = EasyPostShipment(
            parcel = parcel,
            options = EasyPostShipment.Options(carrier_options = DEFAULT_CARRIER_OPTIONS),
        )

        // Some carriers (FedEx, UPS, Sendle) reject EasyPost orders flagged as returns; for those
        // we keep the from→to direction matching the package movement. For all other carriers we
        // flip the addresses and set isReturn=true so EasyPost emits a return label.
        val order = if (isReturnSetForCarrier(carrier)) {
            EasyPostOrder(
                fromAddress = toAddress,
                toAddress = fromAddress,
                isReturn = true,
                shipments = listOf(easyPostShipment),
            )
        } else {
            EasyPostOrder(
                fromAddress = fromAddress,
                toAddress = toAddress,
                isReturn = false,
                shipments = listOf(easyPostShipment),
            )
        }

        return EasyPostCreateOrderRequest(
            reference = makerBuybackReturnToken,
            order = order,
            userType = EasyPostUserType.PARENT_USER,
        )
    }

    private fun isReturnSetForCarrier(carrier: ShipmentCarrier): Boolean {
        return carrier !in CARRIERS_WITHOUT_IS_RETURN
    }
}
