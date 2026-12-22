package com.faire.vendor.dhl

import com.faire.address.Country
import com.faire.api.ApiException.Companion.badRequest
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.fromJsonSafe
import com.faire.common.roundToThreeDecimalPoints
import com.faire.common.toDateTime
import com.faire.common.toDateTimeZone
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.isCanaryIslands
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.proto.data.Address
import com.faire.proto.data.FaireMoney
import com.faire.proto.dhl.DhlAccount
import com.faire.proto.dhl.DhlCreatePickupRequest
import com.faire.proto.dhl.DhlErrorResponse
import com.faire.proto.shipping.api.Dimensions
import com.faire.proto.shipping.api.ShipmentPickupCancellationInfo
import com.faire.proto.shipping.api.ShipmentPickupCustomerInfo
import com.faire.proto.shipping.api.ShipmentPickupInfo
import com.faire.proto.shipping.api.ShipmentPickupItem
import com.faire.proto.shipping.api.ShipmentPickupLocation
import com.faire.proto.shipping.api.ShipmentPickupRate
import com.faire.proto.shipping.api.ShipmentPickupWindow
import com.faire.secret_config_vars.SecretConfigVars
import com.faire.settings.InternationalSettingV2.DHL_PICKUP_COST_230419
import com.faire.settings.Settings
import com.faire.shipments.backend_views.MigratingShippingBrandQueries
import com.faire.shipments.pickups.PickupsApiClient
import com.faire.shipments.pickups.getDisplayName
import com.faire.vendor.dhl.api.DhlApiException
import com.faire.vendor.dhl.api.DhlServiceAccount
import com.faire.vendor.dhl.api.DhlServiceApi
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import retrofit2.Response
import kotlin.collections.get

private const val PLANNED_PICKUP_DATE_TIME_FORMAT_PREFIX = "YYYY-MM-dd"
private const val PLANNED_PICKUP_DATE_TIME_FORMAT_SUFFIX = "HH:mm:ss"

private const val PICKUP_ADDRESS_LINE_MAX_LENGTH = 45
private const val PLANNED_CLOSE_TIME_FORMAT = "HH:mm"
private const val PICKUP_CANCEL_SUCCESS_STATUS_CODE = 200
private const val PICKUP_CANCEL_NAME_MAX_LENGTH = 45
private const val DHL_EXPRESS_ACCOUNT_TYPE = "shipper"
private const val ONE_DAY_MILLIS = 24 * 60 * 60 * 1000

private val logger = Logger.getLogger(ProductArea.SHIPPING)

