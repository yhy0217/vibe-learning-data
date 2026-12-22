package com.faire.carts.v2

import com.faire.api.ApiException.Companion.forbidden
import com.faire.api.NotFoundException
import com.faire.brand.promos.CartItemDiscountCalculator
import com.faire.brand.promos.CartItemForPromoValidation
import com.faire.carts.availability.CartItemAvailabilityResolver
import com.faire.carts.availability.addAvailabilityFilter
import com.faire.carts.persistence.BrandCartQueries
import com.faire.carts.persistence.DbBrandCartTable
import com.faire.carts.persistence.DbBrandTable
import com.faire.carts.persistence.DbCartItem
import com.faire.carts.persistence.DbCartItemTable
import com.faire.carts.persistence.DbImage
import com.faire.carts.persistence.RetailerQueries
import com.faire.carts.proto.GetBrandsInCartRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.filterIf
import com.faire.common.mapNotNullToSet
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.session.SessionDataProvider
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.carts.BrandCart
import com.faire.proto.carts.GetBrandsInCartResponse
import com.faire.proto.carts.GetBrandsInCartWithTotalsResponse
import com.faire.proto.data.Image
import com.faire.retailers.insider.CoreInsiderBenefitService
import com.faire.yawn.project.YawnProjection
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime

/**
 * Brand info fetcher for a cart.
 */
