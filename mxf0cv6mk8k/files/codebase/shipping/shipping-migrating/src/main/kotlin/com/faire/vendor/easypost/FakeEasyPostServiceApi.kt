package com.faire.vendor.easypost

import com.faire.address.Country
import com.faire.address.GeoConstraints
import com.faire.address.getMemberCountries
import com.faire.common.DateTimes
import com.faire.common.TokenCharGenerators
import com.faire.common.remove
import com.faire.common.roundToTwoDecimalPoints
import com.faire.common.test.ResettableFake
import com.faire.common.typeToken
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.retrofit.safeExecute
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.proto.easypost.EasyPostAddress
import com.faire.proto.easypost.EasyPostAddressVerification
import com.faire.proto.easypost.EasyPostBuyShipmentInsuranceRequest
import com.faire.proto.easypost.EasyPostBuyShipmentInsuranceResponse
import com.faire.proto.easypost.EasyPostCreateAddressRequest
import com.faire.proto.easypost.EasyPostCreateEndShipperRequest
import com.faire.proto.easypost.EasyPostCreateOrderRequest
import com.faire.proto.easypost.EasyPostCreatePickupRequest
import com.faire.proto.easypost.EasyPostCreateShipmentRequest
import com.faire.proto.easypost.EasyPostEndShipperResponse
import com.faire.proto.easypost.EasyPostError
import com.faire.proto.easypost.EasyPostForm
import com.faire.proto.easypost.EasyPostMessage
import com.faire.proto.easypost.EasyPostMode
import com.faire.proto.easypost.EasyPostOrder
import com.faire.proto.easypost.EasyPostParcel
import com.faire.proto.easypost.EasyPostPickup
import com.faire.proto.easypost.EasyPostPickupRate
import com.faire.proto.easypost.EasyPostPostageLabel
import com.faire.proto.easypost.EasyPostRate
import com.faire.proto.easypost.EasyPostShipment
import com.faire.proto.easypost.EasyPostShipment.RefundStatus
import com.faire.proto.easypost.EasyPostTracker
import com.faire.proto.easypost.EasyPostTracker.Status.delivered
import com.faire.proto.easypost.EasyPostTrackingDetail
import com.faire.proto.easypost.EasyPostTrackingLocation
import com.faire.proto.easypost.EasyPostUpdateEndShipperRequest
import com.faire.proto.easypost.EasyPostUser
import com.faire.retrofit.FakeCall
import com.faire.retrofit.FakeFailedCall
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.pickups.toFormattedScheduledPickupDate
import com.faire.vendor.easypost.api.EasyPostServiceApi
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import org.joda.time.LocalTime
import retrofit2.Call
import retrofit2.Response
import java.io.IOException
import java.io.InterruptedIOException
import java.util.UUID

private val logger = Logger.getLogger(ProductArea.SHIPPING)
private const val LAST_REQUESTS_MAX_SIZE = 10
private const val MIN_CARRIER_STREET_LINE_LENGTH = 3
private const val EASYPOST_DEFAULT_TRACKING_URL = "https://track.easypost.com/"
private const val EASYPOST_DELIVERED_TRACKING_URL =
    "https://track.easypost.com/djE6dHJrXzE4NjE1Zjc3NjhmZTQyM2I5ZTA1NTliNTdkODljYWU3"
private const val EASYPOST_UNKNOWN_OR_PRE_TRANSIT_TRACKING_URL =
    "https://track.easypost.com/djE6dHJrX2Y5ODZiNDg3NmM0ZjRmNjU5MmIwZDk4Y2JiNmEwYzc0"
private const val EASYPOST_IN_TRANSIT_TRACKING_URL =
    "https://track.easypost.com/djE6dHJrX2I4NjM5ZDFlZGI5YTQ2MTk5MDZkODI4M2E0NzA1ZjMy"
private const val EASYPOST_RETURN_TO_SENDER_TRACKING_URL =
    "https://track.easypost.com/djE6dHJrX2MwM2RkMmEzZWFjNDQ5NjU4OWY3M2QwZDA2NWNjMDI4"
private const val EASYPOST_FAILURE_TRACKING_URL =
    "https://track.easypost.com/djE6dHJrX2I1ODZiZjVkOGQ2NDRjYWI4NjAzMDhiMTFlNTlkMTBi"

/**
 * Implements a fake version of [EasyPostServiceApi]
 */
