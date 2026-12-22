package com.faire.shipments.factory

import com.faire.api.ApiException
import com.faire.common.TokenType.RETAILER
import com.faire.common.toCurrencyUnit
import com.faire.common.toToken
import com.faire.core.env.BackendConfigKey
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.protos.ShipmentVendorFacadeMapper
import com.faire.money.MoneyChanger
import com.faire.persistence.WriteSession
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Shipment
import com.faire.proto.easypost.EasyPostAddress
import com.faire.proto.easypost.EasyPostCreateOrderRequest
import com.faire.proto.easypost.EasyPostCustomsInfo
import com.faire.proto.easypost.EasyPostOrder
import com.faire.proto.easypost.EasyPostPaymentType
import com.faire.proto.easypost.EasyPostShipment
import com.faire.proto.easypost.EasyPostUserType
import com.faire.secret_config_vars.SecretConfigVars
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.ShipmentEvent
import com.faire.shipments.ShippingSecretConfigKey
import com.faire.shipments.rates.toEasyPostAddress
import com.faire.shipments.rates.toEasyPostCustomsItem
import com.faire.shipments.service.toEasyPostParcel
import com.faire.shipping.proto.BuyAndCreateReturnShipmentsRpcRequest
import com.faire.vendor.easypost.EasyPostCarrierOptions.DEFAULT_CARRIER_OPTIONS
import com.faire.vendor.easypost.api.EasyPostShippingClient
import com.faire.vendor.easypost.service.EasyPostShipmentServiceException
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

private val logger = Logger.getLogger(ProductArea.SHIPPING)

private const val RETURN_ORDER_CARRIER_SUPPORT_EMAIL = "carrier-support@faire.com"

private val CARRIERS_WITHOUT_IS_RETURN = setOf(
    ShipmentCarrier.FEDEX,
    ShipmentCarrier.UPS,
    ShipmentCarrier.SENDLE,
)

/**
 * Buys EasyPost return shipments and creates the resulting DbShipments via
 * [DbShipmentFactory.createForReturn].
 *
 * The two phases must run separately: [buyEasyPostShipments] performs the vendor API calls
 * (createOrder + buyOrder) and must run outside the database transaction;
 * [createShipmentsForBoughtShipments] writes one DbShipment per bought shipment and must run
 * inside a transaction.
 */
