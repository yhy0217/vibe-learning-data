package com.faire.vendor.ups

import com.faire.address.Country
import com.faire.address.longName
import com.faire.api.ApiException.Companion.badRequest
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.abbreviate
import com.faire.common.fromJsonSafe
import com.faire.common.toDateTime
import com.faire.common.toDateTimeZone
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.proto.data.Address
import com.faire.proto.data.FaireMoney
import com.faire.proto.shipping.api.ShipmentPickupCancellationInfo
import com.faire.proto.shipping.api.ShipmentPickupCustomerInfo
import com.faire.proto.shipping.api.ShipmentPickupInfo
import com.faire.proto.shipping.api.ShipmentPickupItem
import com.faire.proto.shipping.api.ShipmentPickupLocation
import com.faire.proto.shipping.api.ShipmentPickupRate
import com.faire.proto.shipping.api.ShipmentPickupWindow
import com.faire.proto.ups.UpsCreatePickupRequest
import com.faire.proto.ups.UpsCreatePickupRequest.CreatePickupRequest
import com.faire.proto.ups.UpsCreatePickupRequest.CreatePickupRequest.Shipper
import com.faire.proto.ups.UpsCreatePickupRequest.CreatePickupRequest.Shipper.Account
import com.faire.proto.ups.UpsErrorResponse
import com.faire.proto.ups.UpsGetPickupRateRequest
import com.faire.proto.ups.UpsGetPickupRateRequest.UpsPickupRateRequest
import com.faire.proto.ups.UpsPickupAddress
import com.faire.proto.ups.UpsPickupDateInfo
import com.faire.secret_config_vars.SecretConfigVars
import com.faire.settings.Settings
import com.faire.settings.ShipWithFaireSetting
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.backend_views.MonolithReplicatedShipmentQueries
import com.faire.shipments.pickups.PickupsApiClient
import com.faire.shipments.pickups.getDisplayName
import com.faire.vendor.ups.api.UpsPickupsApiException
import com.faire.vendor.ups.api.UpsServiceAccount
import com.faire.vendor.ups.api.UpsServiceApi
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import retrofit2.Response

private const val ALTERNATE_ADDRESS_INDICATOR_YES = "Y"
private const val RESIDENTIAL_INDICATOR_YES = "Y"
private const val RESIDENTIAL_INDICATOR_NO = "N"
private const val PICKUP_SERVICE_OPTION_FUTURE_DAY = "02"
private const val PICKUP_SERVICE_OPTION_SPECIFIC_DAY = "03"
private const val PICKUP_FORMAT_DATE = "yyyyMMdd"
private const val PICKUP_FORMAT_TIME = "HHmm"
private const val PICKUP_PAYMENT_METHOD = "01"
private const val PICKUP_ALTERNATE_ADDRESS_INDICATOR = "Y"
private const val PICKUP_RATE_PICKUP_INDICATOR = "Y"
private const val PICKUP_CANCEL_SUCCESS_CODE = "1"
private const val PICKUP_CONTACT_NAME_MAX_LENGTH = 21
private const val PICKUP_COMPANY_NAME_MAX_LENGTH = 26
private const val PICKUP_ADDRESS_LINE_MAX_LENGTH = 72
private const val ONE_DAY_MILLIS = 24 * 60 * 60 * 1000
private const val UPS_PICKUP_CARRIER = "UPS"

private val logger = Logger.getLogger(ProductArea.SHIPPING)