@Singleton
@Suppress("LargeClass")
class FakeEasyPostServiceApi @Inject internal constructor(
    private val transactor: Transactor,
    private val clock: Clock,
    private val gson: Gson,
) : EasyPostServiceApi, ResettableFake {
    private val shipmentMap = mutableMapOf<String, EasyPostShipment>()
    private val pickupMap = mutableMapOf<String, EasyPostPickup>()
    private val unavailablePickupDates = mutableListOf<String>()
    private var cutoffTime: LocalTime? = null
    private var nextCutoffTime: LocalTime? = null
    private val boughtInsurance = mutableMapOf<String, String>()
    private val deliveredTrackCodes = mutableSetOf<String>()
    private val inTransitTrackingCodes = mutableSetOf<String>()
    private val orderMap = mutableMapOf<String, EasyPostOrder>()
    private val addresses = mutableMapOf<String, EasyPostAddress>()
    private val endShippers = mutableMapOf<String, EasyPostEndShipperResponse>()

    val trackers = mutableMapOf<String, EasyPostTracker>()
    val trackersByTrackingCode = mutableMapOf<String, EasyPostTracker>()
    val trackerCreationAttempts = mutableListOf<TrackerCreationAttempt>()

    private var mockTrackerCodeAndCarrier: Pair<String, ShipmentCarrier?>? = null
    fun mockTrackerCarrierResponse(trackerCode: String, carrier: ShipmentCarrier?) {
        mockTrackerCodeAndCarrier = trackerCode to carrier
    }

    // List<Pair<Shipment, Buy time>>
    val boughtShipments = mutableListOf<Pair<EasyPostShipment, DateTime>>()
    private val boughtPickups = mutableListOf<EasyPostPickup>()

    val lastCreateEndShipperRequest: EasyPostCreateEndShipperRequest?
        get() = lastRequests[EasyPostEndpoints.CREATE_END_SHIPPER]?.firstOrNull() as EasyPostCreateEndShipperRequest?

    val lastCreateOrderRequest: EasyPostCreateOrderRequest?
        get() = lastRequests[EasyPostEndpoints.CREATE_ORDER]?.firstOrNull() as EasyPostCreateOrderRequest?

    @Suppress("UNCHECKED_CAST")
    val pastCreateOrderRequests: List<EasyPostCreateOrderRequest>
        get() = lastRequests[EasyPostEndpoints.CREATE_ORDER] as List<EasyPostCreateOrderRequest>

    val lastBoughtShipment: EasyPostShipment
        get() = boughtShipments.last().first

    val lastBoughtPickup: EasyPostPickup?
        get() = boughtPickups.lastOrNull()

    private var lastShipmentId: String? = null

    var availableRateBuilders = defaultAvailableRateBuilders()

    var availableCarrierMessages = listOf<EasyPostMessage>()

    // Formatted error messages
    private var nextBuyPickupFailMessage: String? = null
    private var nextGetTrackerFailMessage: String? = null
    private var nextCreateTrackerFailMessage: String? = null
    private var nextCreateTrackerErrorCode: String? = null
    private var nextCreateTrackerErrorMessage: String? = null
    private var nextRefundShipmentFailMessage: String? = null
    private var nextRefundShipmentFailCode: String? = null

    // One-shot override for the carrier reported by the next bought shipment's selected_rate and tracker.
    private var nextBoughtShipmentCarrier: String? = null

    // Unformatted error messages
    private var nextBuyOrderFailMessage: String? = null
    private var nextBuyOrderFailWithSuccessStatusCode: Boolean = false
    private var nextCreateOrderFailMessage: String? = null

    // Structured errors
    private var nextBuyOrderFailError: EasyPostError.Error? = null
    private var nextCreateOrderFailError: EasyPostError.Error? = null
    private var nextCreateEndShipperError: EasyPostError.Error? = null
    private var nextUpdateEndShipperError: EasyPostError.Error? = null
    private var nextBuyInsuranceError: EasyPostError.Error? = null
    private var nextCreateUpsDapCarrierAccountError: EasyPostError.Error? = null

    private var nextBuyOrderThrowsTimeout: Boolean = false
    private var nextCreateTrackerStatus: EasyPostTracker.Status? = null

    private var nextAddress: EasyPostAddress? = null
    private var nextAddressVerification: EasyPostAddressVerification? = null

    val orders: List<EasyPostOrder>
        get() = orderMap.values.toList()

    val responseQueue: Map<EasyPostEndpoints, ArrayDeque<FakeEasyPostResponse?>> = mapOf(
        EasyPostEndpoints.CREATE_ORDER to ArrayDeque(),
        EasyPostEndpoints.CREATE_ADDRESS to ArrayDeque(),
        EasyPostEndpoints.GET_ADDRESS to ArrayDeque(),
        EasyPostEndpoints.GET_ORDER to ArrayDeque(),
        EasyPostEndpoints.GET_SHIPMENT to ArrayDeque(),
        EasyPostEndpoints.CREATE_SHIPMENT to ArrayDeque(),
        EasyPostEndpoints.REFUND_SHIPMENT to ArrayDeque(),
        EasyPostEndpoints.BUY_SHIPMENT to ArrayDeque(),
        EasyPostEndpoints.CREATE_PICKUP to ArrayDeque(),
        EasyPostEndpoints.CANCEL_PICKUP to ArrayDeque(),
        EasyPostEndpoints.BUY_PICKUP to ArrayDeque(),
        EasyPostEndpoints.CREATE_TRACKER to ArrayDeque(),
        EasyPostEndpoints.GET_TRACKER to ArrayDeque(),
        EasyPostEndpoints.GET_TRACKERS to ArrayDeque(),
        EasyPostEndpoints.BUY_ORDER to ArrayDeque(),
        EasyPostEndpoints.CREATE_CUSTOMS_INFO to ArrayDeque(),
        EasyPostEndpoints.GET_USER to ArrayDeque(),
        EasyPostEndpoints.CREATE_END_SHIPPER to ArrayDeque(),
    )

    // This member tracks the last requests made to these endpoints so that
    // test code can verify that the API was called with the right parameters.
    private var lastRequests: MutableMap<EasyPostEndpoints, List<Any?>> = mutableMapOf()

    fun setShippingRate(
        rate: String,
        currency: String,
        carrier: ShipmentCarrier = ShipmentCarrier.USPS,
        service: String? = null,
    ) {
        val name = carrier.easyPostName
        availableRateBuilders = mapOf(
            name to EasyPostRate(
                carrier = name,
                service = service ?: name,
                rate = rate,
                retail_rate = rate,
                list_rate = rate,
                currency = currency,
                list_currency = currency,
                retail_currency = currency,
                carrier_account_id = "${name}_carrier_account_id",
                id = name,
            ),
        )
    }

    fun failNextBuyPickup(message: String) {
        nextBuyPickupFailMessage = message
    }

    fun failNextGetTrackerRequest(message: String) {
        nextGetTrackerFailMessage = message
    }

    fun failNextCreateTrackerRequest(message: String) {
        nextCreateTrackerFailMessage = message
    }

    fun failNextCreateTrackerRequestWithError(code: String, message: String) {
        nextCreateTrackerErrorCode = code
        nextCreateTrackerErrorMessage = message
    }

    fun failNextRefundShipment(message: String, code: String? = "") {
        nextRefundShipmentFailMessage = message
        nextRefundShipmentFailCode = code
    }

    fun failNextBuyOrderWithError(error: EasyPostError.Error, hasSuccessStatusCode: Boolean = false) {
        nextBuyOrderFailError = error
        nextBuyOrderFailWithSuccessStatusCode = hasSuccessStatusCode
    }

    fun failNextBuyOrderWithMessage(message: String, hasSuccessStatusCode: Boolean = false) {
        nextBuyOrderFailMessage = message
        nextBuyOrderFailWithSuccessStatusCode = hasSuccessStatusCode
    }

    fun failNextBuyOrderWithTimeout() {
        nextBuyOrderThrowsTimeout = true
    }

    fun failNextCreateOrderWithError(error: EasyPostError.Error) {
        nextCreateOrderFailError = error
    }

    fun failNextCreateOrderWithMessage(message: String) {
        nextCreateOrderFailMessage = message
    }

    fun failNextCreateEndShipperWithError(error: EasyPostError.Error) {
        nextCreateEndShipperError = error
    }

    fun failNextUpdateEndShipperWithError(error: EasyPostError.Error) {
        nextUpdateEndShipperError = error
    }

    fun failNextBuyShipmentInsuranceWithError(error: EasyPostError.Error) {
        nextBuyInsuranceError = error
    }

    fun failNextCreateUpsDapCarrierAccountWithError(error: EasyPostError.Error) {
        nextCreateUpsDapCarrierAccountError = error
    }

    fun fakeNextAddress(address: EasyPostAddress) {
        nextAddress = address
    }

    fun fakeNextAddressVerification(verification: EasyPostAddressVerification) {
        nextAddressVerification = verification
    }

    fun fakeNextCreateTrackerStatus(status: EasyPostTracker.Status) {
        nextCreateTrackerStatus = status
    }

    fun enqueueResponse(endpoint: EasyPostEndpoints, response: FakeEasyPostResponse?) {
        responseQueue.getValue(endpoint).add(response)
    }

    fun enqueueRateResponse(
        ratesByParcel: Map<EasyPostParcel, List<EasyPostRate>>,
        messages: List<EasyPostMessage> = listOf(),
        fromAddress: EasyPostAddress? = null,
        toAddress: EasyPostAddress? = null,
    ) {
        val orderId = "order_${UUID.randomUUID()}"
        val shipments = mutableListOf<EasyPostShipment>()
        for ((parcel, rates) in ratesByParcel) {
            val shipmentId = TokenCharGenerators.SECURE.generate()
            val shipment = EasyPostShipment(
                id = shipmentId,
                order_id = orderId,
                rates = rates,
                parcel = parcel,
                from_address = fromAddress,
                to_address = toAddress,
            )
            shipments.add(shipment)
            shipmentMap[shipmentId] = shipment
        }

        val order = EasyPostOrder(
            id = orderId,
            shipments = shipments,
            messages = messages,
            fromAddress = fromAddress,
            toAddress = toAddress,
        )
        val body = gson.toJson(order)
        enqueueResponse(
            endpoint = EasyPostEndpoints.CREATE_ORDER,
            response = FakeEasyPostSuccess(
                gson = gson,
                body = body,
            ),
        )
        orderMap[order.id!!] = order
    }

    fun clearLastRequests() {
        lastRequests = mutableMapOf()
    }

    fun clearQueues() {
        responseQueue.values.forEach { it.clear() }
    }

    override fun reset() {
        shipmentMap.clear()
        pickupMap.clear()
        unavailablePickupDates.clear()
        cutoffTime = null
        nextCutoffTime = null
        boughtInsurance.clear()
        deliveredTrackCodes.clear()
        inTransitTrackingCodes.clear()
        orderMap.clear()
        addresses.clear()
        endShippers.clear()
        trackers.clear()
        trackersByTrackingCode.clear()
        trackerCreationAttempts.clear()
        mockTrackerCodeAndCarrier = null
        boughtShipments.clear()
        boughtPickups.clear()
        lastShipmentId = null
        availableRateBuilders = defaultAvailableRateBuilders()
        availableCarrierMessages = listOf()
        nextBuyPickupFailMessage = null
        nextGetTrackerFailMessage = null
        nextCreateTrackerFailMessage = null
        nextCreateTrackerErrorCode = null
        nextCreateTrackerErrorMessage = null
        nextRefundShipmentFailMessage = null
        nextRefundShipmentFailCode = null
        nextBuyOrderFailMessage = null
        nextBuyOrderFailWithSuccessStatusCode = false
        nextCreateOrderFailMessage = null
        nextBuyOrderFailError = null
        nextCreateOrderFailError = null
        nextCreateEndShipperError = null
        nextUpdateEndShipperError = null
        nextBuyInsuranceError = null
        nextCreateUpsDapCarrierAccountError = null
        nextBuyOrderThrowsTimeout = false
        nextCreateTrackerStatus = null
        nextAddress = null
        nextAddressVerification = null
        nextBoughtShipmentCarrier = null
        clearLastRequests()
        clearQueues()
    }

    override fun createAddress(
        request: EasyPostCreateAddressRequest,
    ): Call<EasyPostAddress?> = withQueuedResponse(EasyPostEndpoints.CREATE_ADDRESS) {
        check(!transactor.inTransaction())
        require(request.address!!.id == null)
        val fixAddress = request.verify?.contains("delivery") == true
        if (request.address!!.zip == "INVALID" && fixAddress) {
            return FakeFailedCall(errorBody = "{\"error\":{\"message\":\"Invalid zip code\",\"errors\":[]}}")
        }
        val state = if (nextAddress?.state != null && fixAddress) {
            nextAddress?.state
        } else {
            request.address!!.state
        }
        val city = if (nextAddress?.city != null && fixAddress) {
            nextAddress?.city
        } else {
            request.address!!.city
        }
        val zip = if (nextAddress?.zip != null && fixAddress) {
            nextAddress?.zip
        } else {
            request.address!!.zip
        }
        val residential = if (nextAddress?.residential != null && fixAddress) {
            nextAddress?.residential
        } else {
            request.address!!.residential
        }

        val id = nextAddress?.id ?: TokenCharGenerators.SECURE.generate()

        val updated = request.address!!.copy(
            id = id,
            verifications = if (nextAddressVerification != null && fixAddress) {
                mapOf("delivery" to nextAddressVerification!!)
            } else {
                mapOf()
            },
            state = state,
            city = city,
            zip = zip,
            residential = residential,
        )
        nextAddress = null
        nextAddressVerification = null
        addresses[updated.id!!] = updated
        return FakeCall.mock { Response.success(updated) }
    }

    override fun getAddress(
        addressId: String,
    ): Call<EasyPostAddress?> = withQueuedResponse(EasyPostEndpoints.GET_ADDRESS) {
        check(!transactor.inTransaction())
        return FakeCall.mock { Response.success(addresses[addressId]) }
    }

    override fun getOrder(
        orderId: String,
    ): Call<EasyPostOrder?> = withQueuedResponse(EasyPostEndpoints.GET_ORDER) {
        check(!transactor.inTransaction())
        return FakeCall.mock { Response.success(orderMap[orderId]) }
    }

    override fun getShipment(
        shipmentId: String,
    ): Call<EasyPostShipment?> = withQueuedResponse(EasyPostEndpoints.GET_SHIPMENT) {
        check(!transactor.inTransaction())
        return FakeCall.mock { Response.success(shipmentMap[shipmentId]) }
    }

    fun setShipmentRefundStatus(shipmentId: String, refundStatus: RefundStatus) {
        val shipment = shipmentMap.getValue(shipmentId)

        val refundedShipment = shipment.copy(id = shipmentId, refund_status = refundStatus)

        shipmentMap[shipmentId] = refundedShipment
    }

    override fun refundShipment(
        shipmentId: String,
    ): Call<EasyPostShipment> = withQueuedResponse(EasyPostEndpoints.REFUND_SHIPMENT) {
        check(!transactor.inTransaction())
        if (nextRefundShipmentFailMessage != null) {
            val message = nextRefundShipmentFailMessage
            val code = nextRefundShipmentFailCode
            nextRefundShipmentFailMessage = null
            nextRefundShipmentFailCode = null
            return FakeFailedCall(errorBody = "{\"error\":{\"code\":\"${code}\",\"message\":\"$message\",\"errors\":[]}}")
        }

        val shipment = shipmentMap[shipmentId]
            ?: return FakeFailedCall(errorBody = createEasyPostErrorMessageBody("Invalid shipment ID"))

        val refundedShipment = shipment.copy(id = shipmentId, refund_status = RefundStatus.submitted)

        shipmentMap[shipmentId] = refundedShipment

        return FakeCall.mock { Response.success(refundedShipment) }
    }

    private fun doBuyShipment(
        shipmentId: String,
        rateId: String,
        amountToInsure: String?,
        isFirstShipment: Boolean,
    ): Call<EasyPostShipment> {
        check(!transactor.inTransaction())

        val shipment = shipmentMap[shipmentId]
            ?: return FakeFailedCall(errorBody = createEasyPostErrorMessageBody("Invalid shipment ID"))
        lastShipmentId = shipmentId

        if (isFirstShipment && shipment.from_address!!.country != shipment.to_address!!.country
            && (shipment.customs_info == null || shipment.customs_info!!.customs_items.isEmpty())
        ) {
            return FakeFailedCall(errorBody = createEasyPostErrorMessageBody("Unable to proceed, 'customs_info' is required"))
        }

        if (shipment.from_address!!.country == shipment.to_address!!.country
            && shipment.customs_info != null
            && shipment.from_address!!.country != "US"
            && shipment.from_address!!.country != "GB"
        ) {
            return FakeFailedCall(
                errorBody = createEasyPostErrorMessageBody(
                    "Unable to proceed, no `customs_info` should be provided for domestic orders outside of the USA",
                ),
            )
        }

        val trackingCode = if (FAKE_TRACKING_CODES.contains(shipment.from_address!!.street2)) {
            shipment.from_address!!.street2
        } else {
            // Easy post tracking codes must not be all letters
            TokenCharGenerators.SECURE.generate() + "1"
        }

        val rateCarrier = availableRateBuilders.values.firstOrNull { it.id == rateId }?.carrier
        val effectiveCarrier = nextBoughtShipmentCarrier ?: rateCarrier
        nextBoughtShipmentCarrier = null
        var tracker: EasyPostTracker? = null
        try {
            tracker = createTracker(trackingCode!!, effectiveCarrier ?: "fedex").execute().body()
        } catch (e: IOException) {
            e.printStackTrace()
        }
        val commercialInvoice = if (shipment.customs_info != null) {
            EasyPostForm(
                form_url = FAKE_COMMERCIAL_INVOICE_URL,
                form_type = "commercial_invoice",
                submitted_electronically = isEligibleToUploadDocuments(shipment),
            )
        } else {
            null
        }
        val boughtShipment = shipment.copy(
            id = shipmentId,
            rates = availableRateBuilders.values.map { it.copy(shipment_id = shipmentId) },
            postage_label = EasyPostPostageLabel("www.s3-amazon.com/label/" + TokenCharGenerators.SECURE.generate()),
            selected_rate = availableRateBuilders.getValue(rateId).copy(shipment_id = shipmentId, carrier = effectiveCarrier),
            // We use street2 to request a shipment with a fake tracking code
            tracking_code = trackingCode,
            tracker = tracker,
            forms = if (commercialInvoice != null) listOf(commercialInvoice) else shipment.forms,
        )
        boughtShipments.add(Pair(boughtShipment, clock.currentDateTime()))
        if (amountToInsure != null) boughtInsurance[shipmentId] = amountToInsure

        return FakeCall.mock { Response.success(boughtShipment) }
    }

    private fun isEligibleToUploadDocuments(shipment: EasyPostShipment): Boolean {
        val euCountries = GeoConstraints.EU_GEOCONSTRAINT.countryGroup!!.getMemberCountries()
        val fromCountry = Country.fromIsoCode(shipment.from_address!!.country)
        val toCountry = Country.fromIsoCode(shipment.to_address!!.country)
        val isDomestic = fromCountry == toCountry
        val isIntraEu = euCountries.contains(fromCountry) && euCountries.contains(toCountry)
        // Rule is a bit more complex, depends on countries eligibility for each carrier as well
        // but this should be enough for testing purposes
        return !isDomestic && !isIntraEu
    }

    private fun isPickupDateUnavailable(earliestLocalPickupAt: String): Boolean {
        return unavailablePickupDates.any { earliestLocalPickupAt.startsWith(it) }
    }

    private fun isPickupTimeInvalid(latestLocalPickupAt: String): Boolean {
        return cutoffTime != null
            && latestLocalPickupAt
                .toFormattedScheduledPickupDate()
                .toLocalTime()
                .isAfter(cutoffTime)
    }

    override fun createPickup(
        request: EasyPostCreatePickupRequest,
    ): Call<EasyPostPickup> = withQueuedResponse(EasyPostEndpoints.CREATE_PICKUP) {
        check(!transactor.inTransaction())
        if (isPickupDateUnavailable(request.pickup!!.min_datetime!!)) {
            val error = EasyPostError(
                error = EasyPostError.Error(code = "PICKUP.BUY.FAILED", message = "Pickup Date not a working day."),
            )
            return FakeFailedCall(errorBody = gson.toJson(error))
        }
        if (isPickupTimeInvalid(request.pickup!!.max_datetime!!)) {
            val error = EasyPostError(
                error = EasyPostError.Error(code = "PICKUP.BUY.FAILED", message = "Ready Time after Cutoff Time"),
            )
            return FakeFailedCall(errorBody = gson.toJson(error))
        }

        val id = TokenCharGenerators.SECURE.generate()
        val pickup = EasyPostPickup(
            pickup_rates = listOf(
                EasyPostPickupRate(
                    id = TokenCharGenerators.SECURE.generate(),
                    mode = EasyPostMode.production,
                    service = "Future-day Pickup",
                    carrier = "FedEx",
                    rate = "1.00",
                    currency = "USD",
                ),
            ),
            address = request.pickup!!.address,
            id = id,
            is_account_address = request.pickup!!.is_account_address,
            min_datetime = request.pickup!!.min_datetime,
            max_datetime = request.pickup!!.max_datetime,
            status = EasyPostPickup.Status.scheduled,
        )

        pickupMap[id] = pickup
        return FakeCall.mock { Response.success(pickup) }
    }

    override fun cancelPickup(
        pickupId: String,
    ): Call<EasyPostPickup> = withQueuedResponse(EasyPostEndpoints.CANCEL_PICKUP) {
        check(!transactor.inTransaction())
        val existingPickup = pickupMap[pickupId] ?: throw IllegalStateException("No pickup found with ID $pickupId")

        val canceledPickup = existingPickup.copy(status = EasyPostPickup.Status.canceled)
        pickupMap[pickupId] = canceledPickup
        return FakeCall.mock { Response.success(canceledPickup) }
    }

    override fun buyPickup(
        pickupId: String,
        carrier: String,
        service: String,
    ): Call<EasyPostPickup> = withQueuedResponse(EasyPostEndpoints.BUY_PICKUP) {
        check(!transactor.inTransaction())
        if (nextCutoffTime != null) {
            updateCutoffTime(nextCutoffTime!!)
            nextCutoffTime = null
        }
        if (nextBuyPickupFailMessage != null) {
            val message = nextBuyPickupFailMessage ?: ""
            nextBuyPickupFailMessage = null
            return FakeFailedCall(errorBody = createEasyPostErrorMessageBody(message))
        }
        val pickup = pickupMap.getValue(pickupId)
        val tooShortStreetLineIndex = pickup.address.indexOfStreetLineBelowCarrierMinimum()
        if (tooShortStreetLineIndex != null) {
            return FakeFailedCall(
                errorBody = createEasyPostErrorMessageBody(
                    message = "streetLines.$tooShortStreetLineIndex: ensure this value has at least " +
                        "$MIN_CARRIER_STREET_LINE_LENGTH characters",
                    code = "PICKUP.BUY.FAILED",
                ),
            )
        }
        check(pickup.pickup_rates[0].carrier == carrier)
        check(pickup.pickup_rates[0].service == service)
        boughtPickups.add(pickup)
        return FakeCall.mock { Response.success(pickup) }
    }

    override fun createTracker(
        trackingCode: String,
        carrier: String?,
    ): Call<EasyPostTracker?> = withQueuedResponse(EasyPostEndpoints.CREATE_TRACKER) {
        check(!transactor.inTransaction())

        if (nextCreateTrackerErrorCode != null) {
            val code = nextCreateTrackerErrorCode!!
            val message = nextCreateTrackerErrorMessage ?: ""
            nextCreateTrackerErrorCode = null
            nextCreateTrackerErrorMessage = null
            return FakeFailedCall(errorBody = createEasyPostErrorMessageBody(message = message, code = code))
        }

        if (nextCreateTrackerFailMessage != null) {
            nextCreateTrackerFailMessage = null
            return FakeCall.mock { Response.success(null) }
        }

        if (nextCreateTrackerStatus != null) {
            val tracker = EasyPostTracker(
                id = "trk_" + UUID.randomUUID().toString().remove('-'),
                tracking_code = trackingCode,
                status = nextCreateTrackerStatus,
                weight = 1f,
                shipment_id = "potato",
                carrier = carrier,
                tracking_details = listOf(),
                public_url = EASYPOST_DEFAULT_TRACKING_URL,
                est_delivery_date = if (nextCreateTrackerStatus == delivered) "2025-04-09T20:40:17Z" else null,
            )
            nextCreateTrackerStatus = null // reset the Status
            return FakeCall.mock { Response.success(tracker) }
        }

        trackerCreationAttempts.add(TrackerCreationAttempt(trackingCode, carrier?.let { ShipmentCarrier.carrierFromString(it) }))

        val tracker = if (mockTrackerCodeAndCarrier != null) {
            require(trackingCode == mockTrackerCodeAndCarrier!!.first) {
                "Requesting a tracking code which is not being mocked"
            }
            logger.info("returning mocked tracker for $mockTrackerCodeAndCarrier")

            if (mockTrackerCodeAndCarrier!!.second == null) {
                null
            } else {
                EasyPostTracker(
                    id = "trk_" + UUID.randomUUID().toString().remove('-'),
                    tracking_code = trackingCode,
                    status = EasyPostTracker.Status.in_transit,
                    weight = 1f,
                    shipment_id = "potato",
                    carrier = mockTrackerCodeAndCarrier!!.second!!.easyPostName,
                    tracking_details = listOf(),
                    public_url = EASYPOST_DEFAULT_TRACKING_URL,
                )
            }
        } else {
            createNewTracker(trackingCode, carrier)
        }

        if (tracker != null) {
            trackers[tracker.id!!] = tracker

            // In their latest API, EasyPost also stores trackers by tracking code
            tracker.tracking_code?.let { trackersByTrackingCode[it] = tracker }
        }
        return FakeCall.mock { Response.success(tracker) }
    }

    override fun getTracker(
        trackerId: String,
    ): Call<EasyPostTracker?> = withQueuedResponse(EasyPostEndpoints.GET_TRACKER) {
        check(!transactor.inTransaction())

        if (nextGetTrackerFailMessage != null) {
            return FakeCall.mock { Response.success(null) }
        }

        val existingTracker = trackers[trackerId] ?: return FakeCall.mock { Response.success(null) }
        val shipment = boughtShipments.firstOrNull { boughtShipment ->
            boughtShipment.first.tracking_code.equals(existingTracker.tracking_code, ignoreCase = true)
                && boughtShipment.first.tracker!!.carrier.equals(existingTracker.carrier, ignoreCase = true)
        }?.first ?: return FakeCall.mock { Response.success(existingTracker) }

        val tracker = createTracker(shipment.tracking_code!!, shipment.tracker!!.carrier).execute().body()
        return FakeCall.mock { Response.success(tracker) }
    }

    override fun getTrackers(
        trackingCode: String,
    ): Call<List<EasyPostTracker>> = withQueuedResponse(EasyPostEndpoints.GET_TRACKERS) {
        check(!transactor.inTransaction())

        if (nextGetTrackerFailMessage != null) {
            return FakeCall.mock { Response.success(listOf()) }
        }

        val existingTracker = trackersByTrackingCode[trackingCode] ?: return FakeCall.mock { Response.success(null) }
        val shipment = boughtShipments.firstOrNull { boughtShipment ->
            boughtShipment.first.tracking_code.equals(existingTracker.tracking_code, ignoreCase = true)
                && boughtShipment.first.tracker!!.carrier.equals(existingTracker.carrier, ignoreCase = true)
        }?.first ?: return FakeCall.mock { Response.success(listOf(existingTracker)) }

        val tracker = createTracker(shipment.tracking_code!!, shipment.tracker!!.carrier).execute().body()
        return FakeCall.mock { Response.success(listOf(tracker!!)) }
    }

    override fun buyOrder(
        orderId: String,
        carrier: String,
        service: String,
    ): Call<EasyPostOrder> = withQueuedResponse(EasyPostEndpoints.BUY_ORDER) {
        check(!transactor.inTransaction())

        if (nextBuyOrderThrowsTimeout) {
            nextBuyOrderThrowsTimeout = false
            throw InterruptedIOException("timeout")
        }

        if (nextBuyOrderFailError != null || nextBuyOrderFailMessage != null) {
            val errorBody = nextBuyOrderFailError?.let { gson.toJson(EasyPostError(it)) } ?: nextBuyOrderFailMessage!!
            val error = nextBuyOrderFailError ?: EasyPostError.Error(message = nextBuyOrderFailMessage)
            nextBuyOrderFailError = null
            nextBuyOrderFailMessage = null
            return if (nextBuyOrderFailWithSuccessStatusCode) {
                nextBuyOrderFailWithSuccessStatusCode = false
                FakeCall.mock { Response.success(EasyPostOrder(error = error)) }
            } else {
                FakeFailedCall(code = 400, errorBody = errorBody)
            }
        }

        val order = orderMap.getValue(orderId)
        check(
            carrier != ShipmentCarrier.FEDEX.easyPostName ||
                (order.fromAddress!!.phone?.isNotEmpty() == true && order.toAddress!!.phone?.isNotEmpty() == true),
        )
        if (order.toAddress == null || order.fromAddress == null) {
            return FakeFailedCall(
                errorBody = createEasyPostErrorMessageBody("Unable to complete shipment purchase: Missing from or to address."),
            )
        }
        if (
            order.toAddress!!.zip == "INVALID"
            || order.fromAddress!!.zip == "INVALID"
            || order.fromAddress!!.zip == "FIX_ZIP"
            || order.toAddress!!.zip == "FIX_ZIP"
        ) {
            return FakeFailedCall(
                errorBody = createEasyPostErrorMessageBody(
                    "Unable to complete shipment purchase: " +
                        "Rate mismatch during purchase: Re-rate shipment and retry purchase.",
                ),
            )
        }

        if (
            order.shipments.any { shipment ->
                shipment.parcel?.weight != null
                    && shipment.customs_info != null
                    && shipment.customs_info!!.customs_items.all { it.weight != null }
                    && shipment.customs_info!!.customs_items.sumOf { it.weight!!.toDouble() } >
                    shipment.parcel!!.weight!!.toDouble()
            }
        ) {
            return FakeFailedCall(
                errorBody = createEasyPostErrorMessageBody(
                    code = "SHIPMENT.POSTAGE.FAILURE",
                    message = "FedEx returned error: Total commodities weight is greater than package or shipment weight",
                ),
            )
        }

        var shipmentPurchased = 0
        val processedShipments = mutableListOf<EasyPostShipment>()
        for (shipment in order.shipments) {
            val rateId = shipment.rates.firstOrNull { it.carrier == carrier && it.service == service }?.id
            if (rateId != null) {
                shipmentPurchased++
                val result = doBuyShipment(shipment.id!!, rateId, null, isFirstShipment = false)
                    .safeExecute(logErrors = false)
                processedShipments.add(result.success ?: return FakeFailedCall(errorBody = result.failure))
            } else if (shipmentPurchased == 0) {
                return FakeFailedCall(errorBody = createEasyPostErrorMessageBody("No rates for $carrier $service"))
            } else {
                processedShipments.add(shipment)
            }
        }

        return FakeCall.mock {
            Response.success(order.copy(shipments = processedShipments))
        }
    }

    override fun createOrder(
        request: EasyPostCreateOrderRequest,
    ): Call<EasyPostOrder> = withQueuedResponse(EasyPostEndpoints.CREATE_ORDER, request) {
        check(!transactor.inTransaction())

        if (nextCreateOrderFailError != null || nextCreateOrderFailMessage != null) {
            val errorBody = nextCreateOrderFailError?.let { gson.toJson(EasyPostError(it)) } ?: nextCreateOrderFailMessage!!
            nextCreateOrderFailError = null
            nextCreateOrderFailMessage = null
            return FakeFailedCall(code = 400, errorBody = errorBody)
        }

        val orderId = UUID.randomUUID().toString().remove('-')
        var order = request.order!!.copy(
            id = orderId,
            shipments = request.order!!.shipments.map { shipment ->
                val result = createShipment(
                    EasyPostCreateShipmentRequest(
                        shipment = shipment.copy(
                            is_return = shipment.is_return ?: request.order!!.isReturn,
                            to_address = shipment.to_address ?: request.order!!.toAddress,
                            from_address = shipment.from_address ?: request.order!!.fromAddress,
                            order_id = orderId,
                        ),
                    ),
                )
                    .safeExecute(logErrors = false)
                result.success ?: return FakeFailedCall(errorBody = result.failure)
            },
        )
        val dhlTotalCost = order.shipments.asSequence()
            .flatMap { it.rates }
            .filter { rate -> rate.carrier == ShipmentCarrier.DHL_EXPRESS.easyPostName }
            .sumOf { it.rate!!.toDouble() }
            .toString()
        order = order.copy(
            messages = availableCarrierMessages,
            shipments = order.shipments.mapIndexed { index, shipment ->
                shipment.copy(
                    rates = if (index == 0) {
                        listOfNotNull(
                            shipment.rates.singleOrNull { rate -> rate.carrier == ShipmentCarrier.DHL_EXPRESS.easyPostName }
                                ?.copy(rate = dhlTotalCost),
                        ) + shipment.rates.filter { rate -> rate.carrier != ShipmentCarrier.DHL_EXPRESS.easyPostName }
                    } else {
                        shipment.rates.filter { rate -> rate.carrier != ShipmentCarrier.DHL_EXPRESS.easyPostName }
                    },
                )
            },
        )
        orderMap[order.id!!] = order
        return FakeCall.mock { Response.success(order) }
    }

    override fun getUser(): Call<EasyPostUser?> = withQueuedResponse(EasyPostEndpoints.GET_USER) {
        check(!transactor.inTransaction())
        return FakeCall.mock {
            Response.success(
                EasyPostUser(
                    id = "FAKE_USER_ID",
                    balance = "1000.00000",
                    recharge_threshold = "250.00",
                ),
            )
        }
    }

    override fun createEndShipper(
        request: EasyPostCreateEndShipperRequest,
    ): Call<EasyPostEndShipperResponse> = withQueuedResponse(EasyPostEndpoints.CREATE_END_SHIPPER, request) {
        if (nextCreateEndShipperError != null) {
            val error = nextCreateEndShipperError
            nextCreateEndShipperError = null
            return FakeFailedCall(code = 400, errorBody = gson.toJson(EasyPostError(error)))
        }

        val easyPostAddress = request.address
            ?: return FakeFailedCall(
                errorBody = "{\"error\":{\"code\":\"ADDRESS.VERIFY.FAILURE\","
                    + "\"message\":\"Unable to verify address\",\"errors\":[]}}",
            )

        val endShipperId = "es_" + UUID.randomUUID().toString().remove('-')
        val endShipper = EasyPostEndShipperResponse(
            id = endShipperId,
            street1 = easyPostAddress.street1,
            street2 = easyPostAddress.street2,
            city = easyPostAddress.city,
            state = easyPostAddress.state,
            zip = easyPostAddress.zip,
            country = easyPostAddress.country,
            name = easyPostAddress.name,
            company = easyPostAddress.company,
            phone = easyPostAddress.phone,
            email = easyPostAddress.email,
            object_ = "EndShipper",
        )

        endShippers[endShipperId] = endShipper
        return FakeCall.mock { Response.success(endShipper) }
    }

    override fun updateEndShipper(
        endShipperId: String,
        request: EasyPostUpdateEndShipperRequest,
    ): Call<EasyPostEndShipperResponse> {
        endShippers[endShipperId] ?: return FakeFailedCall(
            errorBody = "{\"error\":{\"code\":\"PARAMETER.INVALID_TYPE\","
                + "\"message\":\"Wrong parameter type.\",\"errors\":[]}}",
        )
        if (nextUpdateEndShipperError != null) {
            val error = nextUpdateEndShipperError
            nextUpdateEndShipperError = null
            return FakeFailedCall(code = 400, errorBody = gson.toJson(EasyPostError(error)))
        }

        val easyPostAddress = request.address!!
        val endShipper = EasyPostEndShipperResponse(
            id = endShipperId,
            street1 = easyPostAddress.street1,
            street2 = easyPostAddress.street2,
            city = easyPostAddress.city,
            state = easyPostAddress.state,
            zip = easyPostAddress.zip,
            country = easyPostAddress.country,
            name = easyPostAddress.name,
            company = easyPostAddress.company,
            phone = easyPostAddress.phone,
            email = easyPostAddress.email,
            object_ = "EndShipper",
        )

        endShippers[endShipperId] = endShipper
        return FakeCall.mock { Response.success(endShipper) }
    }

    override fun getEndShipper(endShipperId: String): Call<EasyPostEndShipperResponse> {
        endShippers[endShipperId] ?: throw IllegalStateException("No EndShipper found with ID $endShipperId")
        return FakeCall.mock { Response.success(endShippers[endShipperId]) }
    }

    override fun buyShipmentInsurance(
        shipmentId: String,
        request: EasyPostBuyShipmentInsuranceRequest,
    ): Call<EasyPostBuyShipmentInsuranceResponse> {
        if (request.amount!! >= 5000) {
            return FakeFailedCall(
                errorBody = createEasyPostErrorMessageBody(
                    message = "We're sorry, the amount provided is greater than the maximum allowed.",
                    code = "INSURANCE.AMOUNT.ABOVE_MAXIMUM",
                ),
            )
        }

        if (nextBuyInsuranceError != null) {
            val errorBody = gson.toJson(EasyPostError(nextBuyInsuranceError))
            nextBuyInsuranceError = null
            return FakeFailedCall(code = 400, errorBody = errorBody)
        }

        return FakeCall.mock {
            Response.success(
                EasyPostBuyShipmentInsuranceResponse(
                    id = shipmentId,
                    insurance = request.amount.toString(),
                ),
            )
        }
    }

    private fun createShipment(
        request: EasyPostCreateShipmentRequest,
    ): Call<EasyPostShipment> = withQueuedResponse(EasyPostEndpoints.CREATE_SHIPMENT) {
        check(!transactor.inTransaction())

        val hasValidDimensions = request.shipment!!.parcel!!.height != null
            && request.shipment!!.parcel!!.length != null
            && request.shipment!!.parcel!!.width != null
        val isPredefinedParcel = request.shipment!!.parcel!!.predefined_package != null
        if (request.shipment!!.parcel!!.weight == null
            || (
                !hasValidDimensions
                    // if predefinedPackageId exists, shouldn't be an issue if dimensions don't
                    && !isPredefinedParcel
                )
        ) {
            return FakeFailedCall(
                errorBody = "{\"error\":{\"code\":\"PARAMETER.INVALID_TYPE\","
                    + "\"message\":\"Must pass dimensions to EasyPost\",\"errors\":[]}}",
            )
        }
        val shipmentId = TokenCharGenerators.SECURE.generate()
        val shipment = request.shipment!!.copy(
            id = shipmentId,
            rates = availableRateBuilders.values.map { it.copy(shipment_id = shipmentId) },
        )
        shipmentMap[shipmentId] = shipment
        return FakeCall.mock { Response.success(shipment) }
    }

    /** Marks a date in the YYYY-MM-dd format as unavailable for pickup.  */
    fun addUnavailablePickupDate(date: String) {
        unavailablePickupDates.add(date)
    }

    fun updateCutoffTime(time: LocalTime) {
        cutoffTime = time
    }

    fun updateCutoffTimeBeforeNextBuyPickup(time: LocalTime) {
        nextCutoffTime = time
    }

    fun replaceTracker(tracker: EasyPostTracker) {
        trackers[tracker.id!!] = tracker
    }

    fun markInTransit(trackingCode: String) {
        inTransitTrackingCodes.add(trackingCode)
        // update the existing tracker if it exists
        val trackingId = trackers.values.singleOrNull { it.tracking_code == trackingCode }?.id
        val carrier = trackers.values.singleOrNull { it.tracking_code == trackingCode }?.carrier
        if (trackingId != null) {
            trackers[trackingId] = trackers.getValue(trackingId).copy(
                status = EasyPostTracker.Status.in_transit,
                tracking_details = createNewTracker(trackingCode, carrier)!!.tracking_details,
            )
        }
    }

    fun setNextBoughtShipmentCarrier(carrier: String) {
        nextBoughtShipmentCarrier = carrier
    }

    fun markDelivered(trackingCode: String) {
        deliveredTrackCodes.add(trackingCode)
        // update the existing tracker if it exists
        val trackingId = trackers.values.singleOrNull { it.tracking_code == trackingCode }?.id
        val carrier = trackers.values.singleOrNull { it.tracking_code == trackingCode }?.carrier
        if (trackingId != null) {
            trackers[trackingId] = trackers.getValue(trackingId).copy(
                status = delivered,
                tracking_details = createNewTracker(trackingCode, carrier)!!.tracking_details,
            )
        }
    }

    fun setEasypostShippingRates(rates: List<EasyPostShippingRate>) {
        availableRateBuilders = rates.associate { rate ->
            val id = "${rate.carrier}_${rate.service}"
            id to EasyPostRate(
                carrier = rate.carrier,
                carrier_account_id = "easypost_${id}_id",
                service = rate.service,
                rate = convertRateToString(rate.rate),
                retail_rate = rate.retailRate?.let { convertRateToString(it) },
                list_rate = rate.listRate?.let { convertRateToString(it) },
                currency = rate.currencyUnit.code,
                retail_currency = rate.currencyUnit.code,
                list_currency = rate.currencyUnit.code,
                id = id,
            )
        }
    }

    fun setRawEasypostShippingRates(rates: List<EasyPostRate>) {
        availableRateBuilders = rates.associateBy { rate -> rate.id!! }
    }

    private fun convertRateToString(rate: Long): String {
        return (rate / 100.0).roundToTwoDecimalPoints().toString()
    }

    /**
     * Convenience data class to allow easily mocking out a set of
     * fake shipping rates.
     * */
    data class EasyPostShippingRate(
        val carrier: String,
        val rate: Long,
        val listRate: Long?,
        val retailRate: Long?,
        val currencyUnit: CurrencyUnit,
        val service: String = "default",
    )

    private fun createEasyPostErrorMessageBody(message: String, code: String = "Easy.Post.Error"): String {
        return """{"error":{"code":"$code", "message":"$message","errors":[]}}"""
    }

    private fun createNewTracker(trackingCode: String, carrier: String?): EasyPostTracker? {
        val trackingId = "trk_" + UUID.randomUUID().toString().remove('-')
        // Check bought shipment map for shipment
        for ((shipment, second) in boughtShipments) {
            if (shipment.tracking_code == trackingCode) {
                val status: EasyPostTracker.Status
                val trackingDetails = ArrayList<EasyPostTrackingDetail>()

                // Mark bought shipment as delivered 1 week after
                val shipTime = second.plusDays(7)
                if (clock.currentDateTime().isAfter(shipTime)) {
                    status = delivered
                    trackingDetails.add(
                        EasyPostTrackingDetail(
                            "Package delivered",
                            status,
                            shipTime.toString(),
                            null,
                            EasyPostTrackingLocation("", "", "", ""),
                        ),
                    )
                } else {
                    status = when {
                        shipment.tracking_code in inTransitTrackingCodes -> EasyPostTracker.Status.in_transit
                        shipment.tracking_code == FAKE_TRACKING_CODE_IN_TRANSIT_AT_CURRENT_TIME -> EasyPostTracker.Status.in_transit
                        shipment.tracking_code in deliveredTrackCodes -> delivered
                        else -> EasyPostTracker.Status.pre_transit
                    }

                    trackingDetails.add(
                        EasyPostTrackingDetail(
                            "Package has arrived in SAN DIEGO sorting facility",
                            status,
                            clock.currentDateTime().toString(),
                            carrier,
                            EasyPostTrackingLocation(
                                "FOUNTAIN VALLEY",
                                "CA",
                                "US",
                                "92728",
                            ),
                        ),
                    )
                }

                return EasyPostTracker(
                    id = trackingId,
                    tracking_code = trackingCode,
                    status = status,
                    weight = shipment.parcel!!.weight,
                    shipment_id = shipment.id,
                    carrier = carrier,
                    tracking_details = trackingDetails,
                    public_url = EASYPOST_DEFAULT_TRACKING_URL,
                )
            }
        }

        if (FAKE_UPS_TRACKING_CODE == trackingCode && carrier != ShipmentCarrier.UPS.easyPostName) {
            return null
        }

        if (FAKE_ROYAL_MAIL_TRACKING_CODE == trackingCode && carrier != ShipmentCarrier.ROYAL_MAIL.easyPostName) {
            return null
        }

        if ((FAKE_DPD_TRACKING_CODE == trackingCode || FAKE_FULL_DPD_TRACKING_CODE == trackingCode)
            && carrier != ShipmentCarrier.DPDUK.easyPostName
        ) {
            return null
        }

        val lastDetailTime = arrayOf(clock.currentDateTime().minusDays(10))
        var incrementDayEveryEvent = true
        if (trackingCode == FAKE_TRACKING_CODE_IN_TRANSIT_2_DAYS_AFTER_CURRENT_TIME) {
            lastDetailTime[0] = clock.currentDateTime().plusDays(2)
            incrementDayEveryEvent = false
        } else if (
            !FAKE_TRACKING_CODES.contains(trackingCode) || trackingCode == FAKE_TRACKING_CODE_IN_TRANSIT_AT_CURRENT_TIME
        ) {
            lastDetailTime[0] = clock.currentDateTime()
            incrementDayEveryEvent = false
        }
        val detailStack = ArrayList<EasyPostTrackingDetail>()
        val finalIncrementDayEveryEvent = incrementDayEveryEvent
        val pushDetailItem = { status: EasyPostTracker.Status, message: String ->
            val detail = EasyPostTrackingDetail(
                message,
                status,
                lastDetailTime[0].toString(),
                carrier,
                EasyPostTrackingLocation(
                    "FOUNTAIN VALLEY",
                    "CA",
                    "US",
                    "92728",
                ),
            )
            if (finalIncrementDayEveryEvent) lastDetailTime[0] = lastDetailTime[0].plusDays(1)

            detailStack.add(detail)
            detail
        }

        var eta: DateTime? = null
        val publicUrl: String

        pushDetailItem(EasyPostTracker.Status.unknown, "Shipping label created")

        if (FAKE_TRACKING_CODE_PRE_TRANSIT == trackingCode) {
            pushDetailItem(EasyPostTracker.Status.pre_transit, "$carrier has picked up the package from the sender")
        }

        if (FAKE_TRACKING_CODE_ERROR == trackingCode) {
            pushDetailItem(EasyPostTracker.Status.error, "not a tracking code")
        }

        val isNotUnknownAndPreTransitTrackingCode = FAKE_TRACKING_CODE_UNKNOWN != trackingCode
            && FAKE_TRACKING_CODE_PRE_TRANSIT != trackingCode
        if (isNotUnknownAndPreTransitTrackingCode || deliveredTrackCodes.contains(trackingCode)) {
            pushDetailItem(EasyPostTracker.Status.pre_transit, "$carrier has picked up the package from the sender")
            pushDetailItem(EasyPostTracker.Status.in_transit, "Package has arrived in SAN DIEGO sorting facility")
        }
        if (FAKE_TRACKING_CODE_RETURN == trackingCode
            || FAKE_TRACKING_CODE_FAILURE == trackingCode
            || FAKE_TRACKING_CODE_DELIVERED == trackingCode
        ) {
            pushDetailItem(EasyPostTracker.Status.in_transit, "Package has arrived in FOUNTAIN VALLEY sorting facility")
            pushDetailItem(EasyPostTracker.Status.out_for_delivery, "Package is out for delivery")
        }

        when (trackingCode) {
            FAKE_TRACKING_CODE_DELIVERED, in deliveredTrackCodes -> {
                publicUrl = EASYPOST_DELIVERED_TRACKING_URL
                pushDetailItem(delivered, "Package has been delivered")
                eta = lastDetailTime[0]
            }
            FAKE_TRACKING_CODE_UNKNOWN,
            FAKE_TRACKING_CODE_PRE_TRANSIT,
            -> {
                publicUrl = EASYPOST_UNKNOWN_OR_PRE_TRANSIT_TRACKING_URL
            }

            FAKE_TRACKING_CODE_IN_TRANSIT_ETA_EPOCH,
            ANOTHER_FAKE_TRACKING_CODE_IN_TRANSIT,
            FAKE_TRACKING_CODE_IN_TRANSIT,
            -> {
                publicUrl = EASYPOST_IN_TRANSIT_TRACKING_URL
                eta = lastDetailTime[0]
            }
            FAKE_TRACKING_CODE_RETURN -> {
                publicUrl = EASYPOST_RETURN_TO_SENDER_TRACKING_URL
                pushDetailItem(EasyPostTracker.Status.return_to_sender, "Receiver rejected the package")
                eta = lastDetailTime[0]
            }
            FAKE_TRACKING_CODE_FAILURE -> {
                publicUrl = EASYPOST_FAILURE_TRACKING_URL
                pushDetailItem(EasyPostTracker.Status.failure, "Address could not be found")
                eta = lastDetailTime[0]
            }
            else -> {
                // Unknown testing tracking code? Assume in-transit
                publicUrl = EASYPOST_DEFAULT_TRACKING_URL
            }
        }

        if (FAKE_TRACKING_CODE_IN_TRANSIT_ETA_EPOCH == trackingCode) eta = DateTimes.fromMillis(0L)

        return EasyPostTracker(
            id = trackingId,
            tracking_code = trackingCode,
            status = detailStack[detailStack.size - 1].status,
            weight = 1.5f,
            est_delivery_date = eta?.toString(),
            carrier = carrier,
            tracking_details = detailStack,
            public_url = publicUrl,
            shipment_id = lastShipmentId,
        )
    }

    private inline fun <reified C> withQueuedResponse(
        endpoint: EasyPostEndpoints,
        request: Any? = null,
        body: () -> Call<C>,
    ): Call<C> {
        if (request != null) {
            val existingRequests = lastRequests[endpoint]?.toList() ?: listOf()
            lastRequests[endpoint] = if (existingRequests.isEmpty()) {
                listOf(request)
            } else {
                (listOf(request) + existingRequests).take(LAST_REQUESTS_MAX_SIZE)
            }
        }
        val scenarioResponse = responseQueue.getValue(endpoint).removeFirstOrNull()
        if (scenarioResponse != null) return (scenarioResponse.call(typeToken()))
        return body()
    }

    data class TrackerCreationAttempt(
        val trackingCode: String,
        val carrier: ShipmentCarrier?,
    )

    companion object {
        fun defaultAvailableRateBuilders(): Map<String, EasyPostRate> = mapOf(
            "USPS" to EasyPostRate(
                carrier = "USPS",
                service = "USPS",
                rate = USPS_RATE_CENTS_FORMATTED,
                retail_rate = USPS_RETAIL_RATE_CENTS_FORMATTED,
                list_rate = USPS_LIST_RATE_CENTS_FORMATTED,
                currency = "USD",
                list_currency = "USD",
                retail_currency = "USD",
                carrier_account_id = "usps_carrier_account_id",
                id = "USPS",
            ),
            "USPS_PRIORITY" to EasyPostRate(
                carrier = "USPS",
                service = "Priority",
                rate = USPS_RATE_CENTS_FORMATTED,
                retail_rate = USPS_RETAIL_RATE_CENTS_FORMATTED,
                list_rate = USPS_LIST_RATE_CENTS_FORMATTED,
                currency = "USD",
                list_currency = "USD",
                retail_currency = "USD",
                carrier_account_id = "usps_carrier_account_id",
                id = "USPS_PRIORITY",
            ),
            "USPS_FIRST" to EasyPostRate(
                carrier = "USPS",
                service = "First",
                rate = USPS_RATE_CENTS_FORMATTED,
                retail_rate = USPS_RETAIL_RATE_CENTS_FORMATTED,
                list_rate = USPS_LIST_RATE_CENTS_FORMATTED,
                currency = "USD",
                list_currency = "USD",
                retail_currency = "USD",
                carrier_account_id = "usps_carrier_account_id",
                id = "USPS_FIRST",
            ),
            "FEDEX" to EasyPostRate(
                carrier = "FedEx",
                service = "FEDEX_GROUND",
                rate = FEDEX_RATE_CENTS_FORMATTED,
                list_rate = FEDEX_LIST_RATE_CENTS_FORMATTED,
                currency = "USD",
                list_currency = "USD",
                retail_currency = "USD",
                carrier_account_id = "fedex_account_id",
                id = "FEDEX",
            ),
            "FEDEX_EXPRESS_SAVER" to EasyPostRate(
                carrier = "FedEx",
                service = "FEDEX_EXPRESS_SAVER",
                rate = FEDEX_RATE_CENTS_FORMATTED,
                list_rate = FEDEX_LIST_RATE_CENTS_FORMATTED,
                currency = "USD",
                list_currency = "USD",
                retail_currency = "USD",
                carrier_account_id = "fedex_account_id",
                id = "FEDEX_EXPRESS_SAVER",
            ),
            "UPS" to EasyPostRate(
                carrier = "UPS",
                service = "Ground",
                rate = UPS_RATE_CENTS_FORMATTED,
                retail_rate = UPS_RETAIL_RATE_CENTS_FORMATTED,
                list_rate = UPS_LIST_RATE_CENTS_FORMATTED,
                currency = "USD",
                list_currency = "USD",
                retail_currency = "USD",
                carrier_account_id = "ups_carrier_account_id",
                id = "UPS",
            ),
            "UPSSaver" to EasyPostRate(
                carrier = "UPS",
                service = "UPSSaver",
                rate = UPS_RATE_CENTS_FORMATTED,
                retail_rate = UPS_RETAIL_RATE_CENTS_FORMATTED,
                list_rate = UPS_LIST_RATE_CENTS_FORMATTED,
                currency = "USD",
                list_currency = "USD",
                retail_currency = "USD",
                carrier_account_id = "ups_carrier_account_id",
                id = "UPSSaver",
            ),
        )

        const val USPS_RATE_CENTS = 1_00L
        const val USPS_RATE_CENTS_FORMATTED = "1"
        const val USPS_LIST_RATE_CENTS = 1_50L
        const val USPS_LIST_RATE_CENTS_FORMATTED = "1.50"
        const val USPS_RETAIL_RATE_CENTS = 2_00L
        const val USPS_RETAIL_RATE_CENTS_FORMATTED = "2"
        const val UPS_RATE_CENTS = 1_00L
        const val UPS_RATE_CENTS_FORMATTED = "1"
        const val UPS_RETAIL_RATE_CENTS_FORMATTED = "1"
        const val UPS_LIST_RATE_CENTS_FORMATTED = "1.50"
        const val FEDEX_LIST_RATE_CENTS = 187L
        const val FEDEX_LIST_RATE_CENTS_FORMATTED = "1.87"
        const val FEDEX_RATE_CENTS_FORMATTED = "1.23"

        const val FAKE_TRACKING_CODE_UNKNOWN = "CJ123456789US"
        const val FAKE_TRACKING_CODE_PRE_TRANSIT = "EZ1000000001"
        const val FAKE_TRACKING_CODE_ERROR = "this is not a tracking code"
        const val FAKE_TRACKING_CODE_IN_TRANSIT = "CJ888888888US"
        const val FAKE_TRACKING_CODE_IN_TRANSIT_ETA_EPOCH = "CJ999999999US"
        const val ANOTHER_FAKE_TRACKING_CODE_IN_TRANSIT = "CJ777777777US"
        const val FAKE_TRACKING_CODE_IN_TRANSIT_AT_CURRENT_TIME = "CJ000000000US"
        const val FAKE_TRACKING_CODE_IN_TRANSIT_2_DAYS_AFTER_CURRENT_TIME = "CJ000000001US"
        const val FAKE_TRACKING_CODE_RETURN = "1ZY19E537291339626"
        const val FAKE_TRACKING_CODE_FAILURE = "1ZY19E537292562641"
        const val FAKE_TRACKING_CODE_DELIVERED = "LM984812093US"
        const val FAKE_UPS_TRACKING_CODE = "1ZY19E534321339688"
        const val FAKE_ROYAL_MAIL_TRACKING_CODE = "GB123456789"
        const val FAKE_DPD_TRACKING_CODE = "1234567890"
        const val FAKE_FULL_DPD_TRACKING_CODE = "15971234567890"

        const val FAKE_COMMERCIAL_INVOICE_URL = "https://easypost-files.s3-us-west-2.amazonaws.com/files/form/sample.pdf"
        const val FAKE_SHIPPING_LABEL_URL = "https://easypost-files.s3-us-west-2.amazonaws.com/files/labels/sample.pdf"

        enum class EasyPostEndpoints {
            CREATE_ADDRESS,
            GET_ADDRESS,
            GET_ORDER,
            GET_SHIPMENT,
            CREATE_SHIPMENT,
            REFUND_SHIPMENT,
            BUY_SHIPMENT,
            CREATE_PICKUP,
            CANCEL_PICKUP,
            BUY_PICKUP,
            CREATE_TRACKER,
            GET_TRACKER,
            GET_TRACKERS,
            BUY_ORDER,
            CREATE_ORDER,
            CREATE_CUSTOMS_INFO,
            GET_USER,
            CREATE_END_SHIPPER,
        }

        private val FAKE_TRACKING_CODES = listOf(
            FAKE_TRACKING_CODE_UNKNOWN,
            FAKE_TRACKING_CODE_IN_TRANSIT,
            FAKE_TRACKING_CODE_IN_TRANSIT_ETA_EPOCH,
            ANOTHER_FAKE_TRACKING_CODE_IN_TRANSIT,
            FAKE_TRACKING_CODE_IN_TRANSIT_AT_CURRENT_TIME,
            FAKE_TRACKING_CODE_IN_TRANSIT_2_DAYS_AFTER_CURRENT_TIME,
            FAKE_TRACKING_CODE_RETURN,
            FAKE_TRACKING_CODE_FAILURE,
            FAKE_TRACKING_CODE_DELIVERED,
            FAKE_UPS_TRACKING_CODE,
            FAKE_ROYAL_MAIL_TRACKING_CODE,
        )
    }
}