@Singleton
@TagProductArea(ProductArea.SHIPPING)
class ReturnShipmentBuyer @Inject internal constructor(
    private val easyPostClient: EasyPostShippingClient,
    private val dbShipmentFactory: DbShipmentFactory,
    private val moneyChanger: MoneyChanger,
    private val secretConfigVars: SecretConfigVars,
) {
    /**
     * Calls EasyPost to create the return order and buy the requested carrier/service rate for
     * each parcel that has it. Returns the bought shipments — a subset of the requested parcels
     * if some had no matching rate. Throws if no parcels had matching rates at all.
     *
     * Must run outside any database transaction.
     */
    fun buyEasyPostShipments(
        request: BuyAndCreateReturnShipmentsRpcRequest,
    ): List<EasyPostShipment> {
        val carrier = ShipmentCarrier.carrierFromString(request.carrier)
            ?: throw ApiException.badRequest("Invalid carrier service configuration: carrier=${request.carrier}")
        val service = request.carrierService
            ?: throw ApiException.badRequest("Invalid carrier service configuration: carrierService is required")
        val returnReference = request.returnReference()

        val createOrderRequest = request.toEasyPostCreateOrderRequest(carrier, returnReference)

        logger.info("Creating easypost return order with request $createOrderRequest")
        val easyPostOrder = try {
            easyPostClient.createOrder(createOrderRequest)
        } catch (e: ApiException) {
            logger.error(e, "Failed to create EasyPost Order for $returnReference")
            throw e
        } catch (e: EasyPostShipmentServiceException) {
            logger.error(e, "Failed to create EasyPost Order for $returnReference")
            throw e
        }
        logger.info("Received return order from easypost $easyPostOrder")

        for (shipment in easyPostOrder.shipments) {
            if (shipment.rates.none { it.carrier.equals("FedEx") }) {
                logger.info("No FedEx rates received for shipment $shipment")
            }
        }

        val shipmentsToBuy = filterShipmentsWithMatchingRate(easyPostOrder, carrier, service)
        if (shipmentsToBuy.isEmpty()) {
            throw ApiException.unprocessableEntity(
                "No shipments have ${carrier.displayName}/$service rates available",
            )
        }

        val orderWithShipmentsToBuy = easyPostOrder.copy(shipments = shipmentsToBuy)
        return try {
            easyPostClient.buyOrder(orderWithShipmentsToBuy, service, carrier).shipments
        } catch (e: ApiException) {
            logger.error(e, "Failed to buy EasyPost Order ${orderWithShipmentsToBuy.id} for $returnReference")
            throw e
        } catch (e: EasyPostShipmentServiceException) {
            logger.error(e, "Failed to buy EasyPost Order ${orderWithShipmentsToBuy.id} for $returnReference")
            throw e
        }
    }

    private fun BuyAndCreateReturnShipmentsRpcRequest.returnReference(): String {
        return returnOrderToken
            ?: brandOrderIssueReturnToken
            ?: throw ApiException.badRequest("Either returnOrderToken or brandOrderIssueReturnToken is required")
    }

    /**
     * Persists one DbShipment per bought EasyPost shipment via
     * [DbShipmentFactory.createForReturn]. Returns the resulting [ShipmentEvent]s in the
     * same order as [boughtShipments].
     *
     * Must run inside a database transaction.
     */
    fun createShipmentsForBoughtShipments(
        session: WriteSession,
        request: BuyAndCreateReturnShipmentsRpcRequest,
        boughtShipments: List<EasyPostShipment>,
    ): List<ShipmentEvent> {
        val retailerToken = checkNotNull(request.retailerToken) { "retailerToken is required" }.toToken<RETAILER>()
        val retailerCurrency = checkNotNull(request.retailerCurrency?.toCurrencyUnit()) {
            "retailerCurrency is required"
        }
        return MultiPieceCommercialInvoiceSharer.shareCommercialInvoice(boughtShipments).map { boughtShipment ->
            val shipmentProto = boughtShipment.toReturnShipmentProto()
            val faireCostInUsd = boughtShipment.faireCostInUsd()
            dbShipmentFactory.createForReturn(
                session = session,
                shipment = shipmentProto,
                retailerToken = retailerToken,
                retailerCurrency = retailerCurrency,
                faireCostInUsd = faireCostInUsd,
            )
        }
    }

    private fun BuyAndCreateReturnShipmentsRpcRequest.toEasyPostCreateOrderRequest(
        carrier: ShipmentCarrier,
        returnReference: String,
    ): EasyPostCreateOrderRequest {
        val senderAddress = checkNotNull(senderAddress) { "senderAddress is required" }.toEasyPostAddress()
        val recipientAddress = checkNotNull(recipientAddress) { "recipientAddress is required" }.toEasyPostAddress()
        val parcel = checkNotNull(parcel) { "parcel is required" }.toEasyPostParcel()
        val numberOfParcels = checkNotNull(numberOfParcels) { "numberOfParcels is required" }

        val customsInfo = if (recipientAddress.country != senderAddress.country) {
            // TODO(thomas): Replace with EasyPostShippingService#getEasyPostCustomsInfo
            EasyPostCustomsInfo(
                eel_pfc = "NOEEI 30.37(a)",
                contents_type = "returned_goods",
                restriction_type = "none",
                customs_items = customsItems.map { it.toEasyPostCustomsItem() },
            )
        } else {
            null
        }

        val options = getReturnOptions(toAddress = recipientAddress, fromAddress = senderAddress)
        val shipments = List(numberOfParcels) {
            EasyPostShipment(
                parcel = parcel,
                customs_info = customsInfo,
                options = options,
            )
        }

        // Some carriers (FedEx, UPS, Sendle) reject EasyPost orders flagged as returns; for those
        // we keep the from→to direction matching the package movement. For all other carriers we
        // flip the addresses and set isReturn=true so EasyPost emits a return label.
        val order = if (isReturnSetForCarrier(carrier)) {
            EasyPostOrder(
                fromAddress = recipientAddress,
                toAddress = senderAddress,
                isReturn = true,
                shipments = shipments,
            )
        } else {
            EasyPostOrder(
                fromAddress = senderAddress,
                toAddress = recipientAddress,
                isReturn = false,
                shipments = shipments,
            )
        }

        return EasyPostCreateOrderRequest(
            reference = returnReference,
            order = order,
            userType = EasyPostUserType.PARENT_USER,
        )
    }

    private fun getReturnOptions(
        toAddress: EasyPostAddress,
        fromAddress: EasyPostAddress,
    ): EasyPostShipment.Options {
        return if (toAddress.country == "US" && fromAddress.country == "CA") {
            val payment = EasyPostPaymentType(
                type = EasyPostPaymentType.PaymentType.RECEIVER,
                account = secretConfigVars.getSecretWithFallback(
                    ShippingSecretConfigKey.EASY_POST_FEDEX_USA_ACCOUNT_ID,
                    BackendConfigKey.EASY_POST_FEDEX_USA_ACCOUNT_ID,
                ).unsafelyDecode(),
                country = toAddress.country,
                postal_code = toAddress.zip,
            )

            EasyPostShipment.Options(
                payment = payment,
                carrier_notification_email = RETURN_ORDER_CARRIER_SUPPORT_EMAIL,
                carrier_options = DEFAULT_CARRIER_OPTIONS,
            )
        } else {
            EasyPostShipment.Options(
                carrier_notification_email = RETURN_ORDER_CARRIER_SUPPORT_EMAIL,
                carrier_options = DEFAULT_CARRIER_OPTIONS,
            )
        }
    }

    /** FedEx doesn't like using isReturn(true) — kept consistent with RealEasyPostUtils. */
    private fun isReturnSetForCarrier(carrier: ShipmentCarrier): Boolean {
        return carrier !in CARRIERS_WITHOUT_IS_RETURN
    }

    private fun filterShipmentsWithMatchingRate(
        order: EasyPostOrder,
        shipmentCarrier: ShipmentCarrier,
        shipmentService: String,
    ): List<EasyPostShipment> {
        return order.shipments.filter { shipment ->
            val hasRate = shipment.rates.any { rate ->
                shipmentService.equals(rate.service, ignoreCase = true) &&
                    shipmentCarrier.easyPostName.equals(rate.carrier, ignoreCase = true)
            }
            if (!hasRate) {
                logger.error(
                    "No ${shipmentCarrier.displayName}/$shipmentService rates available for shipment $shipment.",
                )
            }
            hasRate
        }
    }

    private fun EasyPostShipment.toReturnShipmentProto(): Shipment {
        val selectedRate = checkNotNull(selected_rate) {
            "Bought EasyPost shipment must have a selected rate"
        }
        return ShipmentVendorFacadeMapper.withDualWrittenVendorFields(
            Shipment(
                trackingCode = tracking_code,
                provider = selectedRate.carrier,
                service = selectedRate.service,
                shippingLabelUrl = postage_label!!.label_url,
                easyPostShipmentId = id,
                shipmentParcel = parcel?.let { ShipmentVendorFacadeMapper.toShipmentParcel(it) },
                easyPostForms = forms,
                shipmentCustomsInfo = customs_info?.let { ShipmentVendorFacadeMapper.toShipmentCustomsInfo(it) },
                easyPostOrderId = order_id,
                postageAccount = account?.let { ShipmentVendorFacadeMapper.toPostageAccount(it) },
            ),
        )
    }

    private fun EasyPostShipment.faireCostInUsd(): FaireMoney? {
        val selectedRate = selected_rate ?: return null
        val rate = selectedRate.rate ?: return null
        val currency = selectedRate.currency ?: return null
        return moneyChanger.convert(moneyOf(rate, currency), CurrencyUnit.USD)
    }
}
