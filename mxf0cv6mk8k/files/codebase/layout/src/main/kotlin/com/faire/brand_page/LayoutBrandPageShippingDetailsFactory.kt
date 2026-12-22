package com.faire.brand_page

import com.faire.address.AddressUtils
import com.faire.address.Country
import com.faire.brand.BrandPageShippingDetailsBuilder
import com.faire.brand.ShippingDetailsDutiesStatus
import com.faire.brand.promos.PromoDisplayInfo
import com.faire.brand.seams.BrandPageShippingDetailsFactory
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.session.SessionDataProvider
import com.faire.layout.persistence.DbAddress
import com.faire.layout.shipments.LayoutImportShipmentInfoGenerator
import com.faire.layout.shipments.LayoutImportShipmentInfoGenerator.ShipmentDuties
import com.faire.layout.shipments.LayoutShipFromCountryResolver
import com.faire.layout.shipments.LayoutShipToAddressResolver
import com.faire.persistence.Transactor
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.Brand
import com.faire.proto.data.Retailer
import com.faire.proto.data.ShippingDetails
import com.faire.shipments.data.ShippingCostAddressData
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Loads the ship-from country, the header ship-to address and the duties status from the replicas and hands them to
 * [BrandPageShippingDetailsBuilder].
 *
 * [build] serves the brand-page header, with a delivery estimate to the viewer's ship-to address. [buildForAddress]
 * serves `/shipping-details/{address_token}`, which has no delivery estimate and no Faire Source copy, so it reads no
 * address.
 */
