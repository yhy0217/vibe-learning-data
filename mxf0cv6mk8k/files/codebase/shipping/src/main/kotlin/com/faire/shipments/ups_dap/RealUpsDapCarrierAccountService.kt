package com.faire.shipments.ups_dap

import com.faire.address.Country
import com.faire.api.ApiException
import com.faire.api.ApiException.Companion.notFound
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.proto.data.Address
import com.faire.proto.data.ShippingRate
import com.faire.proto.shipping.api.BrandShippingAddressUpsDapCarrierAccount
import com.faire.proto.shipping.api.UpsDapTermsState
import com.faire.settings.Settings
import com.faire.shipments.BrandShippingAddressUpsDapCarrierAccountQueries
import com.faire.shipments.CoreShipmentSetting.ENABLE_UPS_DAP_USA_TO_INTERNATIONAL_260609
import com.faire.shipments.DbBrandShippingAddressUpsDapCarrierAccount
import com.faire.shipments.ShipmentCarrier
import com.faire.shipping.ups_dap.service.UpsDapCarrierAccountService
import com.faire.vendor.easypost.api.EasyPostShippingClient
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.SHIPPING)

@Singleton
class RealUpsDapCarrierAccountService @Inject internal constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
    private val easypostClient: EasyPostShippingClient,
    private val dbBrandShippingAddressUpsDapCarrierAccountFactory: DbBrandShippingAddressUpsDapCarrierAccount.Factory,
    private val settings: Settings,
) : UpsDapCarrierAccountService {

    override fun getCarrierAccount(
        brandToken: Token<BRAND>,
        addressToken: Token<ADDRESS>,
    ): BrandShippingAddressUpsDapCarrierAccount? {
        return transactor.callReplicaReadOnly { session ->
            val entity = BrandShippingAddressUpsDapCarrierAccountQueries.findByBrandTokenAndAddressToken(
                session = session,
                brandToken = brandToken,
                addressToken = addressToken,
            )
            entity?.let { wireAdapter.toWire(it) }
        }
    }

    override fun createCarrierAccount(
        brandToken: Token<BRAND>,
        addressToken: Token<ADDRESS>,
        brandEmailAddress: String?,
        userFullName: String?,
    ): BrandShippingAddressUpsDapCarrierAccount {
        val existingCarrierAccount = getCarrierAccount(brandToken, addressToken)
        if (existingCarrierAccount != null) return existingCarrierAccount

        val result = easypostClient.createUpsDapCarrierAccount(
            brandToken = brandToken,
            addressToken = addressToken,
            brandEmailAddress = brandEmailAddress,
            userFullName = userFullName,
        )

        if (result.errorMessage != null) {
            return BrandShippingAddressUpsDapCarrierAccount(errorMessage = result.errorMessage)
        }

        val carrierAccountId = result.carrierAccountId ?: return BrandShippingAddressUpsDapCarrierAccount()

        return transactor.callPrimary { session ->
            val entity = dbBrandShippingAddressUpsDapCarrierAccountFactory.create(
                session = session,
                brandToken = brandToken,
                addressToken = addressToken,
                carrierAccountId = carrierAccountId,
                accountNumber = result.accountNumber,
            )
            logger.info(
                message = "Created UPS DAP carrier account",
                metadata = mapOf(
                    "brandToken" to brandToken.id,
                    "addressToken" to addressToken.id,
                    "carrierAccountId" to carrierAccountId,
                ),
            )
            wireAdapter.toWire(entity)
        }
    }

    override fun acceptTermsForBrandShippingAddressCarrierAccount(
        brandToken: Token<BRAND>,
        addressToken: Token<ADDRESS>,
    ): BrandShippingAddressUpsDapCarrierAccount {
        return transactor.callPrimary { session ->
            val entity = BrandShippingAddressUpsDapCarrierAccountQueries.findByBrandTokenAndAddressToken(
                session = session,
                brandToken = brandToken,
                addressToken = addressToken,
            ) ?: throw notFound(message = "Carrier account not found for brand and address")

            entity.acceptTerms()
            session.update(entity)
            logger.info(
                message = "Accepted UPS DAP terms",
                metadata = mapOf(
                    "brandToken" to brandToken.id,
                    "addressToken" to addressToken.id,
                ),
            )
            wireAdapter.toWire(entity)
        }
    }

    override fun declineTermsForBrandShippingAddressCarrierAccount(
        brandToken: Token<BRAND>,
        addressToken: Token<ADDRESS>,
    ): BrandShippingAddressUpsDapCarrierAccount {
        return transactor.callPrimary { session ->
            val entity = BrandShippingAddressUpsDapCarrierAccountQueries.findByBrandTokenAndAddressToken(
                session = session,
                brandToken = brandToken,
                addressToken = addressToken,
            ) ?: throw notFound(message = "Carrier account not found for brand and address")

            entity.declineTerms()
            session.update(entity)
            logger.info(
                message = "Declined UPS DAP terms",
                metadata = mapOf(
                    "brandToken" to brandToken.id,
                    "addressToken" to addressToken.id,
                ),
            )
            wireAdapter.toWire(entity)
        }
    }

    override fun isUpsDapCarrier(
        brandToken: Token<BRAND>,
        fromAddress: Address?,
        toAddress: Address?,
        shippingRate: ShippingRate?,
    ): Boolean {
        // Only validate for UPS DAP carrier
        if (ShipmentCarrier.fromEasyPostString(shippingRate?.carrierName) != ShipmentCarrier.UPS_DAP) {
            return false
        }

        val enableUsaToInternationalUpsDap = settings.get(brandToken, ENABLE_UPS_DAP_USA_TO_INTERNATIONAL_260609)
        if (
            !UpsDapCorridorEligibility.isEligible(
                fromCountry = Country.from(fromAddress?.country)?.iso3166alpha3,
                toCountry = Country.from(toAddress?.country)?.iso3166alpha3,
                enableUsaToInternational = enableUsaToInternationalUpsDap,
            )
        ) {
            return false
        }

        validateCarrierAccountTerms(brandToken, fromAddress)
        return true
    }

    private fun validateCarrierAccountTerms(
        brandToken: Token<BRAND>,
        fromAddress: Address?,
    ) {
        val addressToken = fromAddress?.token?.toToken<ADDRESS>()
            ?: throw ApiException.badRequest("From address token is required for UPS carrier account validation")

        val carrierAccount = getCarrierAccount(brandToken, addressToken)
            ?: throw ApiException.badRequest("UPS carrier account not found for brand and address")

        if (carrierAccount.termsState != UpsDapTermsState.ACCEPTED) {
            throw ApiException.badRequest(
                "UPS terms must be accepted before purchasing shipping labels. Current state: ${carrierAccount.termsState}",
            )
        }
    }
}
