package com.faire.brand_page

import com.faire.address.Country.USA
import com.faire.brand.seams.BrandPageElevateDiscountCandidate
import com.faire.brand.seams.BrandPageFaireFundedPromoData
import com.faire.brand.seams.BrandPageFaireFundedPromoDataLoader
import com.faire.brand.seams.BrandPageNewArrivalsFreeShippingBrandData
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.money.moneyOf
import com.faire.layout.persistence.BrandFirstYearValueClassificationQueries
import com.faire.layout.persistence.BrandQueries
import com.faire.layout.persistence.ElevateSignupDiscountQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.brand.onboarding.BrandFirstYearValueClassification
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

/**
 * The faire-funded promo reads for the brand page, in one replica transaction. Partly stubbed until the offer and
 * retailer replicas carry offer `brandToken` and `source` and retailer `timeZone`:
 *  - `openCartFollowupOffer` is null, so no open-cart follow-up offer is shown.
 *  - `retailerBestTimeZone` is null, so the promos use the request's time zone.
 *
 * [loadFaireFundedPromoData] throws notFound for a brand that is not replicated. The new-arrivals data
 * comes from the brand's single brand account, and a brand replicated before `shipsFromCountry` existed ships from
 * the USA.
 */
@Singleton
internal class LayoutBrandPageFaireFundedPromoDataLoader @Inject constructor(
    private val transactor: Transactor,
) : BrandPageFaireFundedPromoDataLoader {
    override fun loadFaireFundedPromoData(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
        now: DateTime,
    ): BrandPageFaireFundedPromoData {
        return transactor.callReplicaReadOnly { session ->
            val dbBrand = BrandQueries.findByToken(session, brandToken)
            val brandAccount = dbBrand.brandAccounts.singleOrNull()
            val elevateDiscountCandidates = findElevateDiscountCandidates(session, retailerToken, brandToken)
            BrandPageFaireFundedPromoData(
                retailerBestTimeZone = null,
                newArrivalsFreeShippingBrandData = BrandPageNewArrivalsFreeShippingBrandData(
                    shipsFromCountry = dbBrand.shipsFromCountry ?: USA,
                    featuredNewArrivalsStartAt = brandAccount?.featuredNewArrivalsStartAt,
                    fdAdoptionIncentiveCompletedAt = brandAccount?.fdAdoptionIncentiveCompletedAt,
                ),
                elevateSignupDiscountCandidates = elevateDiscountCandidates,
                openCartFollowupOffer = null,
            )
        }
    }

    override fun getBrandFirstYearValueClassification(brandToken: Token<BRAND>): BrandFirstYearValueClassification? {
        return transactor.callReplicaReadOnly { session ->
            BrandFirstYearValueClassificationQueries
                .getBrandFirstYearValueClassification(session, brandToken)
                ?.classification
        }
    }

    private fun findElevateDiscountCandidates(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
    ): List<BrandPageElevateDiscountCandidate> {
        return listOfNotNull(
            ElevateSignupDiscountQueries.findByRetailerAndBrand(
                session = session,
                retailerToken = retailerToken,
                brandToken = brandToken,
            ),
        ).map { dbElevateDiscount ->
            BrandPageElevateDiscountCandidate(
                claimedAt = dbElevateDiscount.claimedAt,
                expiresAt = dbElevateDiscount.expiresAt,
                amountBps = dbElevateDiscount.amountBps,
                maxAmount = dbElevateDiscount.maxAmountCents?.let { moneyOf(it, dbElevateDiscount.currency) },
                bonusAmount = moneyOf(dbElevateDiscount.amountCents, dbElevateDiscount.currency),
            )
        }
    }
}
