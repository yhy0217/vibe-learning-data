package com.faire.shipments.service

import com.faire.address.Country
import com.faire.address.StateOrProvinceData
import com.faire.common.stripAccents
import com.faire.common.stripToAlphaNumeric
import com.faire.core.email.EmailAddress
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.protos.isCanaryIslands
import com.faire.core.protos.isPuertoRico
import com.faire.core.protos.toAlpha2
import com.faire.core.protos.toUnit
import com.faire.proto.data.Address
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ShippingApiVendor
import com.faire.proto.easypost.EasyPostAddress
import com.faire.proto.easypost.EasyPostCarrierAccount
import com.faire.proto.easypost.EasyPostCreateOrderRequest
import com.faire.proto.easypost.EasyPostCustomsItem
import com.faire.proto.easypost.EasyPostOrder
import com.faire.proto.easypost.EasyPostParcel
import com.faire.proto.easypost.EasyPostRate
import com.faire.proto.easypost.EasyPostShipment
import com.faire.proto.easypost.EasyPostTaxIdentifier
import com.faire.proto.easypost.EasyPostTaxIdentifier.TaxIdType.EORI
import com.faire.proto.easypost.EasyPostTaxIdentifier.TaxIdType.GST
import com.faire.proto.easypost.EasyPostTaxIdentifier.TaxIdType.IOSS
import com.faire.proto.easypost.EasyPostTaxIdentifier.TaxIdType.PAN
import com.faire.proto.easypost.EasyPostTaxIdentifier.TaxIdType.TAX_ID_TYPE_UNKNOWN
import com.faire.proto.easypost.EasyPostTaxIdentifier.TaxIdType.TIN
import com.faire.proto.easypost.EasyPostTaxIdentifier.TaxIdType.VAT
import com.faire.proto.measurements.Dimension
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Measurements
import com.faire.proto.measurements.Weight
import com.faire.proto.shipping.CarrierMessage
import com.faire.proto.shipping.Parcel
import com.faire.proto.shipping.ShipWithFaireCarrierAccount
import com.faire.proto.shipping.api.ShippingLabelPreferences.ShippingLabelSize
import com.faire.settings.Settings
import com.faire.settings.ShipWithFaireSetting
import com.faire.shipments.addresses.data.ExpandedAddress
import com.faire.shipments.shipping_rates.data.CustomsItemData
import com.faire.shipments.shipping_rates.data.ShippableParcel
import com.faire.shipments.shipping_rates.data.ShippingRateResultData
import com.faire.shipments.shipping_rates.data.ShippingRateResultData.ShippingRateData
import kotlin.streams.toList

private val logger = Logger.getLogger(ProductArea.SHIPPING)

private const val CANARY_ISLANDS_COUNTRY_CODE = "IC"

fun ExpandedAddress.getTaxIdentifiers(
    entity: EasyPostTaxIdentifier.Entity,
    enabledTaxIdTypes: List<EasyPostTaxIdentifier.TaxIdType>,
): List<EasyPostTaxIdentifier> {
    val countryAlpha2 = countryCode.toAlpha2().name
    return enabledTaxIdTypes.mapNotNull { enabledTaxIdType ->
        when (enabledTaxIdType) {
            EORI -> createEasyPostTaxIdentifier(eori, EORI, entity, countryAlpha2)
            VAT -> createEasyPostTaxIdentifier(vat, VAT, entity, countryAlpha2)
            GST -> createEasyPostTaxIdentifier(gst, GST, entity, countryAlpha2)
            TAX_ID_TYPE_UNKNOWN, IOSS, PAN, TIN -> null
        }
    }
}

private fun ExpandedAddress.getFederalTaxId(
    settings: Settings,
    countryCode: String?,
): String? {
    val country = Country.fromIsoCode(countryCode)
    if (country == null) {
        logger.warn("Couldn't resolve country from code: $countryCode (addressToken: ${address.token})")
        return null
    }
    val enabledTaxIdTypes = settings.get(country, ShipWithFaireSetting.ENABLED_EASYPOST_TAX_ID_TYPES_221110)
    return enabledTaxIdTypes.firstNotNullOfOrNull { taxIdType ->
        when (taxIdType) {
            EORI -> eori
            VAT -> EasyPostTaxIdNormalizer.normalizeSwissVat(vat, country.iso3166alpha2.name)
            TAX_ID_TYPE_UNKNOWN, GST, IOSS, PAN, TIN -> null
        }
    }
}

