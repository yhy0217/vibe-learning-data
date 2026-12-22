package com.faire.shipments.pickups

import com.faire.FaireEntity
import com.faire.address.Country
import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.requireRequestNotNull
import com.faire.cluster.lock.GlobalLock
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.SCHEDULED_PICKUP
import com.faire.common.currencyOf
import com.faire.common.enumValueOrNull
import com.faire.common.isWeekday
import com.faire.common.toCurrencyUnit
import com.faire.common.toDateTime
import com.faire.common.toDateTimeZone
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.Clock
import com.faire.email.EmailTemplate
import com.faire.email.OutgoingEmailSender
import com.faire.money.MoneyChanger
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.proto.data.Address
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ScheduledPickup
import com.faire.proto.easypost.EasyPostAddress
import com.faire.proto.easypost.EasyPostCreatePickupRequest
import com.faire.proto.easypost.EasyPostPickup
import com.faire.proto.easypost.EasyPostShipment
import com.faire.proto.shipping.ScheduledPickupShipment.PickupState.SCHEDULED
import com.faire.proto.shipping.api.GetShipmentPickupScheduleOptionsResponse
import com.faire.proto.shipping.api.ShipmentPickupCarrier
import com.faire.proto.shipping.api.ShipmentPickupCustomerInfo
import com.faire.proto.shipping.api.ShipmentPickupInfo
import com.faire.proto.shipping.api.ShipmentPickupItem
import com.faire.proto.shipping.api.ShipmentPickupLocation
import com.faire.proto.shipping.api.ShipmentPickupRate
import com.faire.proto.shipping.api.ShipmentPickupWindow
import com.faire.shipments.DbPickupSupportedPostalCode
import com.faire.shipments.DbScheduledPickup
import com.faire.shipments.DbScheduledPickupShipment
import com.faire.shipments.ScheduledPickupQueries
import com.faire.shipments.ScheduledPickupShipmentQueries
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.backend_views.DbMonolithReplicatedShipment
import com.faire.shipments.backend_views.MigratingShippingBrandQueries
import com.faire.shipments.backend_views.MonolithReplicatedShipmentQueries
import com.faire.shipments.backend_views.ShippingAddressQueries
import com.faire.shipments.backend_views.ShippingBrandOrderViewQueries
import com.faire.shipments.backend_views.ShippingRetailerQueries
import com.faire.shipments.metrics.PickupFailedMetric
import com.faire.vendor.dhl.api.DhlApiException
import com.faire.vendor.easypost.api.EasyPostServiceApi
import com.faire.vendor.fedex.isGroundService
import com.faire.vendor.ups.ShipmentPickupServiceException
import com.faire.vendor.ups.api.UpsPickupsApiException
import com.google.gson.Gson
import com.google.gson.JsonObject
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import retrofit2.Response

private const val READY_TIME_AFTER_CUTOFF = "Ready Time after Cutoff Time"
private const val EASY_POST_VENDOR_NAME = "EASY_POST"
private const val GROUND_DISPATCH_ERROR = "Unknown error returned by Ground dispatch system"
private const val PICKUP_CREATION_LOCK_DURATION_MILLIS = 5 * 60_000L
private const val PICKUP_CREATION_LOCK_WAIT_MILLIS = 30_000L

private val logger = Logger.getLogger(ProductArea.SHIPPING)

