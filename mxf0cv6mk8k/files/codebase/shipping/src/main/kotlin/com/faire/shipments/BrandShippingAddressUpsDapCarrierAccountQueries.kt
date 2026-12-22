package com.faire.shipments

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.SHIPMENT
import com.faire.common.mapToSet
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.shipping.api.UpsDapTermsState
import com.faire.shipments.backend_views.ShippingAddressQueries
import com.faire.shipping.persistence.queries.ShippingShipmentQueries
import com.faire.users.DbShippingAddressView

object BrandShippingAddressUpsDapCarrierAccountQueries {
    fun findByBrandToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): List<DbBrandShippingAddressUpsDapCarrierAccount> {
        return session.createYawnCriteria(DbBrandShippingAddressUpsDapCarrierAccountTable) { brandShippingAddressUpsDapCarrierAccount ->
            addEq(brandShippingAddressUpsDapCarrierAccount.brandToken, brandToken)
            addIsNull(brandShippingAddressUpsDapCarrierAccount.deletedAt)
        }.list()
    }

    fun findByBrandTokenAndAddressToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
        addressToken: Token<ADDRESS>,
    ): DbBrandShippingAddressUpsDapCarrierAccount? {
        return session.createYawnCriteria(DbBrandShippingAddressUpsDapCarrierAccountTable) { brandShippingAddressUpsDapCarrierAccount ->
            addEq(brandShippingAddressUpsDapCarrierAccount.brandToken, brandToken)
            addEq(brandShippingAddressUpsDapCarrierAccount.addressToken, addressToken)
            addIsNull(brandShippingAddressUpsDapCarrierAccount.deletedAt)
        }.uniqueResult()
    }

    fun findByShipmentTokens(
        session: ReadSession,
        shipmentTokens: Collection<Token<SHIPMENT>>,
    ): DbBrandShippingAddressUpsDapCarrierAccount? {
        if (shipmentTokens.isEmpty()) return null

        val shipments = ShippingShipmentQueries.findByTokens(session, shipmentTokens)
        val brandToken = shipments.mapToSet { it.brandOwnerToken() }.singleOrNull() ?: return null
        val addressToken = shipments.mapToSet { it.originAddressToken }.singleOrNull() ?: return null

        val exactCarrierAccount = findByBrandTokenAndAddressToken(session, brandToken, addressToken)
        if (exactCarrierAccount != null) {
            return exactCarrierAccount.takeIf { it.hasAcceptedTerms() }
        }

        return findByBrandTokenAndMatchingAddress(session, brandToken, addressToken)
    }

    private fun findByBrandTokenAndMatchingAddress(
        session: ReadSession,
        brandToken: Token<BRAND>,
        addressToken: Token<ADDRESS>,
    ): DbBrandShippingAddressUpsDapCarrierAccount? {
        val originAddress = ShippingAddressQueries.findByTokenOrNull(session, addressToken) ?: return null
        val carrierAccounts = findByBrandToken(session, brandToken).filter { it.hasAcceptedTerms() }
        if (carrierAccounts.isEmpty()) return null

        val accountAddresses = ShippingAddressQueries.findByTokens(
            session = session,
            tokens = carrierAccounts.map { it.addressToken },
        ).associateBy { it.token }

        val normalizedOriginAddress = originAddress.normalizedAddress
        return carrierAccounts.singleOrNull { carrierAccount ->
            accountAddresses[carrierAccount.addressToken]?.normalizedAddress == normalizedOriginAddress
        }
    }

    private fun DbBrandShippingAddressUpsDapCarrierAccount.hasAcceptedTerms(): Boolean {
        return termsState == UpsDapTermsState.ACCEPTED
    }

    // Carrier account creation can use a rate-time address token while the final shipment stores the brand-order
    // origin address token. When those tokens differ but represent the same physical pickup address, normalize the
    // address fields so the accepted DAP account can still be used.
    private val DbShippingAddressView.normalizedAddress: NormalizedAddress
        get() = NormalizedAddress(
            address1 = address1.normalized(),
            address2 = address2.normalized(),
            city = city.normalized(),
            state = stateValue(),
            postalCode = postalCode.normalized(),
            country = country.name,
        )

    private data class NormalizedAddress(
        val address1: String,
        val address2: String,
        val city: String,
        val state: String?,
        val postalCode: String,
        val country: String,
    )

    private fun DbShippingAddressView.stateValue(): String? {
        return state?.name ?: stateOrProvince?.name
    }

    private fun String?.normalized(): String {
        return this.orEmpty()
            .trim()
            .uppercase()
            .filter { it.isLetterOrDigit() }
    }
}
