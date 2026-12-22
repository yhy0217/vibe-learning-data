package com.faire.shipments.producers

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.BadRequestException
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.ShippingApiVendor
import com.faire.proto.easypost.EasyPostUserType
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.iso3166.ISO3166Alpha3.USA
import com.faire.proto.shipping.ShipWithFaireCarrierAccount
import com.faire.proto.shipping.api.UpsDapTermsState
import com.faire.settings.Settings
import com.faire.shipments.CoreShipmentSetting.ENABLE_UPS_DAP_USA_TO_INTERNATIONAL_260609
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.ShipmentCarrier.UPS
import com.faire.shipments.service.ShippingRateService
import com.faire.shipments.ship_with_faire.ShipWithFaireService
import com.faire.shipments.shipping_rates.data.ShippingRateResultData
import com.faire.shipments.ups_dap.CoreShipmentSetting.ENABLE_UPS_FALLBACK_FROM_UPS_DAP_FOR_BLACKLISTED_ADDRESSES_260512
import com.faire.shipments.ups_dap.UpsDapCorridorEligibility
import com.faire.shipping.ups_dap.service.UpsDapCarrierAccountService
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.SHIPPING)

@Singleton
internal class UpsDapEasyPostOrderCreatorProducer @Inject constructor(
    private val shippingRatesService: ShippingRateService,
    private val shipWithFaireService: ShipWithFaireService,
    private val upsDapCarrierAccountService: UpsDapCarrierAccountService,
    private val settings: Settings,
) : Producer {

    @Produces
    fun produces(input: CarrierRatesGraph.Input): ShippingRateResultData {
        if (!input.enableUpsDap || input.dutiesTaxesAndFeesBilledToFaire) return ShippingRateResultData(listOf(), listOf())

        val fromAddressToken = input.validatedAddresses.fromAddress.address.token?.toToken<ADDRESS>()
        val fromCountry = input.validatedAddresses.fromAddress.countryCode
        val toCountry = input.validatedAddresses.toAddress.countryCode
        val enableUsaToInternationalUpsDap = settings.get(input.brandToken, ENABLE_UPS_DAP_USA_TO_INTERNATIONAL_260609)

        if (!UpsDapCorridorEligibility.isEligible(fromCountry, toCountry, enableUsaToInternationalUpsDap)) {
            return ShippingRateResultData(listOf(), listOf())
        }

        try {
            val carrierAccounts = shipWithFaireService.getApplicableCarrierAccounts(
                apiVendor = ShippingApiVendor.EASYPOST,
                fromAddressToken = fromAddressToken,
                fromCountry = fromCountry,
                toCountry = toCountry,
                parcels = input.parcels,
            )
                .mapNotNull { carrierAccount ->
                    maybeGetGhostCarrierAccount(
                        carrierAccount = carrierAccount,
                        fromCountry = fromCountry,
                        toCountry = toCountry,
                        brandToken = input.brandToken,
                        enableUsaToInternationalUpsDap = enableUsaToInternationalUpsDap,
                        shipsFromAddressToken = fromAddressToken,
                        brandContactEmail = input.brandContactEmail,
                        brandContactName = input.brandContactName,
                    )
                }

            // If UPS DAP is enabled and it's a domestic shipment, there should be at most 1 UPS DAP account returned, if terms are accepted
            require(carrierAccounts.size <= 1) {
                "More than one carrier account for UPS DAP was found for corridor $fromCountry->$toCountry"
            }

            if (carrierAccounts.isEmpty()) return ShippingRateResultData(listOf(), listOf())

            return shippingRatesService.getShippingRates(
                validatedAddresses = input.validatedAddresses,
                customsItemData = input.customsItemData,
                parcels = input.parcels,
                brandCurrency = input.brandCurrency,
                invoiceNumber = input.invoiceNumber,
                isReturn = false,
                shippingPreferences = input.shippingPreferences,
                containsAlcohol = input.containsAlcohol,
                brandToken = input.brandToken,
                carriers = carrierAccounts,
                orderContext = input.orderContext,
                userType = EasyPostUserType.CHILD_USER,
            )
        } catch (e: BadRequestException) {
            return ShippingRateResultData(
                shippingRatesData = listOf(),
                carrierMessages = listOf(),
                upsDapErrorMessage = e.message,
            )
        }
    }

    private fun maybeGetGhostCarrierAccount(
        carrierAccount: ShipWithFaireCarrierAccount,
        fromCountry: ISO3166Alpha3,
        toCountry: ISO3166Alpha3?,
        brandToken: Token<BRAND>,
        enableUsaToInternationalUpsDap: Boolean,
        shipsFromAddressToken: Token<ADDRESS>?,
        brandContactEmail: String?,
        brandContactName: String?,
    ): ShipWithFaireCarrierAccount? {
        if (
            !UpsDapCorridorEligibility.isEligible(fromCountry, toCountry, enableUsaToInternationalUpsDap) ||
            shipsFromAddressToken == null
        ) {
            return null
        }

        if (ShipmentCarrier.fromEasyPostString(carrierAccount.carrier) != UPS || USA !in carrierAccount.allowedFromCountries) {
            return null
        }

        val ghostCarrierAccountResult = upsDapCarrierAccountService.getCarrierAccount(brandToken, shipsFromAddressToken)
            ?: upsDapCarrierAccountService.createCarrierAccount(
                brandToken = brandToken,
                addressToken = shipsFromAddressToken,
                brandEmailAddress = brandContactEmail,
                userFullName = brandContactName,
            )

        val errorMessage = ghostCarrierAccountResult.errorMessage
        if (errorMessage != null && settings.get(ENABLE_UPS_FALLBACK_FROM_UPS_DAP_FOR_BLACKLISTED_ADDRESSES_260512)) {
            logger.info(
                message = "Falling back to regular UPS because UPS DAP account creation failed",
                metadata = mapOf(
                    "metadata" to mapOf(
                        "brandToken" to brandToken.id,
                        "addressToken" to shipsFromAddressToken.id,
                        "errorMessage" to errorMessage,
                    ),
                ),
            )
            return null
        } else if (errorMessage != null) {
            throw badRequest(errorMessage)
        }

        if (ghostCarrierAccountResult.carrierAccountId == null || ghostCarrierAccountResult.termsState == UpsDapTermsState.DECLINED) {
            return null
        }

        return carrierAccount.copy(vendorCarrierAccountId = ghostCarrierAccountResult.carrierAccountId)
    }
}
