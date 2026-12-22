package com.faire.brand_page

import com.faire.common.Descriptions
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.protos.BrandWireable
import com.faire.core.session.SessionData
import com.faire.layout.persistence.AddressQueries
import com.faire.layout.persistence.BrandQueries
import com.faire.layout.persistence.LayoutUserQueries
import com.faire.persistence.ReadSession
import com.faire.product_detail_page.LayoutBrandToBrandConverter.toBrandProto
import com.faire.proto.data.Brand
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Finds the brand for the brand page, or null. [LayoutBrandPageBrandProducer] turns null into `notFound`, and
 * `LayoutBrandPageShippingDetailsForAddressService` returns null.
 *  - Gate: the brand is returned only when the session is an employee, a user of the brand, or the brand is
 *    active; otherwise (and for an unknown token) null.
 *  - `ownerFirstName`: the owner's first name from the user replica, passed through untouched (`""` stays `""`).
 *  - `tags`: empty until brand tags and their localized labels are replicated.
 *  - `vacationBannerText`: the raw column, truncated to [BrandWireable.MAX_VACATION_BANNER_TEXT_LENGTH], until
 *    `brands_localized_data` is replicated and the request-locale translation can be read.
 *  - `zipCodeProtectionEnabled`: always false.
 *
 * `shippingTimeLowerBoundDays`, `shippingTimeUpperBoundDays`, `estimatedShipDateFormatted` and `ownerLastName` are
 * left unset: /header and /about do not read them.
 */
@Singleton
internal class LayoutBrandPageActiveBrandFinder @Inject constructor(
    private val wireAdapter: WireAdapter,
) {
    fun findActiveBrand(session: ReadSession, brandToken: Token<BRAND>, sessionData: SessionData): Brand? {
        val dbBrand = BrandQueries.findByTokenOrNull(session, brandToken) ?: return null

        val isBrandOwner = sessionData.isEmployee || sessionData.isUserOf(brandToken)
        if (!isBrandOwner && !dbBrand.active) return null

        val layoutBrand = wireAdapter.toWire(dbBrand)
        val shipsFromAddress = layoutBrand.shipsFromAddressToken?.toToken<ADDRESS>()?.let { addressToken ->
            AddressQueries.findAddressProtoOrNull(session, addressToken)
        }

        return layoutBrand.toBrandProto(shipsFromAddress).copy(
            ownerFirstName = dbBrand.ownerUserToken?.let { ownerUserToken ->
                LayoutUserQueries.findFirstNameByUserToken(session, ownerUserToken)
            },
            vacationBannerText = dbBrand.vacationBannerText?.let {
                Descriptions.truncate(it, BrandWireable.MAX_VACATION_BANNER_TEXT_LENGTH)
            },
            zipCodeProtectionEnabled = false,
        )
    }
}