fun ExpandedAddress.toEasyPostAddress(
    settings: Settings,
    isDhlExpressAvailable: Boolean,
    includeTaxId: Boolean,
    transliterationService: TransliterationService,
    retailerOwnerEmail: EmailAddress? = null,
): EasyPostAddress {
    val phoneNumber = address.phoneNumber ?: this.phoneNumber
    val federalTaxId = if (includeTaxId) {
        getFederalTaxId(settings, address.country)
    } else {
        null
    }

    val rawName = if (isDhlExpressAvailable) {
        EasyPostDhlAddressSanitizer.sanitizeLine(address.name)
    } else {
        address.name
    }
    val rawCompany = if (isDhlExpressAvailable) {
        EasyPostDhlAddressSanitizer.sanitizeLine(company)
    } else {
        company
    }
    val rawState = address.state ?: address.stateOrProvince?.let { StateOrProvinceData.fromProto(it).abbreviation }
    // DHL requires addresses for the Canary Islands to use the "IC" country code, more context at
    // https://github.com/Faire/backend/pull/72219.
    val rawCountry = if (isDhlExpressAvailable && address.isCanaryIslands()) {
        CANARY_ISLANDS_COUNTRY_CODE
    } else {
        Country.fromIsoCode(address.country)!!.iso3166alpha2.name
    }

    // Fedex labels do not support non-ASCII chars
    return EasyPostAddress(
        name = rawName?.let { transliterationService.maybeTransliterateIntoAscii(it) },
        street1 = address.address1?.let { transliterationService.maybeTransliterateIntoAscii(it) },
        street2 = address.address2?.let { transliterationService.maybeTransliterateIntoAscii(it) },
        city = address.city?.let { transliterationService.maybeTransliterateIntoAscii(it) },
        state = rawState?.let { transliterationService.maybeTransliterateIntoAscii(it) },
        zip = address.postalCode?.let { transliterationService.maybeTransliterateIntoAscii(it) },
        country = transliterationService.maybeTransliterateIntoAscii(rawCountry),
        company = rawCompany?.let { transliterationService.maybeTransliterateIntoAscii(it) },
        phone = if (address.isPuertoRico()) {
            // EasyPost has a bug which does not allow USPS shipping rates to be purchased for shipments from Puerto Rico
            // unless the phone number is exactly 10 digits and has no formatting characters.
            // So for now, we need to strip the phone number from say "+1 123-456-7890" to "1234567890".
            phoneNumber?.filter { it.isDigit() }?.takeLast(10)
        } else {
            phoneNumber
        },
        residential = address.uspsType == Address.UspsType.RESIDENTIAL,
        email = retailerOwnerEmail?.emailAddress ?: email,
        federal_tax_id = federalTaxId,
    )
}

private fun EasyPostShipment.getSelectedRate(
    multiParcelRate: EasyPostRate,
): ShippingRateData {
    val easyPostRate = selected_rate ?: multiParcelRate

    val cost = if (selected_rate != null) {
        moneyOf(easyPostRate.rate!!, easyPostRate.currency!!)
    } else {
        moneyOf(0L, easyPostRate.currency!!)
    }
    val uninflatedCost = if (selected_rate != null) {
        moneyOf(easyPostRate.uninflated_rate ?: easyPostRate.rate!!, easyPostRate.currency!!)
    } else {
        moneyOf(0L, easyPostRate.currency!!)
    }
    val listCost = if (selected_rate != null) {
        getMoney(easyPostRate.list_rate, easyPostRate.list_currency)
    } else {
        getMoney("0", easyPostRate.list_currency)
    }
    val retailCost = if (selected_rate != null) {
        getMoney(easyPostRate.retail_rate, easyPostRate.retail_currency)
    } else {
        getMoney("0", easyPostRate.retail_currency)
    }

    return ShippingRateData(
        faireNonAdjustedCost = cost,
        listCost = listCost,
        retailCost = retailCost,
        faireNonAdjustedUnInflatedCost = uninflatedCost,
        apiVendor = ShippingApiVendor.EASYPOST,
        apiVendorOrderId = this.order_id,
        apiVendorParcelId = this.id,
        apiVendorRateId = easyPostRate.id,
        serviceName = easyPostRate.service!!,
        carrierName = easyPostRate.carrier!!,
        carrierAccountId = easyPostRate.carrier_account_id!!,
        shippingDuration = null,
        deliveryDays = easyPostRate.delivery_days,
    )
}

private fun getMoney(rate: String?, currency: String?): FaireMoney? {
    if (rate == null || currency == null) {
        return null
    }
    return moneyOf(rate, currency)
}