private fun EasyPostAddress?.indexOfStreetLineBelowCarrierMinimum(): Int? {
    return listOfNotNull(this?.street1, this?.street2)
        .indexOfFirst { it.length < MIN_CARRIER_STREET_LINE_LENGTH }
        .takeIf { it >= 0 }
}

/**
 * Represents a response from `EasyPost`
 */
sealed class FakeEasyPostResponse(
    val status: Int,
    val body: String?,
) {
    abstract fun <T> call(typeToken: TypeToken<T>): Call<T>
}

/**
 * Success response from `EasyPost`
 */
class FakeEasyPostSuccess(
    status: Int = 200,
    body: String?,
    val gson: Gson,
) : FakeEasyPostResponse(status, body) {
    @Inject
    override fun <T> call(typeToken: TypeToken<T>): Call<T> = FakeCall.mock {
        Response.success(
            status,
            body?.let { gson.fromJson<T>(it, typeToken.type) },
        )
    }
}

/**
 * Failure response from `EasyPost`
 */
class FakeEasyPostFail(
    status: Int = 200,
    body: String?,
) : FakeEasyPostResponse(status, body) {
    override fun <T> call(typeToken: TypeToken<T>): Call<T> {
        return FakeFailedCall(errorBody = body, code = status)
    }
}
