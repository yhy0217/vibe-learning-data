package com.faire.carts.actions

import com.faire.carts.proto.CartsServiceGetPotentialBrandCartReviewersBlockingServer
import com.faire.carts.proto.GetPotentialBrandCartReviewersRequest
import com.faire.carts.proto.GetPotentialBrandCartReviewersResponse
import com.faire.carts.v2.CartsBrandCartReviewService
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.validateAndFillDefaults
import com.faire.misk.authentication.BackendAccess
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@OpenForTesting
@TagProductArea(ProductArea.CART)
@Deprecated("This action is deprecated in favor of GetPotentialBrandCartReviewersActionV2 supporting multi-brand")
internal class GetPotentialBrandCartReviewersAction @Inject constructor(
    private val brandCartReviewService: CartsBrandCartReviewService,
    private val sessionDataProvider: SessionDataProvider,
) :
    WebAction, CartsServiceGetPotentialBrandCartReviewersBlockingServer {
    @BackendAccess
    @LogRequest
    override fun GetPotentialBrandCartReviewers(
        request: GetPotentialBrandCartReviewersRequest,
    ): GetPotentialBrandCartReviewersResponse {
        val sessionData = sessionDataProvider.getOrThrow()
        val retailerToken = sessionData.retailerToken!!
        val userToken = sessionData.userToken!!
        val accountUserToken = sessionData.accountUserToken!!

        val paginationData = request.paginationData.validateAndFillDefaults(defaultPageSize = 50L, maxPageSize = 100L)

        return brandCartReviewService.getPotentialReviewersForRetailer(
            retailerToken = retailerToken,
            userToken = userToken,
            accountUserToken = accountUserToken,
            paginationData = paginationData,
        )
    }
}