fun EasyPostShipment.getShippingRates(): List<ShippingRateData> {
    return rates.asSequence()
        .filter { rate ->
            if (rate.rate == null) {
                logger.warn("${rate.id} does not contain field rate.")
            }
            rate.rate != null
        }
        .map { easyPostRate ->
            ShippingRateData(
                faireNonAdjustedCost = moneyOf(easyPostRate.rate!!, easyPostRate.currency!!),
                faireNonAdjustedUnInflatedCost = moneyOf(
                    amount = easyPostRate.uninflated_rate ?: easyPostRate.rate!!,
                    currencyCode = easyPostRate.currency!!,
                ),
                listCost = getMoney(easyPostRate.list_rate, easyPostRate.list_currency),
                retailCost = getMoney(easyPostRate.retail_rate, easyPostRate.retail_currency),
                apiVendor = ShippingApiVendor.EASYPOST,
                apiVendorOrderId = this.order_id,
                apiVendorParcelId = this.id,
                apiVendorRateId = easyPostRate.id,
                serviceName = easyPostRate.service!!,
                carrierName = easyPostRate.carrier!!,
                carrierAccountId = easyPostRate.carrier_account_id!!,
                shippingDuration = null,
                deliveryDays = easyPostRate.delivery_days,
            )
        }.toList()
}

fun EasyPostOrder.getCarrierMessages(): List<CarrierMessage> {
    return messages.map {
        CarrierMessage(carrierName = it.carrier, message = it.message, type = it.type)
    }
}

fun EasyPostOrder.getShippingRateMap(): List<Pair<Parcel, List<ShippingRateData>>> {
    return shipments.map { it.parcel!!.toParcel() to it.getShippingRates() }
}

fun EasyPostOrder.toShippingRateResult(): ShippingRateResultData {
    return ShippingRateResultData(
        carrierMessages = getCarrierMessages(),
        shippingRatesData = getShippingRateMap(),
    )
}

fun ShipWithFaireCarrierAccount.toEasyPostCarrierAccount(): EasyPostCarrierAccount {
    require(vendor == ShippingApiVendor.EASYPOST)
    return EasyPostCarrierAccount(id = vendorCarrierAccountId)
}

fun Parcel.toEasyPostParcel(): EasyPostParcel {
    val easyPostParcel = if (predefinedPackageId.isNullOrEmpty()) {
        val dimensionInInches = dimension!!.toUnit(DistanceUnit.INCHES)
        EasyPostParcel(
            height = dimensionInInches.height!!.toFloat(),
            length = dimensionInInches.length!!.toFloat(),
            width = dimensionInInches.width!!.toFloat(),
        )
    } else {
        EasyPostParcel(predefined_package = predefinedPackageId)
    }
    return easyPostParcel.copy(weight = weight!!.toUnit(MassUnit.OUNCES).weightValue!!.toFloat())
}

/**
 * EasyPostParcel mass units are in Ounces and distance units are in Inches
 * Docs: https://docs.easypost.com/docs/parcels
 */
fun EasyPostParcel.getMeasurements(): Measurements {
    return Measurements(
        weight = weight?.toDouble(),
        massUnit = MassUnit.OUNCES,
        height = height?.toDouble(),
        length = length?.toDouble(),
        width = width?.toDouble(),
        distanceUnit = DistanceUnit.INCHES,
    )
}

fun EasyPostShipment.toShippableParcel(multiParcel: EasyPostShipment): ShippableParcel {
    val signatureCostCents = selected_rate?.require_signature_cost_cents ?: 0L
    return ShippableParcel(
        selectedRate = getSelectedRate(multiParcel.selected_rate!!),
        parcel = parcel!!.toParcel(),
        trackingCode = tracking_code ?: multiParcel.tracking_code!!,
        shippingLabelUrl = this.postage_label?.label_url ?: multiParcel.postage_label!!.label_url!!,
        commercialInvoiceUrl = this.forms.firstOrNull { form -> form.form_type == "commercial_invoice" }?.form_url,
        signatureCost = moneyOf(signatureCostCents, selected_rate?.currency ?: multiParcel.selected_rate!!.currency!!),
        reference = reference ?: "",
        easyPostShipment = this,
    )
}

fun EasyPostParcel.toParcel(): Parcel {
    val parcel = Parcel(weight = Weight(weightValue = weight!!.toDouble(), weightUnit = MassUnit.OUNCES))
    return if (predefined_package.isNullOrEmpty()) {
        parcel.copy(
            dimension = Dimension(
                height = height!!.toDouble(),
                width = width!!.toDouble(),
                length = length!!.toDouble(),
                unit = DistanceUnit.INCHES,
            ),
        )
    } else {
        parcel.copy(predefinedPackageId = predefined_package)
    }
}

fun CustomsItemData.toEasyPostCustomsItem(): EasyPostCustomsItem {
    return EasyPostCustomsItem(
        code = itemIdentifier,
        description = description,
        // TODO(jack): Change to toAlpha2()
        origin_country = Country.fromIsoCode(originCountry)!!.iso3166alpha2.name,
        weight = getEasyPostWeightValue(weight),
        quantity = quantity.toFloat(),
        hs_tariff_number = hsTariffNumber,
        // EasyPost requires this value to be in USD and in dollars (not cents)
        value_ = value.amountCents!! / 100f,
        currency = value.currency,
    )
}