@Singleton
class CartBrandsFetcher @Inject internal constructor(
    private val insiderBenefitService: CoreInsiderBenefitService,
    private val cartAuthChecker: CartAuthChecker,
    private val sessionDataProvider: SessionDataProvider,
    private val actionScopedCartRetailer: ActionScoped<CartRetailer>,
    private val cartDataFetcherDataLoader: CartDataFetcherDataLoader,
    private val transactor: Transactor,
    private val currencyUnitProvider: ActionScoped<CurrencyUnit>,
    private val cartItemDiscountCalculator: CartItemDiscountCalculator,
    private val availabilityResolver: CartItemAvailabilityResolver,
) {
    fun getBrandsInCart(
        request: GetBrandsInCartRequest,
    ): GetBrandsInCartResponse {
        val cartToken = request.cartToken!!.toToken<CART>()
        val brandTokens: List<Token<BRAND>> = request.brandTokens.map { it.toToken() }
        cartAuthChecker.assertCartAccess(cartToken)

        val retailer = try {
            actionScopedCartRetailer.get()
        } catch (e: NotFoundException) {
            // Even if the retailer hasn't replicated yet, we still allow the request to go through if the cart is empty.
            return getBrandsInCartWithoutRetailer(request, e)
        }

        val brandTokensAndNames = cartDataFetcherDataLoader.getBrandsInCart(cartToken = cartToken)
            .filterIf(brandTokens.isNotEmpty()) { it.brandToken in brandTokens }

        val insiderFreeShippingStatuses = insiderBenefitService.areBrandsEligibleForFreeShipping(
            retailer.toInsiderFreeShippingCheckerRetailer(),
            brandTokensAndNames.mapToSet { it.brandToken },
        )

        return GetBrandsInCartResponse(
            brandInfo = brandTokensAndNames.associate { (token, name) ->
                token.id to GetBrandsInCartResponse.BrandInfo(
                    token = token.id,
                    name = name,
                    shouldShowInsiderFreeShippingBadge = insiderFreeShippingStatuses[token] == true,
                )
            },
        )
    }

    fun filterBrandsInActiveCart(brandTokens: List<Token<BRAND>>): List<Token<BRAND>> {
        val retailerToken = sessionDataProvider.get()?.retailerToken ?: throw forbidden()

        val cartToken = transactor.callReplicaReadOnly { session ->
            RetailerQueries.getActiveCartToken(session, retailerToken)
        } ?: return listOf()

        return brandTokens.chunked(100) { tokens ->
            transactor.callPrimaryReadOnly { session ->
                BrandCartQueries.filterBrandsInCart(session, cartToken, tokens)
            }
        }.flatten()
    }

    fun getBrandsInCartWithTotals(
        cartToken: Token<CART>,
    ): GetBrandsInCartWithTotalsResponse {
        val retailerToken = sessionDataProvider.getOrThrow().retailerToken
        if (retailerToken == null) {
            return GetBrandsInCartWithTotalsResponse()
        }
        val currency = currencyUnitProvider.get()

        val availabilityFilter = availabilityResolver.resolveForCart(
            cartToken = cartToken,
            retailerToken = retailerToken,
        )

        val (cartItemsForPromoValidation, brandCartByLastEdited, brandSpecificInfo) =
            transactor.callPrimaryReadOnly { session ->
                val cartItems = session.createYawnCriteria(DbCartItemTable) { cartItems ->
                    addEq(cartItems.cartToken, cartToken)
                    addEq(cartItems.hasPositiveQuantity, true)
                    addEq(cartItems.savedForLater, false)
                    addAvailabilityFilter(cartItems, availabilityFilter)
                }.list()
                val cartItemsForPromoValidation = cartItems.map { it.toCartItemForPromoValidation() }
                val brandCartByLastEdited = session.createYawnProjectedCriteria(DbBrandCartTable) { brandCarts ->
                    addEq(brandCarts.cartToken, cartToken)
                    addEq(brandCarts.state, BrandCart.State.ACTIVE)
                    project(
                        CartBrandsFetcher_BrandTokensWithUpdatedAtProjection.create(
                            brandToken = brandCarts.brandToken,
                            updatedAt = brandCarts.lastUpdatedByRetailerAt,
                        ),
                    )
                }.list()
                    .associateBy { it.brandToken }

                val brandTokens = cartItemsForPromoValidation.mapNotNullToSet { it.brandToken }
                val brandSpecificInfoFromQuery = session.createYawnProjectedCriteria(DbBrandTable) { brands ->
                    addIn(brands.token, brandTokens)
                    project(
                        CartBrandsFetcher_BrandSpecificInfoFromQueryProjection.create(
                            profileImage = brands.profileImage,
                            name = brands.name,
                            brandToken = brands.token,
                        ),
                    )
                }.list()
                val brandSpecificInfo = brandSpecificInfoFromQuery.map { brandInfo ->
                    BrandSpecificInfo(
                        brandToken = brandInfo.brandToken,
                        name = brandInfo.name,
                        profileImage = brandInfo.profileImage?.toImage(),
                    )
                }
                Triple(cartItemsForPromoValidation, brandCartByLastEdited, brandSpecificInfo)
            }

        val brandCartTotals = cartItemDiscountCalculator.getDiscountedCartTotals(
            cartItems = cartItemsForPromoValidation,
            currencyToConvertTo = currency,
        )

        val brandInfos = brandSpecificInfo.map { brandInfo ->
            val brandTotal = brandCartTotals.getValue(brandInfo.brandToken)
            GetBrandsInCartWithTotalsResponse.BrandInfo(
                brandCartTotal = brandTotal.totalDiscountedItemPrice,
                token = brandInfo.brandToken.id,
                profileImage = brandInfo.profileImage,
                name = brandInfo.name,
            )
        }.sortedByDescending { brandCartByLastEdited[it.token!!.toToken()]?.updatedAt }
        return GetBrandsInCartWithTotalsResponse(brandInfos)
    }

    private fun getBrandsInCartWithoutRetailer(request: GetBrandsInCartRequest, th: Throwable): GetBrandsInCartResponse {
        val cartToken = request.cartToken!!.toToken<CART>()
        val brandTokens: List<Token<BRAND>> = request.brandTokens.map { it.toToken() }
        val hasMatchingBrands = cartDataFetcherDataLoader.getBrandsInCart(cartToken = cartToken)
            .filterIf(brandTokens.isNotEmpty()) { it.brandToken in brandTokens }
            .any()
        if (hasMatchingBrands) {
            throw th
        }

        return GetBrandsInCartResponse()
    }

    @YawnProjection
    internal data class BrandTokensWithUpdatedAt(
        val brandToken: Token<BRAND>,
        val updatedAt: DateTime,
    )

    /**
     * Stores information for getBrandsInCartWithTotals inside a transaction
     */
    @YawnProjection
    internal data class BrandSpecificInfoFromQuery(
        val profileImage: DbImage?,
        val name: String,
        val brandToken: Token<BRAND>,
    )

    /**
     * Stores information for getBrandsInCartWithTotals
     */
    data class BrandSpecificInfo(
        val profileImage: Image? = null,
        val name: String,
        val brandToken: Token<BRAND>,
    )
}

/**
 * Data class holding brand token and name (for a brand in cart).
 */
@YawnProjection
data class BrandTokenAndName(
    val brandToken: Token<BRAND>,
    val name: String,
)

private fun DbCartItem.toCartItemForPromoValidation(): CartItemForPromoValidation {
    return CartItemForPromoValidation(
        token = token,
        totalPrice = totalPrice,
        productToken = productToken,
        brandToken = brandToken,
        productCollectionToken = productCollectionToken,
        itemPrice = singleItemPrice,
        testerPrice = testerPrice(),
        includesTester = includesTester,
        quantity = quantity,
    )
}
