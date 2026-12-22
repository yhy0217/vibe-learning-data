package com.faire.brand

import com.faire.address.AddressUtils
import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toJodaCurrencyUnit
import com.faire.common.toToken
import com.faire.proto.data.Brand
import com.faire.proto.data.Retailer
import com.faire.proto.data.RetailerOrderMinimumOverride

/**
 * Builds [BrandMinimums]' inputs inside the Layout service.
 *
 * The monolith reaches these through `BrandMinimumsExtensions.fromBrand` / `fromRetailer` in `backend-common`,
 * which Layout cannot depend on. The brand mapping is a straight copy of the monolith's. The retailer mapping is
 * not: `Retailer.orderMinimumOverrides` is always empty in Layout, because
 * `LayoutRetailerExtensions.toRetailerProto` has no session and so cannot read the replica, so the overrides are
 * passed in by [toBrandMinimumsRetailer]'s caller instead of read off the proto.
 *
 * That override list matters. `RealBrandMinimums.getEffectiveBrandMinimums` short-circuits an overridden brand's
 * minimum to **zero**, so an empty list makes Layout compute a non-zero minimum where the monolith returns zero.
 */
object LayoutBrandMinimumsMapper {
    fun toBrandMinimumsBrand(brand: Brand): BrandMinimums.BrandMinimumsBrand {
        return BrandMinimums.BrandMinimumsBrand(
            token = brand.token!!.toToken(),
            firstOrderMinimumAmountCents = brand.firstOrderMinimumAmountCents,
            reorderMinimumAmountCents = brand.reorderMinimumAmountCents,
            minimums = brand.minimums,
            shopCurrency = brand.shopCurrency?.toJodaCurrencyUnit(),
        )
    }

    /**
     * [overriddenBrandTokens] are the brands this retailer holds an order-minimum override for, read from Layout's
     * `order_minimum_overrides` replica.
     *
     * It only needs to cover the brands being priced, not the retailer's full override set: the sole reader tests
     * `orderMinimumOverrides.map { it.brandToken }.contains(brand.token.id)` for each brand it is asked about, so
     * an override for a brand outside that set could never be consulted. `brandName` is left unset for the same
     * reason — nothing reads it, and Layout has no brand-name join here.
     */
    fun toBrandMinimumsRetailer(
        retailer: Retailer,
        overriddenBrandTokens: Collection<Token<BRAND>>,
    ): BrandMinimums.BrandMinimumsRetailer {
        return BrandMinimums.BrandMinimumsRetailer(
            token = retailer.token!!.toToken(),
            orderMinimumOverrides = overriddenBrandTokens.map { RetailerOrderMinimumOverride(brandToken = it.id) },
            country = Country.fromIsoCode(retailer.country),
            state = AddressUtils.bestLocationState(retailer),
            lastOrderAt = retailer.lastOrderAt,
            prioritizeReorderMin = false,
        )
    }
}
