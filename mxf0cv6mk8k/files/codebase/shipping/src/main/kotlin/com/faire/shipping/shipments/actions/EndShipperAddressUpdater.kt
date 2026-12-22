package com.faire.shipping.shipments.actions

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.getCountry
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.proto.data.Address
import com.faire.proto.easypost.EasyPostAddress
import com.faire.proto.easypost.EasyPostUpdateEndShipperRequest
import com.faire.shipments.backend_views.MigratingShippingBrandQueries
import com.faire.vendor.easypost.EasyPostEndShipperIdResolver
import com.faire.vendor.easypost.api.EasyPostShippingClient
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.SHIPPING)

@TagProductArea(ProductArea.SHIPPING)
@Singleton
class EndShipperAddressUpdater @Inject internal constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val easyPostClient: EasyPostShippingClient,
    private val easyPostEndShipperIdResolver: EasyPostEndShipperIdResolver,
) {
    fun updateEndShipperAddress(brandToken: Token<BRAND>, address: Address) {
        if (address.getCountry() != Country.USA) {
            logger.info("Skipping EndShipper update for $brandToken: EasyPost EndShippers must have a US address")
            return
        }

        val updateEndShipperData = transactor.callReplicaReadOnly { session ->
            val endShipperId = easyPostEndShipperIdResolver.findEndShipperId(
                session = session,
                brandToken = brandToken,
                addressToken = address.token?.toToken(),
            )
            val dbBrand = MigratingShippingBrandQueries.findByToken(session, brandToken)
            val easyPostAddress = address.toEasyPostAddressWithBrandInfo(
                brandName = dbBrand.name,
                brandPhoneNumber = dbBrand.phoneNumber?.displayPhoneNumber(),
                brandEmailAddress = dbBrand.emailAddress,
            )
            UpdateEndShipperData(endShipperId, easyPostAddress)
        }

        if (updateEndShipperData.endShipperId == null) {
            logger.info("$brandToken does not have an existing EndShipper to update.")
            return
        }

        easyPostClient.updateEndShipper(
            endShipperId = updateEndShipperData.endShipperId,
            userToken = brandToken.id,
            request = EasyPostUpdateEndShipperRequest(address = updateEndShipperData.address),
        )
    }
}

private fun Address.toEasyPostAddressWithBrandInfo(
    brandName: String,
    brandPhoneNumber: String?,
    brandEmailAddress: String?,
): EasyPostAddress {
    return EasyPostAddress(
        name = name,
        company = brandName,
        street1 = address1,
        street2 = address2,
        city = city,
        state = state,
        zip = postalCode,
        country = country,
        phone = phoneNumber ?: brandPhoneNumber,
        email = brandEmailAddress,
    )
}

private data class UpdateEndShipperData(
    val endShipperId: String?,
    val address: EasyPostAddress,
)