@Singleton
internal class LayoutBrandPageShippingDetailsFactory @Inject constructor(
    private val importShipmentInfoGenerator: LayoutImportShipmentInfoGenerator,
    private val brandPageShippingDetailsBuilder: BrandPageShippingDetailsBuilder,
    private val transactor: Transactor,
    private val shipFromCountryResolver: LayoutShipFromCountryResolver,
    private val sessionDataProvider: SessionDataProvider,
) : BrandPageShippingDetailsFactory {
    fun buildForAddress(
        brand: Brand,
        retailer: Retailer?,
        insiderBrandBenefits: Map<Token<BRAND>, ApplicableMembershipBenefits>,
        freeShippingDisplayText: PromoDisplayInfo?,
    ): ShippingDetails? {
        return buildInternal(
            brand = brand,
            retailer = retailer,
            shipsToAddress = null,
            shipsFromCountry = resolveShipsFromCountry(brand),
            insiderBrandBenefits = insiderBrandBenefits,
            freeShippingDisplayText = freeShippingDisplayText,
            isForFbfBenefits = false,
            includeDeliveryEstimate = false,
        )
    }

    override fun build(
        brand: Brand,
        retailer: Retailer?,
        insiderBrandBenefits: Map<Token<BRAND>, ApplicableMembershipBenefits>,
        freeShippingDisplayText: PromoDisplayInfo?,
        isForFbfBenefits: Boolean,
    ): ShippingDetails? {
        val shipsFromCountry = resolveShipsFromCountry(brand)
        val retailerToken = retailer?.token?.toToken<RETAILER>()
        val shipsToAddress = resolveShipsToAddress(retailer, retailerToken)
        return buildInternal(
            brand = brand,
            retailer = retailer,
            shipsToAddress = shipsToAddress,
            shipsFromCountry = shipsFromCountry,
            insiderBrandBenefits = insiderBrandBenefits,
            freeShippingDisplayText = freeShippingDisplayText,
            isForFbfBenefits = isForFbfBenefits,
            includeDeliveryEstimate = true,
        )
    }

    private fun buildInternal(
        brand: Brand,
        retailer: Retailer?,
        shipsToAddress: ShippingCostAddressData?,
        shipsFromCountry: Country,
        insiderBrandBenefits: Map<Token<BRAND>, ApplicableMembershipBenefits>,
        freeShippingDisplayText: PromoDisplayInfo?,
        isForFbfBenefits: Boolean,
        includeDeliveryEstimate: Boolean,
    ): ShippingDetails? {
        return brandPageShippingDetailsBuilder.build(
            brand = brand,
            retailer = retailer,
            shipsToAddress = shipsToAddress,
            shipsFromCountry = shipsFromCountry,
            shipmentDutiesStatus = getShipmentDutiesStatusForShipsFrom(
                brand = brand,
                retailer = retailer,
                shipsFromCountry = shipsFromCountry,
                insiderBrandBenefits = insiderBrandBenefits,
            ),
            freeShippingDisplayText = freeShippingDisplayText,
            isForFbfBenefits = isForFbfBenefits,
            includeDeliveryEstimate = includeDeliveryEstimate,
        )
    }

    override fun getShipmentDutiesStatus(
        brand: Brand,
        retailer: Retailer?,
        insiderBrandBenefits: Map<Token<BRAND>, ApplicableMembershipBenefits>,
    ): ShippingDetailsDutiesStatus {
        return getShipmentDutiesStatusForShipsFrom(
            brand = brand,
            retailer = retailer,
            shipsFromCountry = resolveShipsFromCountry(brand),
            insiderBrandBenefits = insiderBrandBenefits,
        )
    }

    private fun getShipmentDutiesStatusForShipsFrom(
        brand: Brand,
        retailer: Retailer?,
        shipsFromCountry: Country,
        insiderBrandBenefits: Map<Token<BRAND>, ApplicableMembershipBenefits>,
    ): ShippingDetailsDutiesStatus {
        return importShipmentInfoGenerator.getShipmentDutiesStatus(
            retailer = retailer,
            brand = brand,
            shipsFromCountry = shipsFromCountry,
            insiderBrandBenefits = insiderBrandBenefits,
            productToken = null,
        ).toShippingDetailsDutiesStatus()
    }

    private fun resolveShipsFromCountry(brand: Brand): Country {
        val brandToken = brand.token!!.toToken<BRAND>()
        return transactor.callReplicaReadOnly { session ->
            shipFromCountryResolver.getShipFromCountry(session, brandToken) ?: Country.USA
        }
    }

    /**
     * A logged-in user resolves their own active address and nothing else; a session without a user resolves the
     * retailer-level default. A retailer without a token falls back to [AddressUtils.bestLocation].
     */
    private fun resolveShipsToAddress(
        retailer: Retailer?,
        retailerToken: Token<RETAILER>?,
    ): ShippingCostAddressData? {
        if (retailerToken != null) {
            val userToken = sessionDataProvider.get()?.userToken
            return transactor.callReplicaReadOnly { session ->
                if (userToken != null) {
                    LayoutShipToAddressResolver.getUserActiveAddress(session, userToken)
                } else {
                    LayoutShipToAddressResolver.getDefaultShipToAddress(session, retailerToken)
                }?.toShippingCostAddressData()
            }
        }
        return AddressUtils.bestLocation(retailer)?.let { ShippingCostAddressData.fromAddress(it) }
    }
}

internal fun DbAddress.toShippingCostAddressData(): ShippingCostAddressData {
    return ShippingCostAddressData.fromAddress(toAddressProto())
}

private fun ShipmentDuties.toShippingDetailsDutiesStatus(): ShippingDetailsDutiesStatus = when (this) {
    ShipmentDuties.NO_DUTIES -> ShippingDetailsDutiesStatus.NO_DUTIES
    ShipmentDuties.DUTIES -> ShippingDetailsDutiesStatus.DUTIES
    ShipmentDuties.USA_DUTIES -> ShippingDetailsDutiesStatus.USA_DUTIES
    ShipmentDuties.INSIDER_ELIGIBLE_DUTIES -> ShippingDetailsDutiesStatus.INSIDER_ELIGIBLE_DUTIES
    ShipmentDuties.USMCA_DUTIES -> ShippingDetailsDutiesStatus.USMCA_DUTIES
}
