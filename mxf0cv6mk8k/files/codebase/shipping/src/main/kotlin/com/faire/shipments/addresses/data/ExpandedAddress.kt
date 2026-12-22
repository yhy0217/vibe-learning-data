package com.faire.shipments.addresses.data

import com.faire.address.Country
import com.faire.api.requireRequestNotNull
import com.faire.proto.data.Address
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.shipments.cost_prediction.BrandContactInfo
import com.faire.shipments.cost_prediction.RetailerContactInfo

data class ExpandedAddress(
    val address: Address,
    val company: String,
    val email: String?,
    val phoneNumber: String?,
    val ownerName: String? = null,
    val vat: String? = null,
    val eori: String? = null,
    val gst: String? = null,
) {
    init {
        requireRequestNotNull(address.country) { "Invalid address" }
    }

    val country: Country = Country.fromIsoCode(address.country)!!
    val countryCode: ISO3166Alpha3
        get() = country.iso3166alpha3
    val displayEORI: String?
        get() = eori?.let { "EORI: $eori" }
    val displayVAT: String?
        get() = vat?.let { "VAT: $vat" }
}

fun BrandContactInfo.toExpandedAddress(address: Address): ExpandedAddress = ExpandedAddress(
    address = address,
    company = company.orEmpty(),
    email = email,
    phoneNumber = phoneNumber,
    ownerName = ownerName,
    vat = vat,
    eori = eori,
    gst = gst,
)

fun RetailerContactInfo.toExpandedAddress(address: Address): ExpandedAddress = ExpandedAddress(
    address = address,
    company = company.orEmpty(),
    email = email,
    phoneNumber = phoneNumber,
    vat = vat,
    eori = eori,
    gst = gst,
)