fun ShippingLabelSize.toEasyPostShippingLabelSize(): String? {
    return when (this) {
        ShippingLabelSize.SHIPPING_LABEL_SIZE_4X6 -> "4x6"
        ShippingLabelSize.SHIPPING_LABEL_SIZE_8X11 -> "8.5x11"
        ShippingLabelSize.SHIPPING_LABEL_SIZE_UNKNOWN -> null
    }
}

/**
 * Redacts PII from EasyPostOrder for logging purposes.
 * Only keeps address IDs and country information, removing all other PII fields.
 */
fun EasyPostOrder.redactForLogging(): EasyPostOrder {
    return this.copy(
        fromAddress = fromAddress?.redactForLogging(),
        toAddress = toAddress?.redactForLogging(),
        buyerAddress = buyerAddress?.redactForLogging(),
        returnAddress = returnAddress?.redactForLogging(),
        shipments = shipments.map { shipment ->
            shipment.copy(
                from_address = shipment.from_address?.redactForLogging(),
                to_address = shipment.to_address?.redactForLogging(),
            )
        },
    )
}

/**
 * Redacts PII from EasyPostCreateOrderRequest for logging purposes.
 * Only keeps address IDs and country information, removing all other PII fields.
 */
fun EasyPostCreateOrderRequest.redactForLogging(): EasyPostCreateOrderRequest {
    return this.copy(
        order = order?.redactForLogging(),
    )
}

private fun createEasyPostTaxIdentifier(
    taxId: String?,
    taxIdType: EasyPostTaxIdentifier.TaxIdType,
    entity: EasyPostTaxIdentifier.Entity,
    countryAlpha2: String,
): EasyPostTaxIdentifier? {
    val normalizedTaxId = EasyPostTaxIdNormalizer.normalizeForEasyPostTaxIdentifier(taxId)?.let {
        if (taxIdType == VAT) EasyPostTaxIdNormalizer.normalizeSwissVat(it, countryAlpha2) else it
    }
    return if (normalizedTaxId == null) {
        null
    } else {
        EasyPostTaxIdentifier(entity, normalizedTaxId, taxIdType, countryAlpha2)
    }
}

private fun getEasyPostWeightValue(weight: Weight): Float {
    // Need to add this logic because EasyPost made a change where weight value cannot be 0
    val actualWeight = weight
        .copy(weightUnit = weight.weightUnit ?: MassUnit.POUNDS, weightValue = weight.weightValue ?: 0.0)
        .toUnit(MassUnit.OUNCES)
        .weightValue!!
        .toFloat()

    return if (actualWeight == 0f) {
        logger.info("Product weight value is 0, returning 1.0f")
        1.0f
    } else {
        logger.info("Product weight value is $actualWeight")
        actualWeight
    }
}

/**
 * Redacts PII from EasyPostAddress for logging purposes, keeping only the address ID and country.
 */
private fun EasyPostAddress.redactForLogging(): EasyPostAddress? {
    return EasyPostAddress(
        id = this.id,
        country = this.country,
    )
}

private const val INVALID_CHARACTER_CODE_POINT = '￾'.toInt()

fun String.sanitizeSpecialCharacters(): String {
    return stripSupplementaryPlaneCharacters(
        input = stripAccents(),
        replaceInvalidCharacters = false,
    )
}

fun String.sanitizeSpecialCharactersAndNonAlphanumeric(): String {
    return sanitizeSpecialCharacters().stripToAlphaNumeric()
}

fun stripSupplementaryPlaneCharacters(
    input: String,
    replaceInvalidCharacters: Boolean = true,
): String {
    // EasyPost doesn't support characters from the supplementary plane.
    // This is probably because they're using UTF-8 and limiting to 3 bytes, but it doesn't really matter why.
    //
    // Removing these gets sort of fun, because Kotlin represents characters in the supplementary plane as two
    // Chars in a string. Regexes etc. work in surprising ways on them. It's way simpler to work on
    // a list of unicode code points as integers.
    // This comes with a bit of unboxing etc. but the total # of customs items on these calls
    // is low enough that I'm not too worried about the performance
    return String(
        input.codePoints().toList().mapNotNull { cp ->
            if (Character.isSupplementaryCodePoint(cp)) {
                if (replaceInvalidCharacters) {
                    INVALID_CHARACTER_CODE_POINT
                } else {
                    null
                }
            } else {
                cp
            }
        }.flatMap { cp ->
            // A single unicode code point sometimes needs two utf-16 `char` objects to express it
            // Those cases are all in the supplementary plane and will never get here, but the code should handle them
            // anyway
            Character.toChars(cp).asIterable()
        }.toCharArray(),
    )
}
