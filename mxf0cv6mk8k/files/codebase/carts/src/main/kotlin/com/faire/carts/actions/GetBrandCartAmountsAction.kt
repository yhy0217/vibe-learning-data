package com.faire.carts.actions

import com.faire.api.ApiException.Companion.badRequest
import com.faire.carts.availability.CartItemAvailabilityResolver
import com.faire.carts.persistence.BrandQueries
import com.faire.carts.persistence.CartItemQueries
import com.faire.carts.persistence.CartQueries
import com.faire.carts.proto.CartsServiceGetBrandCartAmountsBlockingServer
import com.faire.carts.proto.GetBrandCartAmountsRequest
import com.faire.carts.proto.GetBrandCartAmountsResponse
import com.faire.carts.totals.CartTotalsCalculator
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND
import com.faire.common.mapToSet
import com.faire.common.toJodaCurrencyUnit
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea.CART
import com.faire.core.session.UserSession
import com.faire.misk.authentication.AnyServiceAccess
import com.faire.persistence.Transactor
import com.faire.proto.data.UserRole
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction
import org.joda.money.CurrencyUnit.USD

@Singleton
@TagProductArea(CART)
internal class GetBrandCartAmountsAction @Inject constructor(
    private val cartTotalsCalculator: CartTotalsCalculator,
    private val availabilityResolver: CartItemAvailabilityResolver,
    private val transactor: Transactor,
) : WebAction, CartsServiceGetBrandCartAmountsBlockingServer {
    @AnyServiceAccess
    @UserSession(allowedRoles = [UserRole.ALL], optional = true)
    @LogRequest
    override fun GetBrandCartAmounts(request: GetBrandCartAmountsRequest): GetBrandCartAmountsResponse {
        val token = request.token?.toToken<TokenType.CART>() ?: throw badRequest("Missing token")
        val currency = request.currency?.toJodaCurrencyUnit()
            ?: throw badRequest("Missing or invalid currency")
        val brandTokens = request.brandTokens

        val (cartRetailerAndVersion, allCartItemPricingRows) = transactor.callPrimaryReadOnly { session ->
            Pair(
                CartQueries.getCartRetailerAndVersionOrNull(session, token),
                CartItemQueries.getCartItemsForCartTotals(
                    session = session,
                    cartToken = token,
                    brandTokensFilter = brandTokens.map { it.toToken<BRAND>() },
                ),
            )
        }
        val retailerToken = cartRetailerAndVersion?.retailerToken
        val retailerCurrency = cartRetailerAndVersion?.retailerCurrency ?: USD

        val cartItemPricingRows = availabilityResolver
            .resolveForLoadedItems(token, retailerToken, allCartItemPricingRows)
            .apply(allCartItemPricingRows)

        val brandTokenToShopCurrency = transactor.callPrimaryReadOnly { session ->
            BrandQueries.getShopCurrencyByBrandTokens(
                session = session,
                brandTokens = cartItemPricingRows.mapToSet { it.brandToken },
            )
        }
        val brandCartAmountByBrand = cartTotalsCalculator.computeBrandCartAmounts(
            cartItemPricingRows = cartItemPricingRows,
            brandTokenToShopCurrency = brandTokenToShopCurrency,
            requestCurrency = currency,
            retailerCurrency = retailerCurrency,
            useBrandCurrencies = request.useBrandCurrencies == true,
        )

        return GetBrandCartAmountsResponse(
            cartAmountsByBrand = brandCartAmountByBrand,
            cartVersion = cartRetailerAndVersion?.version,
        )
    }
}
