package com.faire.vendor.fedex

import com.faire.address.Country
import com.faire.address.abbreviation
import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.BadRequestException
import com.faire.api.requireRequestNotNull
import com.faire.common.DateTimes
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.fromJsonSafe
import com.faire.common.roundToOneDecimalPoint
import com.faire.common.toDateTime
import com.faire.common.toDateTimeZone
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.data.Address
import com.faire.proto.data.FaireMoney
import com.faire.proto.fedex.AccountNumber
import com.faire.proto.fedex.Contact
import com.faire.proto.fedex.FedExCancelPickupRequest
import com.faire.proto.fedex.FedExCreatePickupRequest
import com.faire.proto.fedex.FedExCreatePickupRequest.OriginDetail
import com.faire.proto.fedex.FedExCreatePickupRequest.OriginDetail.PickupLocation
import com.faire.proto.fedex.FedExCreatePickupResponse
import com.faire.proto.fedex.FedExErrorResponse
import com.faire.proto.fedex.FedExPickupAvailabilityRequest
import com.faire.proto.fedex.FedExPickupAvailabilityResponse
import com.faire.proto.fedex.Weight
import com.faire.proto.shipping.api.GetShipmentPickupScheduleOptionsResponse
import com.faire.proto.shipping.api.ShipmentPickupCancellationInfo
import com.faire.proto.shipping.api.ShipmentPickupCustomerInfo
import com.faire.proto.shipping.api.ShipmentPickupInfo
import com.faire.proto.shipping.api.ShipmentPickupItem
import com.faire.proto.shipping.api.ShipmentPickupLocation
import com.faire.proto.shipping.api.ShipmentPickupLocation.PickupPoint
import com.faire.proto.shipping.api.ShipmentPickupRate
import com.faire.proto.shipping.api.ShipmentPickupScheduleOption
import com.faire.proto.shipping.api.ShipmentPickupWindow
import com.faire.secret_config_vars.SecretConfigVars
import com.faire.settings.Settings
import com.faire.settings.ShipWithFaireSetting.SHIP_WITH_FAIRE_USA_PICKUPS_FEDEX_GROUND_FLAT_RATE
import com.faire.settings.ShippingShipmentSetting.FEDEX_EUROPE_ACCOUNT_NUMBERS_BY_COUNTRY
import com.faire.shipments.backend_views.MonolithReplicatedShipmentQueries
import com.faire.shipments.pickups.PickupStreetLinesNormalizer
import com.faire.shipments.pickups.PickupsApiClient
import com.faire.vendor.fedex.FedExPickupsApiClient.Companion.PackageLocation
import com.faire.vendor.fedex.api.FedExServiceAccount
import com.faire.vendor.fedex.api.FedExServiceApi
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import org.joda.time.DateTimeConstants
import org.joda.time.DateTimeZone
import org.joda.time.LocalDate
import retrofit2.Response
import java.time.Duration
import com.faire.proto.fedex.Address as FedExAddress

private val NON_NUMERIC_REGEX = "[^0-9]+".toRegex()
private const val IMPERIAL = "imperial"

private val logger = Logger.getLogger(ProductArea.SHIPPING)