@Singleton
internal class DhlPickupsApiClient @Inject constructor(
    private val serviceApis: Map<DhlServiceAccount, @JvmSuppressWildcards DhlServiceApi>,
    private val gson: Gson,
    private val secretConfigVars: SecretConfigVars,
    private val transactor: Transactor,
    private val settings: Settings,
    private val clock: Clock,
) : PickupsApiClient {

    // DHL pickups are free with our negotiated rates
    override fun getPickupRate(
        pickupLocation: ShipmentPickupLocation,
        pickupWindow: ShipmentPickupWindow?,
        pickupCarrierService: String?,
        brandToken: Token<BRAND>?,
    ): ShipmentPickupRate {
        val pickupCountry = requireNotNull(Country.fromIsoCode(pickupLocation.pickupAddress?.country)) {
            "pickup country cannot be null"
        }
        val dhlServiceApi = requireNotNull(getServiceApiForCountry(pickupCountry)) {
            "DHL service not found for country: ${pickupCountry.iso3166alpha3.name}"
        }

        // TODO: @Aryan Change this to throw DHL exception
        val postalCode = pickupLocation.pickupAddress?.postalCode
            ?: throw RuntimeException("Postal code is null")
        val response = dhlServiceApi
            .validateAddress(
                type = "pickup",
                countryCode = pickupCountry.iso3166alpha2.toString(),
                postalCode = postalCode,
            )
            .execute()

        val body = response.body()
        logger.info("DhlValidateAddressResponse: $body")

        body?.address ?: throw createDhlPickupsApiException(response)

        val pickupCostForCountryMap = settings.get(DHL_PICKUP_COST_230419)
        val pickupCost = pickupCostForCountryMap[pickupLocation.pickupAddress?.country] ?: FaireMoney(0, "USD")

        return ShipmentPickupRate(
            pickupCost = pickupCost,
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
        val dhlServiceApi = requireNotNull(getServiceApiForCountry(pickupCountry)) {
            "DHL service not found for country: ${pickupCountry.iso3166alpha3.name}"
        }

        val requiredPickupWindow = requireNotNull(pickupWindow) { "pickup window cannot be null" }
        val timeZone = requireNotNull(requiredPickupWindow.timezone) { "timezone cannot be null" }.toDateTimeZone()

        val pickupRequest = createPickupCreationRequest(
            pickupAddress = pickupAddress,
            pickupPoint = pickupLocation.pickupPoint,
            pickupCountry = pickupCountry,
            earliestLocalPickupAt = requiredPickupWindow.earliestPickupAtTime?.toDateTime()?.withZone(timeZone),
            latestLocalPickupAt = requiredPickupWindow.latestPickupAtTime?.toDateTime()?.withZone(timeZone),
            pickupItems = pickupItems,
            pickupCustomerInfo = pickupCustomerInfo,
            customsValue = customValues,
        )

        logger.info(
            "DhlCreatePickupRequest: ${gson.toJson(pickupRequest)}",
            mapOf("brandOrderToken" to brandOrderToken),
        )

        val response = dhlServiceApi
            .createPickup(pickupRequest)
            .execute()

        val body = response.body()
        logger.info("DhlCreatePickupResponse: $body", mapOf("brandOrderToken" to brandOrderToken))

        val dhlCreatePickupResponse = body?.dispatchConfirmationNumbers?.firstOrNull()
            ?: throw createDhlPickupsApiException(response)

        return ShipmentPickupInfo(
            vendorPickupId = dhlCreatePickupResponse,
            pickupCost = getPickupRate(pickupLocation, pickupWindow).pickupCost,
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

        val now = clock.currentTimeMillis()
        val timeUntilScheduledPickupMillis = earliestPickupAt.millis - now
        if (timeUntilScheduledPickupMillis < ONE_DAY_MILLIS) {
            logger.warn(
                message = "Cannot cancel $vendorPickupId of $brandOrderToken at ${now.toDateTime().withZone(timeZone)}. " +
                    "It's scheduled for ${earliestPickupAt.withZone(timeZone)}",
                metadata = mapOf("brandOrderToken" to brandOrderToken),
            )
            throw badRequest("Cannot cancel a pickup that's scheduled for pickup in less than 24 hours from now")
        }

        val dhlServiceApi = getServiceApiForCountry(pickupCountry)
        requireNotNull(dhlServiceApi) { "DHL service not found for country: ${pickupCountry.iso3166alpha3.name}" }

        logger.info(
            message = "DHL cancel pickup request vendorPickupId: $vendorPickupId",
            metadata = mapOf("brandOrderToken" to brandOrderToken),
        )

        val requestorName = transactor.callPrimaryReadOnly { session ->
            val dbBrand = MigratingShippingBrandQueries.findByToken(session, brandToken)
            dbBrand.name.take(PICKUP_CANCEL_NAME_MAX_LENGTH)
        }

        val reason = "No longer needed"

        val response = dhlServiceApi
            .cancelPickup(dispatchConfirmationNumber = vendorPickupId, reason = reason, requestorName = requestorName)
            .execute()

        val body = response.body()
        logger.info(
            message = "DhlCancelPickupResponse: $body",
            metadata = mapOf("brandOrderToken" to brandOrderToken),
        )

        if (body == null) {
            val exception = createDhlPickupsApiException(response)
            logger.warn(
                message = "Error occurred when canceling pickup with DHL: ${exception.title} ${exception.message}",
                metadata = mapOf("brandOrderToken" to brandOrderToken),
            )
            throw exception
        }

        return ShipmentPickupCancellationInfo(
            success = response.code() == PICKUP_CANCEL_SUCCESS_STATUS_CODE,
        )
    }

    private fun createPickupCreationRequest(
        pickupAddress: Address,
        pickupPoint: ShipmentPickupLocation.PickupPoint?,
        pickupCountry: Country,
        earliestLocalPickupAt: DateTime?,
        latestLocalPickupAt: DateTime?,
        pickupItems: List<ShipmentPickupItem>,
        pickupCustomerInfo: ShipmentPickupCustomerInfo,
        customsValue: FaireMoney?,
    ): DhlCreatePickupRequest {
        require(earliestLocalPickupAt != null && latestLocalPickupAt != null) {
            "Pickup window must be valid to create a pickup"
        }

        val (address1, restOfAddress1) = getSplitAddress(pickupAddress.address1)
        val combinedAddress = "${(restOfAddress1 ?: "")}, ${(pickupAddress.address2 ?: "")}"
            .trim().trim(',').trim().ifEmpty { null }
        val (address2, restOfAddress2) = getSplitAddress(combinedAddress)
        val address3 = restOfAddress2?.take(PICKUP_ADDRESS_LINE_MAX_LENGTH)?.trim()

        val countryCode = if (pickupAddress.isCanaryIslands()) {
            CANARY_ISLANDS_COUNTRY_CODE
        } else {
            pickupCountry.iso3166alpha2.name
        }

        val shipperPostalAddress = DhlCreatePickupRequest.PostalAddress(
            postalCode = pickupAddress.postalCode,
            cityName = pickupAddress.city,
            countryCode = countryCode,
            addressLine1 = address1,
            addressLine2 = address2,
            addressLine3 = address3,
        )

        val shipperContactInformation = DhlCreatePickupRequest.ContactInformation(
            email = pickupCustomerInfo.email,
            phone = pickupCustomerInfo.phone?.number,
            companyName = pickupCustomerInfo.companyName,
            fullName = pickupCustomerInfo.contactName,
        )

        val shipperDetails = DhlCreatePickupRequest.ShippingDetails(
            postalAddress = shipperPostalAddress,
            contactInformation = shipperContactInformation,
        )

        val customerDetails = DhlCreatePickupRequest.CustomerDetails(
            shipperDetails = shipperDetails,
        )

        val serviceAccount = DhlServiceAccount.getServiceAccountForCountry(pickupCountry)
        val accountNumber = if (serviceAccount.fallbackAccountNumber != null) {
            secretConfigVars.getSecretWithFallback(serviceAccount.accountNumber, serviceAccount.fallbackAccountNumber)
        } else {
            secretConfigVars.getSecretOrThrow(serviceAccount.accountNumber)
        }.unsafelyDecode()

        val accounts = listOf(
            DhlAccount(
                typeCode = DHL_EXPRESS_ACCOUNT_TYPE,
                number = accountNumber,
            ),
        )

        val packages: MutableList<DhlCreatePickupRequest.Package> = mutableListOf()

        for (pickupItem in pickupItems) {
            val pickupPackage = DhlCreatePickupRequest.Package(
                weight = pickupItem.weight?.toFloatOrNull()?.roundToThreeDecimalPoints(),

                dimensions = Dimensions(
                    length = pickupItem.dimensions?.length,
                    width = pickupItem.dimensions?.width,
                    height = pickupItem.dimensions?.height?.let { if (it >= 1) it else 1f } ?: 1f,
                ),
            )
            packages.add(pickupPackage)
        }

        val shipmentDetails = if (customsValue != null) {
            DhlCreatePickupRequest.ShipmentDetails(
                productCode = "P", // TODO @Aryan get product code passed here
                accounts = accounts,
                unitOfMeasurement = pickupItems[0].unitOfMeasurement,
                isCustomsDeclarable = true,
                declaredValue = customsValue.amountCents?.div(100f),
                declaredValueCurrency = customsValue.currency,
                packages = packages,
            )
        } else {
            DhlCreatePickupRequest.ShipmentDetails(
                productCode = "P", // TODO @Aryan get product code passed here
                accounts = accounts,
                unitOfMeasurement = pickupItems[0].unitOfMeasurement,
                isCustomsDeclarable = false,
                packages = packages,
            )
        }

        val formattedEarliestLocalPickupAt =
            earliestLocalPickupAt.toString(PLANNED_PICKUP_DATE_TIME_FORMAT_PREFIX) + "T" +
                earliestLocalPickupAt.toString(PLANNED_PICKUP_DATE_TIME_FORMAT_SUFFIX)

        return DhlCreatePickupRequest(
            plannedPickupDateAndTime = formattedEarliestLocalPickupAt,
            location = pickupPoint?.getDisplayName(),
            closeTime = latestLocalPickupAt.toString(PLANNED_CLOSE_TIME_FORMAT),
            accounts = accounts,
            customerDetails = customerDetails,
            shipmentDetails = listOf(shipmentDetails),
        )
    }

    private fun getSplitAddress(address: String?): SplitAddress {
        return SplitAddress(
            truncated = address?.take(PICKUP_ADDRESS_LINE_MAX_LENGTH)?.trim(),
            rest = address?.let { nonNullAddress ->
                if (nonNullAddress.length > PICKUP_ADDRESS_LINE_MAX_LENGTH) {
                    nonNullAddress.substring(PICKUP_ADDRESS_LINE_MAX_LENGTH).trim()
                } else {
                    null
                }
            },
        )
    }

    private fun getServiceApiForCountry(country: Country): DhlServiceApi? {
        return when (country) {
            Country.AUT -> serviceApis[DhlServiceAccount.DHL_AUT]
            Country.BEL -> serviceApis[DhlServiceAccount.DHL_BEL]
            Country.DEU -> serviceApis[DhlServiceAccount.DHL_DEU]
            Country.DNK -> serviceApis[DhlServiceAccount.DHL_DNK]
            Country.ESP -> serviceApis[DhlServiceAccount.DHL_ESP]
            Country.FIN -> serviceApis[DhlServiceAccount.DHL_FIN]
            Country.FRA -> serviceApis[DhlServiceAccount.DHL_FRA]
            Country.GBR -> serviceApis[DhlServiceAccount.DHL_GBR]
            Country.IRL -> serviceApis[DhlServiceAccount.DHL_IRL]
            Country.ITA -> serviceApis[DhlServiceAccount.DHL_ITA]
            Country.NLD -> serviceApis[DhlServiceAccount.DHL_NLD]
            Country.NOR -> serviceApis[DhlServiceAccount.DHL_NOR]
            Country.PRT -> serviceApis[DhlServiceAccount.DHL_PRT]
            Country.SWE -> serviceApis[DhlServiceAccount.DHL_SWE]
            else -> throw IllegalArgumentException("DHL service not found for country: ${country.iso3166alpha3.name}")
        }
    }

    private fun <T> createDhlPickupsApiException(
        response: Response<T>,
    ): DhlApiException {
        logger.warn(message = "Exception occurred for pickup with DHL: $response")

        val errorBody = response.errorBody()?.string()
        val dhlErrorResponse = errorBody?.let { gson.fromJsonSafe<DhlErrorResponse>(it) }
        return DhlApiException.fromDhlErrorResponse(dhlErrorResponse)
    }

    private data class SplitAddress(
        val truncated: String?,
        val rest: String?,
    )

    companion object {
        const val CANARY_ISLANDS_COUNTRY_CODE = "IC"
    }
}