@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class RealScheduledPickupService @Inject constructor(
    @FaireEntity private val easyPostServiceApi: EasyPostServiceApi,
    private val pickupApiClients: Map<ShipmentPickupCarrier, @JvmSuppressWildcards PickupsApiClient>,
    private val scheduledPickupFactory: DbScheduledPickup.Factory,
    private val moneyChanger: MoneyChanger,
    private val scheduledPickupMetrics: ScheduledPickupMetrics,
    private val wireAdapter: WireAdapter,
    private val transactor: Transactor,
    private val clock: Clock,
    private val gson: Gson,
    private val scheduledPickupShipmentFactory: DbScheduledPickupShipment.Factory,
    private val outgoingEmailSender: OutgoingEmailSender,
    private val globalLock: GlobalLock,
) : ScheduledPickupService {

    override fun getOrCreateScheduledPickup(
        retailerToken: Token<TokenType.RETAILER>,
        shipmentToken: Token<TokenType.SHIPMENT>?,
        easyPostSenderAddress: EasyPostAddress,
        senderAddressToken: Token<TokenType.ADDRESS>,
        earliestLocalPickupAt: String,
        latestLocalPickupAt: String,
        earliestPickupAt: DateTime?,
        latestPickupAt: DateTime?,
    ): ScheduledPickup {
        // Check for existing pickup
        val existingPickup = transactor.callPrimary { session ->
            val dbExistingPickup = ScheduledPickupQueries.getExistingScheduledPickup(
                session = session,
                retailerToken = retailerToken,
                addressToken = senderAddressToken,
                earliestLocalPickupAt = earliestLocalPickupAt,
                latestLocalPickupAt = latestLocalPickupAt,
            )
            if (dbExistingPickup != null) {
                val dbShipment = shipmentToken?.let { MonolithReplicatedShipmentQueries.findByToken(session, it) }
                // (legacy logic) Update the return order with information from the existing pickup
                val dbPickupCopy = scheduledPickupFactory.createForNewReturnOrder(session, dbExistingPickup, dbShipment)
                return@callPrimary wireAdapter.toWire(dbPickupCopy)
            }
            null
        }

        if (existingPickup != null) {
            return existingPickup
        }

        transactor.callPrimaryReadOnly { session ->
            verifyPickupAddressExists(session, senderAddressToken)
            ShippingRetailerQueries.findByToken(session, retailerToken)
        }

        // Existing pickup does not exist, schedule a new one
        val pickupResponse = schedulePickup(
            shipmentToken = shipmentToken,
            easyPostSenderAddress = easyPostSenderAddress,
            earliestLocalPickupAt = earliestLocalPickupAt,
            latestLocalPickupAt = latestLocalPickupAt,
        )

        return transactor.callPrimary { session ->
            val dbRetailer = ShippingRetailerQueries.findByToken(session, retailerToken)
            val dbAddress = ShippingAddressQueries.findByToken(session, senderAddressToken)
            val dbShipment = shipmentToken?.let { MonolithReplicatedShipmentQueries.findByToken(session, it) }

            val dbScheduledPickup = scheduledPickupFactory.create(
                session = session,
                easyPostId = pickupResponse.boughtPickup?.id,
                status = pickupResponse.boughtPickup?.status ?: EasyPostPickup.Status.failed,
                costCents = (
                    (pickupResponse.boughtPickup?.pickup_rates?.get(0)?.rate)?.toDouble()
                        ?.times(100)
                    )?.toLong(),
                currency = currencyOf(pickupResponse.boughtPickup?.pickup_rates?.get(0)?.currency) ?: CurrencyUnit.USD,
                earliestLocalPickupAt = earliestLocalPickupAt,
                earliestPickupAt = earliestPickupAt,
                latestPickupAt = latestPickupAt,
                latestLocalPickupAt = latestLocalPickupAt,
                cutoffPickupAt = getCutOffPickupAt(pickupResponse, latestLocalPickupAt),
                dbAddress = dbAddress,
                dbShipment = dbShipment,
                dbRetailer = dbRetailer,
                apiResponse = pickupResponse.boughtPickup?.toString() ?: pickupResponse.errorMessage,
                vendorPickupId = pickupResponse.boughtPickup?.id,
                vendorName = EASY_POST_VENDOR_NAME,
            )
            wireAdapter.toWire(dbScheduledPickup)
        }
    }

    override fun getPickupRate(
        brandToken: Token<TokenType.BRAND>?,
        pickupAddress: Address,
        pickupCarrier: ShipmentPickupCarrier,
        pickupCarrierService: String?,
        pickupLocation: ShipmentPickupLocation,
        pickupWindow: ShipmentPickupWindow?,
        brandCurrency: CurrencyUnit,
    ): ShipmentPickupRate {
        // Get the pickup cost
        val pickupApiClient = requireNotNull(pickupApiClients[pickupCarrier]) { "Couldn't find API for $pickupCarrier" }
        val pickupRate = pickupApiClient.getPickupRate(
            pickupLocation = pickupLocation.copy(pickupAddress = pickupAddress),
            pickupWindow = pickupWindow,
            pickupCarrierService = pickupCarrierService,
            brandToken = brandToken,
        )

        // Convert the pickup cost to brand currency
        val pickupCost = requireNotNull(pickupRate.pickupCost) { "Pickup cost cannot be null" }
        val pickupCostInBrandCurrency = moneyChanger.convert(pickupCost, brandCurrency)
        scheduledPickupMetrics.recordPickupRateRequested(
            pickupCountry = pickupAddress.iso3CountryCode,
            pickupCarrier = pickupCarrier,
            pickupRateCurrency = pickupCostInBrandCurrency.currency,
        )

        return pickupRate.copy(pickupCost = pickupCostInBrandCurrency)
    }

    override fun getPickupScheduleOptions(
        pickupAddress: Address,
        pickupCarrier: ShipmentPickupCarrier,
        pickupCarrierService: String?,
        destinationCountryCode: String?,
        dispatchDates: List<String>,
    ): GetShipmentPickupScheduleOptionsResponse {
        val pickupApiClient = requireNotNull(pickupApiClients[pickupCarrier]) { "Couldn't find API for $pickupCarrier" }
        return pickupApiClient.getPickupScheduleOptions(
            pickupAddress = pickupAddress,
            pickupCarrierService = pickupCarrierService,
            destinationCountryCode = destinationCountryCode,
            dispatchDates = dispatchDates,
        )
    }

    override fun getUpcomingPickup(
        brandToken: Token<TokenType.BRAND>,
        addressToken: Token<TokenType.ADDRESS>,
        pickupCarrier: ShipmentPickupCarrier,
        pickupCarrierService: String?,
    ): ShipmentPickupInfo? {
        return transactor.callPrimaryReadOnly { session ->
            val dbScheduledPickups = ScheduledPickupQueries.getUpcomingScheduledPickupsForBrand(
                session = session,
                brandToken = brandToken,
                addressToken = addressToken,
                earliestPickupAt = clock.currentDateTime(),
                vendorName = pickupCarrier.name,
            )

            val dbScheduledPickup = if (pickupCarrier == ShipmentPickupCarrier.FEDEX) {
                // Can't mix FedEx Ground x FedEx Express
                val firstShipmentsByToken = MonolithReplicatedShipmentQueries
                    .findByTokens(
                        session,
                        dbScheduledPickups.mapNotNull { it.scheduledPickupShipments.firstOrNull()?.shipmentToken },
                    )
                    .associateBy { it.token }
                dbScheduledPickups.firstOrNull { pickup ->
                    val firstShipment = pickup.scheduledPickupShipments.firstOrNull()?.let { pickupShipment ->
                        checkNotNull(firstShipmentsByToken[pickupShipment.shipmentToken]) {
                            "No replicated shipment found for scheduled pickup shipmentToken " +
                                pickupShipment.shipmentToken
                        }
                    }
                    firstShipment?.service.isGroundService() == pickupCarrierService.isGroundService()
                }
            } else {
                dbScheduledPickups.firstOrNull()
            } ?: return@callPrimaryReadOnly null

            ShipmentPickupInfo(
                pickupLocation = ShipmentPickupLocation(
                    pickupAddress = wireAdapter.toWire(dbScheduledPickup.address),
                    pickupPoint = dbScheduledPickup.pickupPoint,
                ),
                pickupCarrier = pickupCarrier,
                pickupWindow = ShipmentPickupWindow(
                    earliestPickupAtTime = dbScheduledPickup.earliestPickupAt?.millis,
                    latestPickupAtTime = dbScheduledPickup.latestPickupAt?.millis,
                    timezone = dbScheduledPickup.timeZone.toString(),
                ),
                scheduledPickupToken = dbScheduledPickup.token.id,
            )
        }
    }

    private fun schedulePickup(
        shipmentToken: Token<TokenType.SHIPMENT>?,
        easyPostSenderAddress: EasyPostAddress,
        earliestLocalPickupAt: String,
        latestLocalPickupAt: String,
    ): ScheduledPickupData {
        val createPickupRequest =
            createPickupRequest(shipmentToken, easyPostSenderAddress, earliestLocalPickupAt, latestLocalPickupAt)
        val earliestLocalPickupDateTime = earliestLocalPickupAt.toFormattedScheduledPickupDate()
        val earliestPickupTimeUtc = earliestLocalPickupDateTime.withZone(DateTimeZone.UTC)
        var cutoffDateTime = latestLocalPickupAt.toFormattedScheduledPickupDate()

        var createPickupResponse: Response<EasyPostPickup>
        var errorMessage: String?
        do {
            val cutoffDateTimeUtc = cutoffDateTime.withZone(DateTimeZone.UTC)
            val createRequest = createPickupRequest.copy(
                pickup = createPickupRequest.pickup!!.copy(
                    min_datetime = earliestPickupTimeUtc.toFormattedScheduledPickupDate(),
                    max_datetime = cutoffDateTimeUtc.toFormattedScheduledPickupDate(),
                ),
            )
            createPickupResponse = easyPostServiceApi.createPickup(createRequest).execute()
            if (createPickupResponse.isSuccessful) {
                val createdPickup = createPickupResponse.body()!!
                val boughtPickupResponse = easyPostServiceApi.buyPickup(
                    pickupId = createdPickup.id!!,
                    carrier = createdPickup.pickup_rates[0].carrier!!,
                    service = createdPickup.pickup_rates[0].service!!,
                ).execute()

                if (boughtPickupResponse.isSuccessful) {
                    return ScheduledPickupData(
                        createdPickup = createdPickup,
                        boughtPickup = boughtPickupResponse.body(),
                        cutoffDateTime = cutoffDateTime,
                    )
                } else {
                    errorMessage = boughtPickupResponse.errorBody()!!.string()
                }
            } else {
                errorMessage = createPickupResponse.errorBody()!!.string()
            }

            // We failed but with an error "ready after cutoff time"
            // There's no way to find out the actual cutoff time, so we just have to keep trying
            cutoffDateTime = cutoffDateTime.minusHours(1)
        } while (cutoffDateTime.isAfter(earliestLocalPickupDateTime) &&
            errorMessage.contains(READY_TIME_AFTER_CUTOFF)
        )

        return ScheduledPickupData(
            createdPickup = createPickupResponse.body(),
            boughtPickup = null,
            cutoffDateTime = if (createPickupResponse.isSuccessful) cutoffDateTime else null,
            errorMessage = enhanceGroundDispatchErrorMessage(errorMessage),
        )
    }

    private fun createPickupRequest(
        returnOrderShipmentToken: Token<TokenType.SHIPMENT>?,
        easyPostSenderAddress: EasyPostAddress,
        earliestLocalPickupAt: String,
        latestLocalPickupAt: String,
    ): EasyPostCreatePickupRequest {
        val streetLines = PickupStreetLinesNormalizer.normalize(
            street1 = easyPostSenderAddress.street1,
            street2 = easyPostSenderAddress.street2,
        )
        return transactor.callPrimaryReadOnly { session ->
            val dbShipment = MonolithReplicatedShipmentQueries.findByToken(session, returnOrderShipmentToken!!)
            EasyPostCreatePickupRequest(
                pickup = EasyPostPickup(
                    address = easyPostSenderAddress.copy(
                        street1 = streetLines.firstOrNull(),
                        street2 = streetLines.getOrNull(1),
                    ),
                    is_account_address = false,
                    min_datetime = earliestLocalPickupAt,
                    max_datetime = latestLocalPickupAt,
                    shipment = EasyPostShipment(id = dbShipment.easyPostShipmentId),
                ),
            )
        }
    }

    private fun getCutOffPickupAt(
        pickupResponse: ScheduledPickupData,
        latestLocalPickupAt: String,
    ): String? {
        val cutoffString = pickupResponse.cutoffDateTime?.toFormattedScheduledPickupDate()
        return if (cutoffString != latestLocalPickupAt && pickupResponse.createdPickup != null) {
            cutoffString
        } else {
            null
        }
    }

    private fun enhanceGroundDispatchErrorMessage(errorMessage: String): String {
        val isGroundDispatchError = errorMessage.contains(GROUND_DISPATCH_ERROR, ignoreCase = true)
        if (!isGroundDispatchError) {
            return errorMessage
        }

        val jsonObject = gson.fromJson(errorMessage, JsonObject::class.java)
        val enhancedMessage = "Pickup scheduling failed for this location. " +
            "Please select another pickup date in the future"
        jsonObject.addProperty("enhanced_message", enhancedMessage)

        return gson.toJson(jsonObject)
    }

    override fun getPickupAvailability(
        retailerToken: Token<TokenType.RETAILER>,
        carrier: ShipmentCarrier,
        postalCode: String,
    ): ScheduledPickupService.PickupAvailabilityData {
        val isPostalCodeSupported = transactor.callPrimaryReadOnly { session ->
            DbPickupSupportedPostalCode.isPickupSupported(session, carrier, postalCode)
        }
        if (!isPostalCodeSupported) {
            return ScheduledPickupService.PickupAvailabilityData(
                isPostalCodeSupported = false,
                availablePickupDates = listOf(),
                upcomingPickupDates = listOf(),
            )
        }

        val failedPickupDates = transactor.callPrimaryReadOnly { session ->
            // Look for failed pickups scheduled within the last week.
            val dbFailedScheduledPickups = ScheduledPickupQueries.getRecentlyScheduledPickups(
                session = session,
                retailerToken = retailerToken,
                pickupStatus = EasyPostPickup.Status.failed,
                createdAt = clock.currentDateTime().minusDays(7),
            )
            dbFailedScheduledPickups.map { it.earliestLocalPickupAt?.substring(0, 10) }
        }
        val upcomingPickupDates = transactor.callPrimaryReadOnly { session ->
            // Look for pickups scheduled within the last week.
            val dbScheduledPickups = ScheduledPickupQueries.getRecentlyScheduledPickups(
                session = session,
                retailerToken = retailerToken,
                pickupStatus = EasyPostPickup.Status.scheduled,
                createdAt = clock.currentDateTime().minusDays(7),
            )
            dbScheduledPickups
                .asSequence()
                .sortedBy { it.earliestLocalPickupAt?.toFormattedScheduledPickupDate()?.millis }
                .filter { dbPickup ->
                    val dbPickupEarliestLocalPickupTime = requireNotNull(dbPickup.earliestLocalPickupAt)
                    val earliestPickupAt = dbPickupEarliestLocalPickupTime.toFormattedScheduledPickupDate()
                    earliestPickupAt.isAfter(clock.currentDateTime().plusDays(3))
                }
                .mapNotNull { it.earliestLocalPickupAt?.substring(0, 10) }
                .distinct()
                .toList()
        }
        // Consider the next two weeks as available if they don't fall on a weekend.
        val availableDates: MutableList<String> = mutableListOf()
        for (i in 0..13) {
            val possibleDate = clock.currentDateTime().plusDays(3 + i)
            val formattedDate = possibleDate.toString("YYYY-MM-dd")
            if (formattedDate !in upcomingPickupDates && formattedDate !in failedPickupDates && possibleDate.isWeekday()) {
                availableDates.add(formattedDate)
            }
        }

        return ScheduledPickupService.PickupAvailabilityData(
            isPostalCodeSupported = true,
            availablePickupDates = availableDates,
            upcomingPickupDates = upcomingPickupDates,
        )
    }

    override fun createPickup(
        brandOrderToken: Token<BRAND_ORDER>,
        brandToken: Token<BRAND>,
        shipmentTokens: List<Token<TokenType.SHIPMENT>>,
        pickupAddress: Address,
        pickupCarrier: ShipmentPickupCarrier,
        pickupLocation: ShipmentPickupLocation,
        pickupWindow: ShipmentPickupWindow,
        pickupItems: List<ShipmentPickupItem>?,
        pickupCustomerInfo: ShipmentPickupCustomerInfo?,
        customsValue: FaireMoney?,
        brandCurrency: CurrencyUnit,
    ): ShipmentPickupInfo {
        val result = globalLock.tryRunWithLock(
            lockName = pickupCreationLockName(brandOrderToken),
            lockDurationMillis = PICKUP_CREATION_LOCK_DURATION_MILLIS,
            giveUpTimeMillis = PICKUP_CREATION_LOCK_WAIT_MILLIS,
        ) {
            createPickupUnderLock(
                brandOrderToken = brandOrderToken,
                brandToken = brandToken,
                shipmentTokens = shipmentTokens,
                pickupAddress = pickupAddress,
                pickupCarrier = pickupCarrier,
                pickupLocation = pickupLocation,
                pickupWindow = pickupWindow,
                pickupItems = pickupItems,
                pickupCustomerInfo = pickupCustomerInfo,
                customsValue = customsValue,
                brandCurrency = brandCurrency,
            )
        }
        return when (result) {
            is GlobalLock.RunResult.Executed -> result.result
            is GlobalLock.RunResult.CouldNotLock -> throw ShipmentPickupServiceException(
                ShipmentPickupServiceException.ErrorType.UNKNOWN_PICKUP_REQUEST_ERROR,
            )
        }
    }

    private fun createPickupUnderLock(
        brandOrderToken: Token<BRAND_ORDER>,
        brandToken: Token<BRAND>,
        shipmentTokens: List<Token<TokenType.SHIPMENT>>,
        pickupAddress: Address,
        pickupCarrier: ShipmentPickupCarrier,
        pickupLocation: ShipmentPickupLocation,
        pickupWindow: ShipmentPickupWindow,
        pickupItems: List<ShipmentPickupItem>?,
        pickupCustomerInfo: ShipmentPickupCustomerInfo?,
        customsValue: FaireMoney?,
        brandCurrency: CurrencyUnit,
    ): ShipmentPickupInfo {
        val timeZone = requireRequestNotNull(pickupWindow.timezone) { "timezone cannot be null" }.toDateTimeZone()
        val earliestPickupAtTime = requireRequestNotNull(pickupWindow.earliestPickupAtTime) {
            "earliestPickupAtTime cannot be null"
        }
        val latestPickupAtTime = requireRequestNotNull(pickupWindow.latestPickupAtTime) {
            "latestPickupAtTime cannot be null"
        }

        val earliestLocalPickupAt = earliestPickupAtTime.toDateTime().withZone(timeZone)
        val latestLocalPickupAt = latestPickupAtTime.toDateTime().withZone(timeZone)
        val earliestPickupAt = earliestLocalPickupAt.withZone(DateTimeZone.UTC)
        val latestPickupAt = latestLocalPickupAt.withZone(DateTimeZone.UTC)

        val existingPickup = findExistingPickupInfo(shipmentTokens)
        if (existingPickup != null) {
            return existingPickup
        }

        transactor.callPrimaryReadOnly { session ->
            verifyPickupAddressExists(session, pickupAddress.token?.toToken())
            MigratingShippingBrandQueries.findByToken(session, brandToken)
        }

        val pickupApiClient = requireNotNull(pickupApiClients[pickupCarrier]) { "Couldn't find API for $pickupCarrier" }

        try {
            val carrierCustomsValue = convertCustomsValueForPickup(
                customsValue = customsValue,
                pickupAddress = pickupAddress,
            )
            val requiredPickupItems = requireNotNull(pickupItems) { "pickupItems cannot be null" }
            val requiredPickupCustomerInfo = requireNotNull(pickupCustomerInfo) { "pickupCustomerInfo cannot be null" }
            val pickupInfo = try {
                pickupApiClient.createPickup(
                    pickupLocation = pickupLocation.copy(pickupAddress = pickupAddress),
                    pickupWindow = pickupWindow,
                    pickupItems = requiredPickupItems,
                    pickupCustomerInfo = requiredPickupCustomerInfo,
                    customValues = carrierCustomsValue,
                    brandOrderToken = brandOrderToken,
                    brandToken = brandToken,
                    shipmentTokens = shipmentTokens,
                )
            } catch (e: Exception) {
                scheduledPickupMetrics.recordPickupFailed(
                    pickupCountry = pickupAddress.iso3CountryCode,
                    pickupCarrier = pickupCarrier,
                    operation = PickupFailedMetric.Operation.CREATE,
                )
                throw e
            }
            val scheduledPickupToken = persistPickup(
                brandToken = brandToken,
                shipmentTokens = shipmentTokens,
                pickupAddress = pickupAddress,
                pickupInfo = pickupInfo,
                pickupVendorName = pickupCarrier.name,
                pickupPoint = pickupLocation.pickupPoint,
                earliestPickupAt = earliestPickupAt,
                latestPickupAt = latestPickupAt,
                timeZone = pickupWindow.timezone!!.toDateTimeZone(),
                brandCurrency = brandCurrency,
            )

            scheduledPickupMetrics.recordPickupCreated(
                pickupCountry = pickupAddress.iso3CountryCode,
                pickupCarrier = pickupCarrier,
                pickupRateCurrency = pickupInfo.pickupCost?.currency,
            )

            return pickupInfo.copy(scheduledPickupToken = scheduledPickupToken.id)
        } catch (upsApiException: UpsPickupsApiException) {
            logger.warn("An error occurred when creating a pickup: ${upsApiException.errorCode} for $brandOrderToken")
            throw ShipmentPickupServiceException.ErrorType.fromErrorCode(
                upsApiException.errorCode,
            )
        } catch (dhlApiException: DhlApiException) {
            logger.warn("An error occurred when creating a pickup: $dhlApiException for $brandOrderToken")
            if (dhlApiException.errorCode == "5005") {
                throw ShipmentPickupServiceException(
                    type = ShipmentPickupServiceException.ErrorType.PICKUP_TIME_NOT_IN_WINDOW,
                    localizedMessage =
                    ShipmentPickupServiceException.ErrorType.PICKUP_TIME_NOT_IN_WINDOW.localizedMessageWithFormatArgs(
                        dhlApiException.errorMessageData!!.start,
                        dhlApiException.errorMessageData.end,
                    ),
                )
            } else {
                throw ShipmentPickupServiceException.ErrorType.fromErrorCode(
                    dhlApiException.errorCode,
                )
            }
        }
    }

    private fun verifyPickupAddressExists(session: ReadSession, addressToken: Token<TokenType.ADDRESS>?) {
        if (addressToken == null || !ShippingAddressQueries.existsWithToken(session, addressToken)) {
            throw badRequest("Could not find pickup address")
        }
    }

    private fun findExistingPickupInfo(
        shipmentTokens: List<Token<TokenType.SHIPMENT>>,
    ): ShipmentPickupInfo? {
        return transactor.callPrimaryReadOnly { session ->
            val dbScheduledPickups = ScheduledPickupShipmentQueries
                .findByShipmentTokensAndState(session, shipmentTokens, SCHEDULED)
                .asSequence()
                .map { it.scheduledPickup }
                .distinctBy { it.id }
                .toList()
            if (dbScheduledPickups.isEmpty()) {
                return@callPrimaryReadOnly null
            }

            val dbScheduledPickup = dbScheduledPickups.minWithOrNull(
                compareBy<DbScheduledPickup, DateTime?>(nullsLast()) { it.earliestPickupAt }
                    .thenBy { it.token.id },
            )!!
            if (dbScheduledPickups.size > 1) {
                logger.warn(
                    "Shipments have conflicting active pickups",
                    mapOf(
                        "shipmentTokens" to shipmentTokens,
                        "scheduledPickupTokens" to dbScheduledPickups.map { it.token },
                        "selectedScheduledPickupToken" to dbScheduledPickup.token,
                    ),
                )
            }

            ShipmentPickupInfo(
                vendorPickupId = dbScheduledPickup.vendorPickupId,
                pickupCost = dbScheduledPickup.costCents?.let { moneyOf(it, dbScheduledPickup.currency) },
                pickupLocation = ShipmentPickupLocation(
                    pickupAddress = wireAdapter.toWire(dbScheduledPickup.address),
                    pickupPoint = dbScheduledPickup.pickupPoint,
                ),
                pickupWindow = ShipmentPickupWindow(
                    earliestPickupAtTime = dbScheduledPickup.earliestPickupAt?.millis,
                    latestPickupAtTime = dbScheduledPickup.latestPickupAt?.millis,
                    timezone = dbScheduledPickup.timeZone?.id,
                ),
                pickupCarrier = enumValueOrNull<ShipmentPickupCarrier>(dbScheduledPickup.vendorName),
                scheduledPickupToken = dbScheduledPickup.token.id,
            )
        }
    }

    internal fun convertCustomsValueForPickup(
        customsValue: FaireMoney?,
        pickupAddress: Address,
    ): FaireMoney? {
        if (customsValue == null) {
            return null
        }
        val pickupCountry = requireNotNull(Country.fromIsoCode(pickupAddress.country)) { "pickup country cannot be null" }
        val pickupCountryCurrency = CurrencyUnit.ofCountry(pickupCountry.iso3166alpha2.name)
        return moneyChanger.convert(customsValue, pickupCountryCurrency)
    }

    private fun persistPickup(
        brandToken: Token<BRAND>,
        shipmentTokens: List<Token<TokenType.SHIPMENT>>,
        pickupAddress: Address,
        pickupInfo: ShipmentPickupInfo,
        pickupVendorName: String,
        pickupPoint: ShipmentPickupLocation.PickupPoint?,
        earliestPickupAt: DateTime?,
        latestPickupAt: DateTime?,
        timeZone: DateTimeZone?,
        brandCurrency: CurrencyUnit,
    ): Token<SCHEDULED_PICKUP> {
        return transactor.callPrimary { session ->
            val dbAddress = ShippingAddressQueries.findByToken(session, pickupAddress.token!!)
            val dbBrand = MigratingShippingBrandQueries.findByToken(session, brandToken)
            val pickupCost = pickupInfo.pickupCost ?: moneyOf(0, CurrencyUnit.USD)
            val pickupCostInBrandCurrency = moneyChanger.convert(pickupCost, brandCurrency)

            val dbScheduledPickup = scheduledPickupFactory.create(
                session = session,
                costCents = pickupCostInBrandCurrency.amountCents,
                currency = pickupCostInBrandCurrency.currency?.toCurrencyUnit() ?: CurrencyUnit.USD,
                dbAddress = dbAddress,
                dbBrand = dbBrand,
                earliestPickupAt = earliestPickupAt,
                latestPickupAt = latestPickupAt,
                timeZone = timeZone,
                state = SCHEDULED,
                pickupPoint = pickupPoint,
                vendorPickupId = pickupInfo.vendorPickupId,
                vendorName = pickupVendorName,
            )

            val dbShipments = MonolithReplicatedShipmentQueries.findByTokens(session, shipmentTokens)
            createScheduledPickupShipments(
                session = session,
                dbScheduledPickup = dbScheduledPickup,
                dbShipments = dbShipments,
            )

            dbScheduledPickup.token
        }
    }

    private fun createScheduledPickupShipments(
        session: WriteSession,
        dbScheduledPickup: DbScheduledPickup,
        dbShipments: List<DbMonolithReplicatedShipment>,
    ) {
        for (dbShipment in dbShipments) {
            val dbScheduledPickupShipment = scheduledPickupShipmentFactory.create(
                session = session,
                dbScheduledPickup = dbScheduledPickup,
                dbShipment = dbShipment,
            )

            dbScheduledPickup.scheduledPickupShipments.add(dbScheduledPickupShipment)
        }
        session.update(dbScheduledPickup)
    }

    override fun cancelPickup(
        brandOrderToken: Token<BRAND_ORDER>,
        brandToken: Token<BRAND>,
        shipmentTokens: List<Token<TokenType.SHIPMENT>>,
        scheduledPickupToken: Token<TokenType.SCHEDULED_PICKUP>,
        shouldCancelEntirePickup: Boolean,
    ): Boolean {
        val pickupToCancel = transactor.callPrimaryReadOnly { session ->
            val dbScheduledPickup = ScheduledPickupQueries.findByToken(session, scheduledPickupToken)
            wireAdapter.toWire(dbScheduledPickup)
        }

        if (shouldCancelEntirePickup) {
            val isCancelledWithCarrier = cancelPickupWithCarrier(
                pickupToCancel = pickupToCancel,
                brandOrderToken = brandOrderToken,
                brandToken = brandToken,
                shipmentTokens = shipmentTokens,
            )
            if (!isCancelledWithCarrier) {
                logger.warn(
                    "Could not cancel pickup ${pickupToCancel.vendorPickupId} for brandOrderToken " +
                        "$brandOrderToken with ${pickupToCancel.vendorName}",
                )
                return false
            }
        }

        recordPickupCancelled(pickupToCancel)

        return persistCancelPickup(
            brandOrderToken = brandOrderToken,
            brandToken = brandToken,
            shipmentTokens = shipmentTokens,
            pickupToCancelToken = pickupToCancel.token!!.toToken(),
            shouldCancelEntirePickup = shouldCancelEntirePickup,
        )
    }

    override fun cancelPickupsForCancelledShipments(
        brandOrderToken: Token<BRAND_ORDER>,
        shipmentTokens: List<Token<TokenType.SHIPMENT>>,
    ) {
        val brandToken = transactor.callPrimaryReadOnly { session ->
            ShippingBrandOrderViewQueries.findByTokenOrNull(session, brandOrderToken)?.brandToken
        }
        if (brandToken == null) {
            logger.warn(
                message = "Skipping pickup cancellation, could not find the brand order",
                metadata = mapOf(LogMetadataKeys.BRAND_ORDER_TOKEN to brandOrderToken.id),
            )
            return
        }

        val lockResult = globalLock.tryRunWithLock(
            lockName = pickupCreationLockName(brandOrderToken),
            lockDurationMillis = PICKUP_CREATION_LOCK_DURATION_MILLIS,
            giveUpTimeMillis = PICKUP_CREATION_LOCK_WAIT_MILLIS,
        ) {
            cancelActivePickupsOfCancelledShipments(brandOrderToken, brandToken, shipmentTokens)
        }
        if (lockResult is GlobalLock.RunResult.CouldNotLock) {
            logger.warn(
                message = "Cancelling pickups without the pickup creation lock. The shipments are cancelled either " +
                    "way, so their pickups still have to be released.",
                metadata = mapOf(LogMetadataKeys.BRAND_ORDER_TOKEN to brandOrderToken.id),
            )
            cancelActivePickupsOfCancelledShipments(brandOrderToken, brandToken, shipmentTokens)
        }
    }

    private fun cancelActivePickupsOfCancelledShipments(
        brandOrderToken: Token<BRAND_ORDER>,
        brandToken: Token<BRAND>,
        shipmentTokens: List<Token<TokenType.SHIPMENT>>,
    ) {
        for (activePickup in findActivePickupsForShipments(shipmentTokens)) {
            if (activePickup.brandToken != brandToken) {
                logger.warn(
                    message = "Skipping pickup cancellation, the pickup is not owned by the brand order's brand",
                    metadata = pickupCancellationMetadata(brandOrderToken, activePickup.pickup),
                )
                continue
            }

            cancelPickupForCancelledShipments(
                brandOrderToken = brandOrderToken,
                brandToken = brandToken,
                activePickup = activePickup,
            )
        }
    }

    private fun cancelPickupForCancelledShipments(
        brandOrderToken: Token<BRAND_ORDER>,
        brandToken: Token<BRAND>,
        activePickup: ActiveScheduledPickup,
    ) {
        val pickupToCancel = activePickup.pickup
        val pickupToCancelToken = pickupToCancel.token!!.toToken<SCHEDULED_PICKUP>()

        try {
            cancelPickupWithCarrierBestEffort(
                pickupToCancel = pickupToCancel,
                brandOrderToken = brandOrderToken,
                brandToken = brandToken,
                shipmentTokens = activePickup.shipmentTokens,
            )

            recordPickupCancelled(pickupToCancel)

            cancelScheduledPickupAndItsShipments(pickupToCancelToken)
        } catch (e: Exception) {
            logger.error(
                message = "Pickup is still scheduled after the shipments of its brand order were cancelled. " +
                    "The brand cannot schedule a new pickup until it is released.",
                metadata = pickupCancellationMetadata(brandOrderToken, pickupToCancel),
                throwable = e,
            )
            return
        }

        try {
            sendPickupCancelledEmail(
                brandOrderToken = brandOrderToken,
                brandToken = brandToken,
                scheduledPickupToken = pickupToCancelToken,
            )
        } catch (e: Exception) {
            logger.warn(
                message = "The pickup is cancelled but the brand could not be notified about it",
                metadata = pickupCancellationMetadata(brandOrderToken, pickupToCancel),
                throwable = e,
            )
        }
    }

    private fun findActivePickupsForShipments(
        shipmentTokens: List<Token<TokenType.SHIPMENT>>,
    ): List<ActiveScheduledPickup> {
        return transactor.callPrimaryReadOnly { session ->
            ScheduledPickupShipmentQueries
                .findByShipmentTokensAndState(session, shipmentTokens, SCHEDULED)
                .asSequence()
                .map { it.scheduledPickup }
                .distinctBy { it.id }
                .map { dbScheduledPickup ->
                    ActiveScheduledPickup(
                        pickup = wireAdapter.toWire(dbScheduledPickup),
                        brandToken = dbScheduledPickup.brandToken,
                        shipmentTokens = dbScheduledPickup.scheduledPickupShipments
                            .filter { it.state == SCHEDULED }
                            .map { it.shipmentToken },
                    )
                }
                .toList()
        }
    }

    private fun cancelPickupWithCarrierBestEffort(
        pickupToCancel: ScheduledPickup,
        brandOrderToken: Token<BRAND_ORDER>,
        brandToken: Token<BRAND>,
        shipmentTokens: List<Token<TokenType.SHIPMENT>>,
    ) {
        val isCancelledWithCarrier = try {
            cancelPickupWithCarrier(
                pickupToCancel = pickupToCancel,
                brandOrderToken = brandOrderToken,
                brandToken = brandToken,
                shipmentTokens = shipmentTokens,
            )
        } catch (e: Exception) {
            logger.warn(
                message = "Cancelling pickup even though the carrier cancellation failed. " +
                    "Faire absorbs the pickup cost.",
                metadata = pickupCancellationMetadata(brandOrderToken, pickupToCancel),
                throwable = e,
            )
            return
        }

        if (!isCancelledWithCarrier) {
            logger.warn(
                message = "Cancelling pickup even though the carrier rejected the cancellation. " +
                    "Faire absorbs the pickup cost.",
                metadata = pickupCancellationMetadata(brandOrderToken, pickupToCancel),
            )
        }
    }

    private fun cancelPickupWithCarrier(
        pickupToCancel: ScheduledPickup,
        brandOrderToken: Token<BRAND_ORDER>,
        brandToken: Token<BRAND>,
        shipmentTokens: List<Token<TokenType.SHIPMENT>>,
    ): Boolean {
        val earliestPickupAt = requireNotNull(pickupToCancel.earliestPickupAt) {
            "Missing pickup date for pickup: ${pickupToCancel.token}"
        }
        val timeZone = requireNotNull(pickupToCancel.timeZone) {
            "Missing timeZone for pickup: ${pickupToCancel.token}"
        }
        val pickupCarrier = enumValueOrNull<ShipmentPickupCarrier>(pickupToCancel.vendorName)
        val pickupApiClient = requireNotNull(pickupApiClients[pickupCarrier]) { "Couldn't find API for $pickupCarrier" }

        val vendorPickupId = requireNotNull(pickupToCancel.vendorPickupId) {
            "Missing vendorPickupId for pickup: ${pickupToCancel.token}"
        }
        val pickupCountry = requireNotNull(Country.fromIsoCode(pickupToCancel.address?.country)) {
            "Missing pickup country for pickup: ${pickupToCancel.token}"
        }
        val pickupCancellationInfo = try {
            pickupApiClient.cancelPickup(
                vendorPickupId = vendorPickupId,
                pickupCountry = pickupCountry,
                brandOrderToken = brandOrderToken,
                brandToken = brandToken,
                shipmentTokens = shipmentTokens,
                earliestPickupAt = earliestPickupAt.toDateTime(),
                timeZone = timeZone.toDateTimeZone(),
            )
        } catch (e: Exception) {
            recordPickupCancelFailed(pickupToCancel)
            throw e
        }
        val isCancelled = pickupCancellationInfo.success == true
        if (!isCancelled) {
            recordPickupCancelFailed(pickupToCancel)
        }
        return isCancelled
    }

    private fun recordPickupCancelFailed(pickupToCancel: ScheduledPickup) {
        scheduledPickupMetrics.recordPickupFailed(
            pickupCountry = Country.fromIsoCode(pickupToCancel.address?.country)?.iso3166alpha3,
            pickupCarrier = enumValueOrNull<ShipmentPickupCarrier>(pickupToCancel.vendorName),
            operation = PickupFailedMetric.Operation.CANCEL,
        )
    }

    private fun recordPickupCancelled(pickupToCancel: ScheduledPickup) {
        scheduledPickupMetrics.recordPickupCancelled(
            pickupCountry = Country.fromIsoCode(pickupToCancel.address?.country)?.iso3166alpha3,
            pickupCarrier = enumValueOrNull<ShipmentPickupCarrier>(pickupToCancel.vendorName),
        )
    }

    private fun pickupCreationLockName(brandOrderToken: Token<BRAND_ORDER>): String {
        return "scheduled-pickup-create:${brandOrderToken.id}"
    }

    private fun pickupCancellationMetadata(
        brandOrderToken: Token<BRAND_ORDER>,
        pickupToCancel: ScheduledPickup,
    ): Map<String, Any> {
        return mapOf(LogMetadataKeys.BRAND_ORDER_TOKEN to brandOrderToken.id) +
            CustomLogDetails.metadata(
                "scheduledPickupToken" to pickupToCancel.token.orEmpty(),
                "vendorPickupId" to pickupToCancel.vendorPickupId.orEmpty(),
                "vendorName" to pickupToCancel.vendorName.orEmpty(),
            )
    }

    private fun persistCancelPickup(
        brandOrderToken: Token<BRAND_ORDER>,
        brandToken: Token<BRAND>,
        shipmentTokens: List<Token<TokenType.SHIPMENT>>,
        pickupToCancelToken: Token<SCHEDULED_PICKUP>,
        shouldCancelEntirePickup: Boolean,
    ): Boolean {
        if (shouldCancelEntirePickup) {
            cancelScheduledPickupAndItsShipments(pickupToCancelToken)
            sendPickupCancelledEmail(
                brandOrderToken = brandOrderToken,
                brandToken = brandToken,
                scheduledPickupToken = pickupToCancelToken,
            )
            return true
        }

        cancelPickupShipments(brandOrderToken = brandOrderToken, shipmentTokens = shipmentTokens)

        sendPickupCancelledEmail(
            brandOrderToken = brandOrderToken,
            brandToken = brandToken,
            scheduledPickupToken = pickupToCancelToken,
        )

        return true
    }

    private fun cancelPickupShipments(
        brandOrderToken: Token<BRAND_ORDER>,
        shipmentTokens: List<Token<TokenType.SHIPMENT>>,
    ) {
        transactor.callPrimary { session ->
            val dbShipments = MonolithReplicatedShipmentQueries.findByTokens(session, shipmentTokens)
            if (dbShipments.isEmpty()) {
                logger.warn("Could not find dbShipments for $brandOrderToken", mapOf("brandOrderToken" to brandOrderToken))
                throw badRequest("Could not find dbShipments for $brandOrderToken")
            }

            val dbActivePickupShipmentsByShipmentToken = ScheduledPickupShipmentQueries
                .findByShipmentTokensAndState(session, dbShipments.map { it.token }, SCHEDULED)
                .groupBy { it.shipmentToken }
            for (dbShipment in dbShipments) {
                val dbScheduledPickupShipment =
                    dbActivePickupShipmentsByShipmentToken[dbShipment.token]?.singleOrNull() ?: continue
                dbScheduledPickupShipment.cancel()
                session.update(dbScheduledPickupShipment)
            }
        }
    }

    private fun cancelScheduledPickupAndItsShipments(pickupToCancelToken: Token<SCHEDULED_PICKUP>) {
        transactor.callPrimary { session ->
            val dbScheduledPickup = ScheduledPickupQueries.findByToken(session, pickupToCancelToken)
            for (dbScheduledPickupShipment in dbScheduledPickup.scheduledPickupShipments) {
                if (dbScheduledPickupShipment.state != SCHEDULED) continue

                dbScheduledPickupShipment.cancel()
                session.update(dbScheduledPickupShipment)
            }
            dbScheduledPickup.cancel()
            session.update(dbScheduledPickup)
        }
    }

    private fun sendPickupCancelledEmail(
        brandOrderToken: Token<BRAND_ORDER>,
        brandToken: Token<BRAND>,
        scheduledPickupToken: Token<SCHEDULED_PICKUP>,
    ) {
        try {
            outgoingEmailSender.sendNow(
                template = EmailTemplate.SHIPMENT_PICKUP_CANCELED,
                toBrand = brandToken,
                data = ShipmentPickupCancelledEmailData(
                    brandOrderToken = brandOrderToken.id,
                    scheduledPickupToken = scheduledPickupToken.id,
                ),
                idempotenceToken = "SHIPMENT_PICKUP_CANCELED:$brandOrderToken:$scheduledPickupToken",
            )
        } catch (expectedFailure: Exception) {
            logger.warn(
                expectedFailure,
                "Failed to send pickup cancelled email",
                mapOf(LogMetadataKeys.BRAND_ORDER_TOKEN to brandOrderToken.id) +
                    CustomLogDetails.metadata("scheduledPickupToken" to scheduledPickupToken.id),
            )
        }
    }
}

private data class ScheduledPickupData(
    val createdPickup: EasyPostPickup?,
    val boughtPickup: EasyPostPickup?,
    val cutoffDateTime: DateTime?,
    val errorMessage: String? = null,
)

private data class ActiveScheduledPickup(
    val pickup: ScheduledPickup,
    val brandToken: Token<BRAND>?,
    val shipmentTokens: List<Token<TokenType.SHIPMENT>>,
)