@Singleton
internal class UpsPickupsApiClient @Inject constructor(
    private val oAuthServiceApis: Map<UpsServiceAccount, @JvmSuppressWildcards UpsServiceApi>,
    private val gson: Gson,
    private val secretConfigVars: SecretConfigVars,
    private val clock: Clock,
    private val settings: Settings,
    private val transactor: Transactor,
) : PickupsApiClient {

    override fun getPickupRate(
        pickupLocation: ShipmentPickupLocation,
        pickupWindow: ShipmentPickupWindow?,
        pickupCarrierService: String?,
        brandToken: Token<BRAND>?,
    ): ShipmentPickupRate {
        val pickupAddress = requireNotNull(pickupLocation.pickupAddress) { "pickup address cannot be null" }
        val pickupCountry = requireNotNull(Country.fromIsoCode(pickupAddress.country)) { "pickup country cannot be null" }
        val serviceAccount = getServiceAccountForPickup(
            pickupCountry = pickupCountry,
            brandToken = brandToken,
        )
        val upsServiceApi = getOAuthServiceApi(serviceAccount)

        val pickupRateRequest = createGetPickupRateRequest(
            pickupAddress = pickupAddress,
            pickupCountry = pickupCountry,
            isResidence = pickupLocation.isResidence == true,
            earliestLocalPickupAt = pickupWindow?.earliestLocalPickupAtTime?.toDateTime(),
            latestLocalPickupAt = pickupWindow?.latestLocalPickupAtTime?.toDateTime(),
        )
        val metadata = pickupMetadata(pickupCountry = pickupCountry)

        logger.info("UpsGetPickupRateRequest: ${gson.toJson(pickupRateRequest)}", metadata)

        val response = upsServiceApi
            .getPickupRate(pickupRateRequest)
            .execute()

        val body = response.body()
        logger.info("UpsGetPickupResponse: $body", metadata)

        val pickupRateResponse = body?.pickupRateResponse
        if (pickupRateResponse == null) {
            val exception = createUpsPickupsApiException(response)
            logger.warn(
                message = "Error occurred when getting pickup rate from UPS: ${exception.message} ${exception.errorCode}",
                metadata = metadata,
            )
            throw exception
        }

        return ShipmentPickupRate(
            pickupCost = pickupRateResponse.rateResult?.toChargedPrice(),
        )
    }

    override fun createPickup(
        pickupLocation: ShipmentPickupLocation,
        pickupWindow: ShipmentPickupWindow?,
        pickupItems: List<ShipmentPickupItem>,
        customValues: FaireMoney?,
        pickupCustomerInfo: ShipmentPickupCustomerInfo,
        brandOrderToken: Token<BRAND_ORDER>,
        brandToken: Token<BRAND>?,
        shipmentTokens: List<Token<TokenType.SHIPMENT>>,
    ): ShipmentPickupInfo {
        val pickupAddress = requireNotNull(pickupLocation.pickupAddress) { "pickup address cannot be null" }
        val pickupCountry = requireNotNull(Country.fromIsoCode(pickupAddress.country)) { "pickup country cannot be null" }
        val serviceAccount = getServiceAccountForPickup(
            pickupCountry = pickupCountry,
            brandToken = brandToken,
            shipmentTokens = shipmentTokens,
        )
        val upsServiceApi = getOAuthServiceApi(serviceAccount)

        val timeZone = requireNotNull(pickupWindow?.timezone) { "timezone cannot be null" }.toDateTimeZone()
        val pickupRequest = createPickupCreationRequest(
            pickupAddress = pickupAddress,
            pickupCountry = pickupCountry,
            isResidence = pickupLocation.isResidence == true,
            earliestLocalPickupAt = pickupWindow.earliestPickupAtTime?.toDateTime()?.withZone(timeZone),
            latestLocalPickupAt = pickupWindow.latestPickupAtTime?.toDateTime()?.withZone(timeZone),
            pickupItems = pickupItems,
            pickupCustomerInfo = pickupCustomerInfo,
            pickupLocation = pickupLocation,
            accountNumber = getAccountNumber(serviceAccount),
            isUpsDapPickup = serviceAccount == UpsServiceAccount.UPS_DAP_MASTER,
        )
        val metadata = pickupMetadata(
            pickupCountry = pickupCountry,
            brandOrderToken = brandOrderToken,
        )

        logger.info("UpsCreatePickupRequest: ${gson.toJson(pickupRequest)}", metadata)

        val response = upsServiceApi
            .createPickup(pickupRequest)
            .execute()

        val body = response.body()
        logger.info("UpsCreatePickupResponse: $body", metadata)

        val upsCreatePickupResponse = body?.pickupCreationResponse

        if (upsCreatePickupResponse == null) {
            val exception = createUpsPickupsApiException(response)
            logger.warn(
                message = "Error occurred when creating pickup with UPS: ${exception.message} ${exception.errorCode}",
                metadata = metadata,
            )
            throw exception
        }

        return ShipmentPickupInfo(
            vendorPickupId = upsCreatePickupResponse.PRN,
            pickupCost = upsCreatePickupResponse.rateResult?.toChargedPrice(),
        )
    }

    override fun cancelPickup(
        vendorPickupId: String,
        pickupCountry: Country,
        brandOrderToken: Token<BRAND_ORDER>,
        brandToken: Token<BRAND>,
        shipmentTokens: List<Token<TokenType.SHIPMENT>>,
        earliestPickupAt: DateTime,
        timeZone: DateTimeZone,
    ): ShipmentPickupCancellationInfo {
        require(vendorPickupId.isNotEmpty()) { "Vendor Pickup Id cannot be empty" }

        val metadata = pickupMetadata(
            pickupCountry = pickupCountry,
            brandOrderToken = brandOrderToken,
        )
        val now = clock.currentTimeMillis()
        val timeUntilScheduledPickupMillis = earliestPickupAt.millis - now
        if (timeUntilScheduledPickupMillis < ONE_DAY_MILLIS) {
            logger.warn(
                message = "Cannot cancel $vendorPickupId of $brandOrderToken at ${now.toDateTime().withZone(timeZone)}. " +
                    "It's scheduled for ${earliestPickupAt.withZone(timeZone)}",
                metadata = metadata,
            )
            throw badRequest("Cannot cancel a pickup that's scheduled for pickup in less than 24 hours from now")
        }

        val serviceAccount = getServiceAccountForPickup(
            pickupCountry = pickupCountry,
            brandToken = brandToken,
            shipmentTokens = shipmentTokens,
        )
        val upsServiceApi = getOAuthServiceApi(serviceAccount)

        logger.info(
            message = "UPS cancel pickup request vendorPickupId: $vendorPickupId",
            metadata = metadata,
        )

        val response = upsServiceApi
            .cancelPickup(pickupReferenceNumber = vendorPickupId)
            .execute()

        val body = response.body()
        logger.info(
            message = "UpsCancelPickupResponse: $body",
            metadata = metadata,
        )

        val cancelPickupResponse = body?.pickupCancelResponse
        if (cancelPickupResponse == null) {
            val exception = createUpsPickupsApiException(response)
            logger.warn(
                message = "Error occurred when canceling pickup with UPS: ${exception.message} ${exception.errorCode}",
                metadata = metadata,
            )
            throw exception
        }

        return ShipmentPickupCancellationInfo(
            success = cancelPickupResponse.response?.responseStatus?.code == PICKUP_CANCEL_SUCCESS_CODE,
        )
    }

    private fun createPickupCreationRequest(
        pickupAddress: Address,
        pickupCountry: Country,
        isResidence: Boolean,
        earliestLocalPickupAt: DateTime?,
        latestLocalPickupAt: DateTime?,
        pickupItems: List<ShipmentPickupItem>,
        pickupCustomerInfo: ShipmentPickupCustomerInfo,
        pickupLocation: ShipmentPickupLocation,
        accountNumber: String,
        isUpsDapPickup: Boolean,
    ): UpsCreatePickupRequest {
        val upsPickupAddress = UpsPickupAddress(
            addressLine = getAddressLineForCreatePickup(pickupAddress),
            city = pickupAddress.city,
            postalCode = pickupAddress.postalCode,
            stateProvince = getStateProvinceForCountry(pickupAddress, pickupCountry),
            countryCode = pickupCountry.iso3166alpha2.name,
            residentialIndicator = if (isResidence) RESIDENTIAL_INDICATOR_YES else RESIDENTIAL_INDICATOR_NO,
            phone = UpsPickupAddress.UpsPhone(
                number = pickupCustomerInfo.phone?.number,
                extension = pickupCustomerInfo.phone?.extension,
            ),
            companyName = pickupCustomerInfo.companyName?.take(PICKUP_COMPANY_NAME_MAX_LENGTH),
            contactName = pickupCustomerInfo.contactName?.take(PICKUP_CONTACT_NAME_MAX_LENGTH),
            pickupPoint = pickupLocation.pickupPoint?.getDisplayName(),
        )

        require(earliestLocalPickupAt != null && latestLocalPickupAt != null) {
            "Pickup window must be valid to create a pickup"
        }

        val pickupDateInfo = UpsPickupDateInfo(
            readyTime = earliestLocalPickupAt.toString(PICKUP_FORMAT_TIME),
            closeTime = latestLocalPickupAt.toString(PICKUP_FORMAT_TIME),
            pickupDate = earliestLocalPickupAt.toString(PICKUP_FORMAT_DATE),
        )

        val shipper = Shipper(
            account = Account(
                accountNumber = accountNumber,
                accountCountryCode = pickupCountry.iso3166alpha2.name,
            ),
        )

        return UpsCreatePickupRequest(
            pickupCreationRequest = CreatePickupRequest(
                ratePickupIndicator = PICKUP_RATE_PICKUP_INDICATOR,
                shipper = shipper,
                pickupDateInfo = pickupDateInfo,
                pickupAddress = upsPickupAddress,
                alternateAddressIndicator = PICKUP_ALTERNATE_ADDRESS_INDICATOR,
                pickupPiece = pickupItems.getPickupPieces(
                    serviceCode = if (isUpsDapPickup) PICKUP_SERVICE_CODE_UPS_DAP else PICKUP_SERVICE_CODE,
                ),
                overweightIndicator = pickupItems.getOverWeightIndicator(),
                paymentMethod = PICKUP_PAYMENT_METHOD,
                specialInstruction = pickupCustomerInfo.specialInstruction,
                referenceNumber = pickupCustomerInfo.referenceNumber,
            ),
        )
    }

    private fun createGetPickupRateRequest(
        pickupAddress: Address,
        pickupCountry: Country,
        isResidence: Boolean,
        earliestLocalPickupAt: DateTime?,
        latestLocalPickupAt: DateTime?,
    ): UpsGetPickupRateRequest {
        val upsPickupAddress = UpsPickupAddress(
            addressLine = pickupAddress.address1,
            city = pickupAddress.city,
            postalCode = pickupAddress.postalCode,
            stateProvince = getStateProvinceForCountry(pickupAddress, pickupCountry),
            countryCode = pickupCountry.iso3166alpha2.name,
            residentialIndicator = if (isResidence) RESIDENTIAL_INDICATOR_YES else RESIDENTIAL_INDICATOR_NO,
        )

        val isPickupDateAvailable = earliestLocalPickupAt != null && latestLocalPickupAt != null
        val upsPickupRateRequest = UpsPickupRateRequest(
            pickupAddress = upsPickupAddress,
            alternateAddressIndicator = ALTERNATE_ADDRESS_INDICATOR_YES,
            serviceDateOption = if (isPickupDateAvailable) {
                PICKUP_SERVICE_OPTION_SPECIFIC_DAY
            } else {
                PICKUP_SERVICE_OPTION_FUTURE_DAY
            },
        )

        // if date is not available, exclude date info in request
        if (!isPickupDateAvailable) {
            return UpsGetPickupRateRequest(pickupRateRequest = upsPickupRateRequest)
        }

        return UpsGetPickupRateRequest(
            pickupRateRequest = upsPickupRateRequest.copy(
                // date is available, include date info in request
                pickupDateInfo = UpsPickupDateInfo(
                    readyTime = earliestLocalPickupAt.toString(PICKUP_FORMAT_TIME),
                    closeTime = latestLocalPickupAt.toString(PICKUP_FORMAT_TIME),
                    pickupDate = earliestLocalPickupAt.toString(PICKUP_FORMAT_DATE),
                ),
            ),
        )
    }

    private fun getServiceAccountForPickup(
        pickupCountry: Country,
        brandToken: Token<BRAND>?,
        shipmentTokens: List<Token<TokenType.SHIPMENT>>? = null,
    ): UpsServiceAccount {
        return UpsServiceAccount.getServiceAccountForCountry(
            country = pickupCountry,
            useUpsDapMasterAccount = shouldUseUpsDapPickupService(
                pickupCountry = pickupCountry,
                brandToken = brandToken,
                shipmentTokens = shipmentTokens,
            ),
        )
    }

    private fun getOAuthServiceApi(serviceAccount: UpsServiceAccount): UpsServiceApi {
        return requireNotNull(oAuthServiceApis[serviceAccount]) {
            "UPS Oauth service API not found for service account ${serviceAccount.name}"
        }
    }

    private fun shouldUseUpsDapPickupService(
        pickupCountry: Country,
        brandToken: Token<BRAND>?,
        shipmentTokens: List<Token<TokenType.SHIPMENT>>?,
    ): Boolean {
        if (brandToken == null || pickupCountry != Country.USA) {
            return false
        }

        return shipmentTokens == null || hasUpsDapShipment(shipmentTokens)
    }

    private fun hasUpsDapShipment(shipmentTokens: List<Token<TokenType.SHIPMENT>>): Boolean {
        if (shipmentTokens.isEmpty()) {
            return false
        }

        return transactor.callPrimaryReadOnly { session ->
            MonolithReplicatedShipmentQueries.findByTokens(session, shipmentTokens)
                .any { shipment -> shipment.provider == ShipmentCarrier.UPS_DAP }
        }
    }

    private fun getAccountNumber(serviceAccount: UpsServiceAccount): String {
        return secretConfigVars.getSecretWithFallback(
            serviceAccount.accountNumber,
            serviceAccount.fallbackAccountNumber,
        ).unsafelyDecode()
    }

    private fun <T> createUpsPickupsApiException(
        response: Response<T>,
    ): UpsPickupsApiException {
        val errorBody = response.errorBody()?.string()
        val upsError = errorBody?.let { gson.fromJsonSafe<UpsErrorResponse>(it) }?.response
        val errorCode = upsError?.errors?.firstOrNull()?.code
        val errorMessage = upsError?.errors?.firstOrNull()?.message
        val errorType = UpsPickupsApiException.ErrorType.fromErrorCode(errorCode)
        return UpsPickupsApiException(
            errorType = errorType,
            errorCode = errorCode,
            message = errorMessage,
        )
    }

    private fun getAddressLineForCreatePickup(pickupAddress: Address): String? {
        return if (pickupAddress.address2 == null) {
            pickupAddress.address1?.abbreviate(PICKUP_ADDRESS_LINE_MAX_LENGTH)
        } else {
            "${pickupAddress.address1} ${pickupAddress.address2}".abbreviate(PICKUP_ADDRESS_LINE_MAX_LENGTH)
        }
    }

    private fun getStateProvinceForCountry(address: Address, country: Country): String? {
        val isLongNameForStateProvinceEnabled = settings.get(
            country,
            ShipWithFaireSetting.ENABLE_LONG_NAME_FOR_STATE_PROVINCE_UPS_PICKUP_ADDRESS,
        )
        return if (isLongNameForStateProvinceEnabled) {
            address.stateOrProvince?.longName ?: address.state
        } else {
            address.state
        }
    }

    private fun pickupMetadata(
        pickupCountry: Country,
        brandOrderToken: Token<BRAND_ORDER>? = null,
    ): Map<String, Any> = buildMap {
        put("pickupCarrier", UPS_PICKUP_CARRIER)
        put("pickupCountry", pickupCountry.iso3166alpha3.name)
        put("pickupCountryAlpha2", pickupCountry.iso3166alpha2.name)
        if (brandOrderToken != null) put("brandOrderToken", brandOrderToken)
    }

    companion object {
        const val OVERWEIGHT_INDICATOR_YES = "Y"
        const val OVERWEIGHT_INDICATOR_NO = "N"
        const val PICKUP_CONTAINER_CODE = "01"
        const val PICKUP_MAXIMUM_LBS = 70
        const val PICKUP_MAXIMUM_KG = 32
        const val PICKUP_SERVICE_CODE = "011"
        const val PICKUP_SERVICE_CODE_UPS_DAP = "003"
    }
}
