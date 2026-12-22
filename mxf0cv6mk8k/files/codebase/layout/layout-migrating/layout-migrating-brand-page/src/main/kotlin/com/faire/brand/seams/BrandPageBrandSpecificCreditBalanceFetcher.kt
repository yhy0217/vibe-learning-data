package com.faire.brand.seams

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.proto.data.BrandSpecificCredit

interface BrandPageBrandSpecificCreditBalanceFetcher {
    /**
     * The retailer's unused brand-specific credit for the brand, one entry per credit, soonest-expiring first.
     *
     * Semantics to reproduce (`BrandSpecificCreditService.getNonExpiredCreditBalanceForRetailerAndBrand`):
     * - Only credits that have not expired as of the current time are included.
     * - [type] null means every credit type. Otherwise only credits of that type are returned.
     * - Each entry's balance is the credit's unused amount: the amount net of its usages on orders, not the original
     *   grant.
     * - Credits are sorted by expiration date ascending.
     */
    fun getNonExpiredCreditBalances(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
        type: BrandSpecificCredit.BrandSpecificCreditType?,
    ): List<BrandPageRemainingCreditBalance>

    /**
     * The retailer's soonest-expiring unused volume-pricing credit for the brand, or null when none remains.
     *
     * Semantics to reproduce (`VolumePricingService.getRemainingVolumePricingCreditAmount`): the first entry of
     * [getNonExpiredCreditBalances] for the volume-pricing credit type.
     */
    fun getRemainingVolumePricingCredit(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
    ): BrandPageRemainingCreditBalance?
}
