package com.faire.carts

import com.faire.api.ApiException.Companion.badRequest
import com.faire.carts.persistence.BrandQueries
import com.faire.carts.v2.CartRetailer
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.persistence.Transactor
import com.faire.proto.carts.CartSummaryResponseV2
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

@Singleton
@TagProductArea(ProductArea.FAIRE_SOURCE)
internal class GetFaireSourceCartSummaryService @Inject constructor(
    private val transactor: Transactor,
    private val actionScopedCartRetailer: ActionScoped<CartRetailer>,
    private val faireFulfillmentEligibilityChecker: FaireFulfillmentEligibilityChecker,
    private val getCartSummaryService: GetCartSummaryService,
) {
    fun getFaireSourceCartSummary(
        brandTokens: List<Token<BRAND>>,
        includeOnlySelectedItems: Boolean,
    ): CartSummaryResponseV2 {
        val nonFbfBenefitBrandTokens = nonFbfBenefitBrandTokens(brandTokens)
        if (nonFbfBenefitBrandTokens.isNotEmpty()) {
            throw badRequest("Brand tokens provided without FBF Benefits ${nonFbfBenefitBrandTokens.map { it.id }}")
        }

        val retailer = actionScopedCartRetailer.get()
        val isFaireSourceEligibleRetailer = faireFulfillmentEligibilityChecker.isFaireSourceEligibleRetailer(
            retailerToken = retailer.token,
        )
        if (!isFaireSourceEligibleRetailer) throw badRequest("Retailer does not have FBF benefits")

        return getCartSummaryService.getCartSummary(
            brandTokens = brandTokens,
            isSideCart = false,
            isFaireSourceCart = true,
            includeOnlySelectedItems = includeOnlySelectedItems,
            loadStrategy = null,
        )
    }

    private fun nonFbfBenefitBrandTokens(brandTokens: List<Token<BRAND>>): List<Token<BRAND>> {
        val fbfStatusByBrandToken = transactor.callPrimaryReadOnly { session ->
            BrandQueries.getFulfilledByFaireStatusMapByTokens(session, brandTokens.toSet())
        }
        return brandTokens.filter { brandToken ->
            val fbfStatus = fbfStatusByBrandToken[brandToken] ?: return@filter false
            !faireFulfillmentEligibilityChecker.isFbfBenefitsBrandStatusType(fbfStatus)
        }
    }
}