@Singleton
internal class FedExPickupsApiClient @Inject constructor(
    private val serviceApis: Map<FedExServiceAccount, @JvmSuppressWildcards FedExServiceApi>,
    private val secretConfigVars: SecretConfigVars,
    private val gson: Gson,
    private val settings: Settings,
    private val transactor: Transactor,
    private val clock: Clock,
) : PickupsApiClient {
    override fun getPickupRate(
        pickupLocation: ShipmentPickupLocation,
        pickupWindow: ShipmentPickupWindow?,
        pickupCarrierService: String?,
        brandToken: Token<BRAND>?,
    ): ShipmentPickupRate {
        val pickupCost = if (
            brandToken != null
            && pickupLocation.pickupAddress?.country == Country.USA.iso3166alpha3.name
            && pickupCarrierService.isGroundService()
        ) {
            settings.get(brandToken, SHIP_WITH_FAIRE_USA_PICKUPS_FEDEX_GROUND_FLAT_RATE)
        } else {
            moneyOf(0L, CurrencyUnit.USD)
        }
        return ShipmentPickupRate(pickupCost)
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
        val pickupAddress = requireRequestNotNull(pickupLocation.pickupAddress) { "pickup address cannot be null" }
        val pickupCountry = requireRequestNotNull(Country.fromIsoCode(pickupAddress.country)) {
            "pickup country cannot be null"
        }
        val serviceAccount = FedExServiceAccount.getServiceAccountFromCountry(pickupCountry)
        val fedExServiceApi = requireNotNull(serviceApis[serviceAccount]) {
            "FedEx service not found for country: ${pickupCountry.iso3166alpha3.name}"
        }

        val carrierService = getCarrierService(shipmentTokens)
        val carrierCode = getCarrierCode(carrierService)
        val pickupRequest = createPickupRequest(
            pickupAddress = pickupAddress,
            pickupCountry = pickupCountry,
            pickupCustomerInfo = pickupCustomerInfo,
            pickupItems = pickupItems,
            pickupPoint = pickupLocation.pickupPoint,
            pickupWindow = pickupWindow,
            carrierCode = carrierCode,
            serviceAccount = serviceAccount,
            accountNumber = getAccountNumber(serviceAccount, pickupCountry),
        )

        val response = fedExServiceApi
            .createPickup(pickupRequest)
            .execute()

        val vendorPickupId = PickupIdData.fromOutput(response.body()?.output)
            ?: throw createException(response)

        return ShipmentPickupInfo(
            vendorPickupId = vendorPickupId.toVendorPickupId(),
            pickupCost = getPickupRate(
                pickupLocation = pickupLocation,
                pickupWindow = pickupWindow,
                pickupCarrierService = carrierService,
                brandToken = brandToken,
            ).pickupCost,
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
        val serviceAccount = FedExServiceAccount.getServiceAccountFromCountry(pickupCountry)
        val fedExServiceApi = requireNotNull(serviceApis[serviceAccount]) {
            "FedEx service not found for country: ${pickupCountry.iso3166alpha3.name}"
        }
        val accountNumber = getAccountNumber(serviceAccount, pickupCountry)
        val pickupIdData = PickupIdData.fromId(vendorPickupId)
        val scheduledDate = earliestPickupAt.withZone(timeZone)

        val request = FedExCancelPickupRequest(
            associatedAccountNumber = AccountNumber(
                value_ = accountNumber,
            ),
            pickupConfirmationCode = pickupIdData.pickupConfirmationCode,
            location = pickupIdData.location,
            scheduledDate = scheduledDate.toString("YYYY-MM-dd"),
        )

        val response = fedExServiceApi
            .cancelPickup(request)
            .execute()

        response.body()?.output?.pickupConfirmationCode
            ?: throw createException(response)

        return ShipmentPickupCancellationInfo(success = true)
    }

    override fun getPickupScheduleOptions(
        pickupAddress: Address,
        pickupCarrierService: String?,
        destinationCountryCode: String?,
        dispatchDates: List<String>,
    ): GetShipmentPickupScheduleOptionsResponse {
        val pickupCountry = Country.fromIsoCode(pickupAddress.country)
        val serviceAccount = pickupCountry?.let { FedExServiceAccount.findServiceAccountFromCountry(it) }
        val fedExServiceApi = serviceAccount?.let { serviceApis[it] }
        if (pickupCountry == null || fedExServiceApi == null) {
            return GetShipmentPickupScheduleOptionsResponse(isSupported = false)
        }

        val timeZone = DateTimes.timeZoneIdFrom(null, pickupAddress.stateOrProvince, pickupCountry)
            ?.let { DateTimeZone.forID(it) }
            ?: return GetShipmentPickupScheduleOptionsResponse(isSupported = false)
        val accountNumber = runCatching { getAccountNumber(serviceAccount, pickupCountry) }.getOrNull()
            ?: return GetShipmentPickupScheduleOptionsResponse(isSupported = false)
        val carrierCode = if (pickupCarrierService.isGroundService()) CarrierCode.FDXG else CarrierCode.FDXE
        val countryRelationships = countryRelationships(pickupCountry, listOf(destinationCountryCode))
        val datesToCheck = dispatchDates.ifEmpty {
            defaultDispatchDates(carrierCode, clock.currentDateTime().withZone(timeZone).toLocalDate())
        }

        val options = datesToCheck.flatMap { dispatchDate ->
            val request = createAvailabilityRequest(
                serviceAccount = serviceAccount,
                pickupAddress = pickupAddress,
                pickupCountry = pickupCountry,
                accountNumber = accountNumber,
                carrierCode = carrierCode,
                countryRelationships = countryRelationships,
                dispatchDate = dispatchDate,
            )
            val response = fedExServiceApi.checkPickupAvailability(request).execute()
            val scheduleOptions = response.body()?.output?.options
            if (scheduleOptions == null) {
                logger.warn("No FedEx pickup availability for $dispatchDate: ${errorMessage(response)}")
                return@flatMap listOf()
            }
            scheduleOptions
                .filter { it.available != false && (it.carrier == null || it.carrier == carrierCode.name) }
                .map { it.toAvailabilityOption(dispatchDate) }
        }.distinctBy { it.pickupDate }

        return GetShipmentPickupScheduleOptionsResponse(
            isSupported = options.isNotEmpty(),
            pickupTimezone = timeZone.id,
            options = options,
        )
    }

    private fun createAvailabilityRequest(
        serviceAccount: FedExServiceAccount,
        pickupAddress: Address,
        pickupCountry: Country,
        accountNumber: String,
        carrierCode: CarrierCode,
        countryRelationships: CountryRelationships,
        dispatchDate: String,
    ): FedExPickupAvailabilityRequest {
        return FedExPickupAvailabilityRequest(
            pickupAddress = FedExAddress(
                streetLines = PickupStreetLinesNormalizer.normalize(
                    street1 = pickupAddress.address1,
                    street2 = pickupAddress.address2,
                ),
                city = pickupAddress.city,
                stateOrProvinceCode = stateOrProvinceCode(serviceAccount, pickupAddress),
                postalCode = pickupAddress.postalCode,
                countryCode = pickupCountry.iso3166alpha2.name,
            ),
            pickupRequestType = listOf(PICKUP_DATE_TYPE),
            dispatchDate = dispatchDate,
            carriers = listOf(carrierCode.name),
            countryRelationship = countryRelationships.name,
            associatedAccountNumber = accountNumber,
        )
    }

    private fun defaultDispatchDates(carrierCode: CarrierCode, today: LocalDate): List<String> {
        val numberOfBusinessDays = if (carrierCode == CarrierCode.FDXG) GROUND_AVAILABILITY_DAYS else EXPRESS_AVAILABILITY_DAYS
        val firstDay = if (carrierCode == CarrierCode.FDXG) today.plusDays(1) else today
        return generateSequence(firstDay) { it.plusDays(1) }
            .filter { it.dayOfWeek < DateTimeConstants.SATURDAY }
            .take(numberOfBusinessDays)
            .map { it.toString() }
            .toList()
    }

    private fun errorMessage(response: Response<FedExPickupAvailabilityResponse>): String {
        return response.errorBody()?.string()
            ?.let { gson.fromJsonSafe<FedExErrorResponse>(it) }
            ?.errors?.firstOrNull()
            ?.message ?: "no options returned"
    }

    private fun FedExPickupAvailabilityResponse.PickupScheduleOption.toAvailabilityOption(
        dispatchDate: String,
    ): ShipmentPickupScheduleOption {
        return ShipmentPickupScheduleOption(
            pickupDate = pickupDate ?: dispatchDate,
            earliestReadyTime = defaultReadyTime?.toHoursAndMinutes(),
            cutoffTime = cutOffTime?.toHoursAndMinutes(),
            accessTimeMinutes = accessTime?.let {
                Duration.ofHours((it.hours ?: 0).toLong()).plusMinutes((it.minutes ?: 0).toLong()).toMinutes().toInt()
            },
        )
    }

    private fun String.toHoursAndMinutes(): String = take(HOURS_AND_MINUTES_LENGTH)

    private fun stateOrProvinceCode(serviceAccount: FedExServiceAccount, pickupAddress: Address): String? {
        return if (serviceAccount.accountNumberPerCountry) {
            EUROPE_STATE_OR_PROVINCE_CODE
        } else {
            pickupAddress.stateOrProvince?.abbreviation ?: pickupAddress.state
        }
    }

    private fun getAccountNumber(serviceAccount: FedExServiceAccount, pickupCountry: Country): String {
        if (serviceAccount.accountNumberPerCountry) {
            val countryCode = pickupCountry.iso3166alpha3.name
            return requireNotNull(settings.get(FEDEX_EUROPE_ACCOUNT_NUMBERS_BY_COUNTRY)[countryCode]) {
                "FedEx account number not configured for country: $countryCode"
            }
        }
        val fallbackAccountNumber = serviceAccount.fallbackAccountNumber
        val accountNumberKey = requireNotNull(serviceAccount.accountNumber) {
            "FedEx account number secret not configured for ${serviceAccount.name}"
        }
        val accountNumber = if (fallbackAccountNumber != null) {
            secretConfigVars.getSecretWithFallback(accountNumberKey, fallbackAccountNumber)
        } else {
            secretConfigVars.getSecretOrThrow(accountNumberKey)
        }
        return accountNumber.unsafelyDecode()
    }

    private fun getCarrierService(shipmentTokens: List<Token<TokenType.SHIPMENT>>): String {
        return transactor.callReplicaReadOnly { session ->
            MonolithReplicatedShipmentQueries
                .findByTokens(session, shipmentTokens)
                .firstOrNull()
                ?.service
        } ?: throw badRequest(
            message = "Brand order shipment without carrier service",
            entityToken = shipmentTokens.firstOrNull(),
        )
    }

    private fun getCarrierCode(carrierService: String): CarrierCode {
        return if (carrierService.isGroundService()) {
            CarrierCode.FDXG
        } else {
            CarrierCode.FDXE
        }
    }

    private fun <T> createException(response: Response<T>): BadRequestException {
        val errorMessage = response.errorBody()?.string()
            ?.let { gson.fromJsonSafe<FedExErrorResponse>(it) }
            ?.errors?.firstOrNull()
            ?.message ?: "An exception occurred"
        logger.warn("Error occurred on FedEx API: $errorMessage")
        return badRequest(errorMessage)
    }

    private fun createPickupRequest(
        pickupAddress: Address,
        pickupCountry: Country,
        pickupCustomerInfo: ShipmentPickupCustomerInfo,
        pickupItems: List<ShipmentPickupItem>,
        pickupPoint: PickupPoint?,
        pickupWindow: ShipmentPickupWindow?,
        carrierCode: CarrierCode,
        serviceAccount: FedExServiceAccount,
        accountNumber: String,
    ): FedExCreatePickupRequest {
        val requiredPickupWindow = requireRequestNotNull(pickupWindow) {
            "Pickup window must be valid to create a pickup"
        }
        val timeZone = requireRequestNotNull(requiredPickupWindow.timezone) { "Timezone cannot be null" }.toDateTimeZone()
        val earliestLocalPickupAt = requireRequestNotNull(requiredPickupWindow.earliestPickupAtTime) {
            "Pickup window must be valid to create a pickup"
        }.toDateTime().withZone(timeZone)
        val latestLocalPickupAt = requireRequestNotNull(requiredPickupWindow.latestPickupAtTime) {
            "Pickup window must be valid to create a pickup"
        }.toDateTime().withZone(timeZone)
        val readyDateTimestamp = with(earliestLocalPickupAt) {
            toString("YYYY-MM-dd") + "T" + toString("HH:mm:ss")
        }
        val customerCloseTime = latestLocalPickupAt.toString("HH:mm:ss")

        val contact = Contact(
            companyName = pickupCustomerInfo.companyName,
            personName = pickupCustomerInfo.contactName,
            phoneNumber = pickupCustomerInfo.phone?.number?.replace(NON_NUMERIC_REGEX, ""),
            phoneExtension = pickupCustomerInfo.phone?.extension,
        )
        val address = FedExAddress(
            streetLines = PickupStreetLinesNormalizer.normalize(
                street1 = pickupAddress.address1,
                street2 = pickupAddress.address2,
            ),
            city = pickupAddress.city,
            stateOrProvinceCode = stateOrProvinceCode(serviceAccount, pickupAddress),
            postalCode = pickupAddress.postalCode,
            countryCode = pickupCountry.iso3166alpha2.name,
        )

        val isImperial = pickupItems.first().unitOfMeasurement == IMPERIAL

        val totalWeight = Weight(
            units = if (isImperial) { WeightUnit.LB.name } else { WeightUnit.KG.name },
            value_ = pickupItems.sumOf { it.weight?.toDouble()?.roundToOneDecimalPoint() ?: 1.0 },
        )

        return FedExCreatePickupRequest(
            associatedAccountNumber = AccountNumber(
                value_ = accountNumber,
            ),
            originDetail = OriginDetail(
                pickupLocation = PickupLocation(
                    contact = contact,
                    address = address,
                ),
                readyDateTimestamp = readyDateTimestamp,
                customerCloseTime = customerCloseTime,
                pickupDateType = PICKUP_DATE_TYPE,
                packageLocation = pickupPoint.toFedExPackageLocation().name,
            ),
            totalWeight = totalWeight,
            packageCount = pickupItems.size,
            carrierCode = carrierCode.name,
            pickupType = PICKUP_TYPE,
            countryRelationships = if (serviceAccount.accountNumberPerCountry) {
                countryRelationships(pickupCountry, pickupItems.map { it.destinationCountryCode }).name
            } else {
                null
            },
        )
    }

    private fun countryRelationships(
        pickupCountry: Country,
        destinationCountryCodes: List<String?>,
    ): CountryRelationships {
        val isInternational = destinationCountryCodes.any {
            it != null && it != pickupCountry.iso3166alpha2.name
        }
        return if (isInternational) CountryRelationships.INTERNATIONAL else CountryRelationships.DOMESTIC
    }

    /**
     * PickupIdData handles FedEx Express ids which have two id fields.
     * For FedEx Ground, [location] is null.
     */
    private data class PickupIdData(
        val pickupConfirmationCode: String,
        val location: String?,
    ) {

        fun toVendorPickupId(): String {
            return pickupConfirmationCode + (location?.let { "$SEPARATOR$it" } ?: "")
        }

        companion object {
            const val SEPARATOR = "|"

            fun fromId(id: String): PickupIdData {
                val ids = id.split(SEPARATOR)
                return PickupIdData(
                    pickupConfirmationCode = ids.first(),
                    location = ids.getOrNull(1),
                )
            }

            fun fromOutput(output: FedExCreatePickupResponse.CreatePickupOutput?): PickupIdData? {
                val pickupConfirmationCode = output?.pickupConfirmationCode ?: return null

                return PickupIdData(
                    pickupConfirmationCode = pickupConfirmationCode,
                    location = output.location,
                )
            }
        }
    }

    companion object {
        const val PICKUP_DATE_TYPE = "FUTURE_DAY"
        const val PICKUP_TYPE = "ON_CALL"
        const val EUROPE_STATE_OR_PROVINCE_CODE = ""
        private const val GROUND_AVAILABILITY_DAYS = 10
        private const val EXPRESS_AVAILABILITY_DAYS = 2
        private const val HOURS_AND_MINUTES_LENGTH = 5
        enum class CountryRelationships {
            DOMESTIC,
            INTERNATIONAL,
        }
        enum class CarrierCode {
            FDXE, // Express
            FDXG, // Ground
        }
        enum class WeightUnit {
            LB,
            KG,
        }
        enum class PackageLocation {
            FRONT,
            NONE,
            REAR,
            SIDE,
        }
    }
}

private fun PickupPoint?.toFedExPackageLocation(): PackageLocation {
    return when (this) {
        PickupPoint.BACK_DOOR -> PackageLocation.REAR
        PickupPoint.FRONT_DOOR -> PackageLocation.FRONT
        PickupPoint.SIDE_DOOR -> PackageLocation.SIDE
        PickupPoint.PICKUP_POINT_UNKNOWN,
        PickupPoint.SHIPPING,
        PickupPoint.RECEIVING,
        PickupPoint.RECEPTION,
        PickupPoint.OFFICE,
        PickupPoint.MAIL_ROOM,
        PickupPoint.GARAGE,
        PickupPoint.UPSTAIRS,
        PickupPoint.DOWNSTAIRS,
        PickupPoint.GUARD_ROOM,
        PickupPoint.THIRD_PARTY,
        PickupPoint.WAREHOUSE,
        null,
        -> PackageLocation.NONE
    }
}
