package com.faire.carts

import com.faire.api.ApiException.Companion.forbidden
import com.faire.api.requireRequest
import com.faire.api.requireRequestNotNull
import com.faire.carts.CoreCartSetting.ENABLE_SAVE_FOR_LATER_FAIRE_SOURCE_260203
import com.faire.carts.ValidatedGetCartRequest.BrandCartRetrievalParams.BrandCartsByBrandTokensParams
import com.faire.carts.ValidatedGetCartRequest.BrandCartRetrievalParams.FetchAfterCartUpdateParams
import com.faire.carts.ValidatedGetCartRequest.BrandCartRetrievalParams.FilteredBrandCartRetrievalParams.NonPaginatedFilteredBrandCartRetrievalParams
import com.faire.carts.ValidatedGetCartRequest.BrandCartRetrievalParams.FilteredBrandCartRetrievalParams.PaginatedFilteredBrandCartRetrievalParams
import com.faire.carts.exceptions.CartServiceException
import com.faire.carts.filter_sections.CartFilters
import com.faire.carts.proto.GetCartRequest
import com.faire.carts.sessions.RetailerSessionInfo
import com.faire.carts.v2.BrandCartShipmentKey
import com.faire.carts.v2.CartAuthChecker
import com.faire.carts.v2.CartRetailer
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.RETAILER
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.proto.carts.BrandCartsSortBy
import com.faire.proto.data.FaireMoney
import com.faire.settings.FulfilledByFaireSetting.FULFILLED_BY_FAIRE_RETAILER_EXPERIENCE_250710
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.CART)

internal class ValidatedGetCartRequest private constructor(
    val cartToken: Token<CART>,
    val retailerToken: Token<RETAILER>,
    val sortBrandCartsBy: List<BrandCartsSortBy> = listOf(),
    val isSideCart: Boolean = false,
    val includeOnlySelectedItemsInTotals: Boolean = false,
    val includeOnlySelectedItems: Boolean = false,
    val retrievalParams: BrandCartRetrievalParams,
) {
    sealed interface BrandCartRetrievalParams {
        sealed interface FilteredBrandCartRetrievalParams : BrandCartRetrievalParams {
            val savedForLater: Boolean?
            val hasFbfBenefits: Boolean?

            data class PaginatedFilteredBrandCartRetrievalParams(
                val maxResults: Int,
                val cursor: String?,
                val query: String?,
                val filterBrandCartsByKeys: Set<String>,
                override val savedForLater: Boolean?,
                override val hasFbfBenefits: Boolean?,
            ) : FilteredBrandCartRetrievalParams

            data class NonPaginatedFilteredBrandCartRetrievalParams(
                override val savedForLater: Boolean?,
                override val hasFbfBenefits: Boolean?,
            ) : FilteredBrandCartRetrievalParams
        }

        sealed interface BrandTokensRetrievalParams : BrandCartRetrievalParams {
            val brandTokens: Set<Token<BRAND>>
        }

        data class BrandCartsByBrandTokensParams(
            override val brandTokens: Set<Token<BRAND>>,
        ) : BrandTokensRetrievalParams

        data class FetchAfterCartUpdateParams(
            override val brandTokens: Set<Token<BRAND>>,
            val amountAddedByCartItem: Map<Token<CART_ITEM>, FaireMoney>,
            val editedShipmentKeysByBrand: Map<Token<BRAND>, Set<BrandCartShipmentKey>>,
        ) : BrandTokensRetrievalParams
    }

    @Singleton
    class Validator @Inject internal constructor(
        private val sessionDataProvider: SessionDataProvider,
        private val cartAuthChecker: CartAuthChecker,
        private val settings: Settings,
    ) {
        fun validateGetCartRequest(request: GetCartRequest): ValidatedGetCartRequest {
            val maxResults = request.maxResults
            requireRequest(request.brandTokens.isEmpty() || maxResults == null) {
                "cursor pagination is incompatible with requesting specific brandTokens"
            }
            requireRequest(maxResults == null || maxResults > 0) {
                "maxResults must be null or greater than 0"
            }

            val cartToken = requireRequestNotNull(request.cartToken) { "cartToken is required" }.toToken<CART>()
            cartAuthChecker.assertCartAccess(cartToken)

            val sessionData = sessionDataProvider.getOrThrow()
            val retailerToken = sessionData.retailerToken ?: throw forbidden()

            if (
                request.hasFbfBenefits != null &&
                !settings.getAndRecordAssignment(retailerToken, FULFILLED_BY_FAIRE_RETAILER_EXPERIENCE_250710)
            ) {
                throw CartServiceException(
                    CartServiceException.Type.INVALID_CART_FILTER,
                    debugMessage = "Cannot filter brand carts based on FBF experiment for a retailer not in the experiment.",
                )
            }

            val filterBrandCartsByKeys = request.filterBrandCartsByKeys.toSet()
            CartFilters.validateFilterKeyPrefixesAndStructure(filterBrandCartsByKeys)

            val retrievalParams = when {
                maxResults != null -> PaginatedFilteredBrandCartRetrievalParams(
                    maxResults = maxResults,
                    cursor = request.cursor,
                    // We default to non saved for later carts for paginated queries
                    savedForLater = request.savedForLater,
                    hasFbfBenefits = request.hasFbfBenefits,
                    filterBrandCartsByKeys = filterBrandCartsByKeys,
                    query = request.query,
                )
                request.brandTokens.isNotEmpty() -> BrandCartsByBrandTokensParams(
                    brandTokens = request.brandTokens.mapToSet { it.toToken() },
                )
                else -> NonPaginatedFilteredBrandCartRetrievalParams(
                    savedForLater = request.savedForLater,
                    hasFbfBenefits = request.hasFbfBenefits,
                )
            }

            val sortBrandCartsBy = getBrandCartSortBy(request, sessionData)

            val includeOnlySelectedItemsInTotals = request.includeOnlySelectedItemsInTotals ?: false
            val includeOnlySelectedItems = request.includeOnlySelectedItems ?: false
            requireRequest(!includeOnlySelectedItems || includeOnlySelectedItemsInTotals) {
                "includeOnlySelectedItems requires includeOnlySelectedItemsInTotals: " +
                    "unselected items cannot be dropped from the item lists while still counting toward totals"
            }

            return ValidatedGetCartRequest(
                cartToken = cartToken,
                retailerToken = retailerToken,
                sortBrandCartsBy = sortBrandCartsBy,
                isSideCart = request.isSideCart ?: false,
                includeOnlySelectedItemsInTotals = includeOnlySelectedItemsInTotals,
                includeOnlySelectedItems = includeOnlySelectedItems,
                retrievalParams = retrievalParams,
            )
        }

        fun validatePaginatedBrandCartsRequest(
            retailerSessionInfo: RetailerSessionInfo,
            filterBrandCartsByKeys: List<String>?,
            cursor: String?,
            maxResults: Int?,
            query: String?,
        ): ValidatedGetCartRequest? {
            val retailer = retailerSessionInfo.retailer

            if (retailer.cartToken == null) {
                logger.error("Retailer ${retailer.token} has no active cart")
                return null
            }

            requireRequest(maxResults != null && maxResults > 0) { "maxResults must be greater than 0" }

            val filterBrandCartsByKeys = filterBrandCartsByKeys?.toSet() ?: setOf()
            CartFilters.validateFilterKeyPrefixesAndStructure(filterBrandCartsByKeys)

            return ValidatedGetCartRequest(
                cartToken = retailer.cartToken,
                retailerToken = retailer.token,
                sortBrandCartsBy = listOf(),
                isSideCart = false,
                retrievalParams = PaginatedFilteredBrandCartRetrievalParams(
                    maxResults = maxResults,
                    cursor = cursor,
                    // include SFL and non-SFL brand carts
                    savedForLater = null,
                    // include FBF and non-FBF brand carts
                    hasFbfBenefits = null,
                    filterBrandCartsByKeys = filterBrandCartsByKeys,
                    query = query,
                ),
            )
        }

        fun validateBrandCartsRequest(
            cartToken: Token<CART>,
            brandTokens: Set<Token<BRAND>>,
            retailerToken: Token<RETAILER>,
            isSideCart: Boolean = false,
            sortBrandCartsBy: List<BrandCartsSortBy> = listOf(),
        ): ValidatedGetCartRequest {
            return ValidatedGetCartRequest(
                cartToken = cartToken,
                retailerToken = retailerToken,
                sortBrandCartsBy = sortBrandCartsBy,
                isSideCart = isSideCart,
                retrievalParams = BrandCartsByBrandTokensParams(brandTokens),
            )
        }

        fun validateFetchAfterCartUpdateRequest(
            cartToken: Token<CART>,
            retailerToken: Token<RETAILER>,
            brandTokens: Set<Token<BRAND>>,
            amountAddedByCartItem: Map<Token<CART_ITEM>, FaireMoney>,
            editedShipmentKeysByBrand: Map<Token<BRAND>, Set<BrandCartShipmentKey>>,
        ): ValidatedGetCartRequest {
            return ValidatedGetCartRequest(
                cartToken = cartToken,
                retailerToken = retailerToken,
                retrievalParams = FetchAfterCartUpdateParams(brandTokens, amountAddedByCartItem, editedShipmentKeysByBrand),
            )
        }

        fun validateFaireSourceCartPreviewRequest(
            retailer: CartRetailer,
            query: String?,
            filterBrandCartsByKeys: Set<String>,
            sortBrandCartsBy: List<BrandCartsSortBy>,
        ): ValidatedGetCartRequest? {
            if (retailer.cartToken == null) {
                logger.error("Retailer ${retailer.token} has no active cart")
                return null
            }

            return ValidatedGetCartRequest(
                cartToken = retailer.cartToken,
                retailerToken = retailer.token,
                sortBrandCartsBy = sortBrandCartsBy,
                isSideCart = false,
                retrievalParams = PaginatedFilteredBrandCartRetrievalParams(
                    maxResults = 1, // we only need to know if there are any carts that match the query, so 1 result is enough.
                    cursor = null,
                    // include FBF and non-FBF brand carts
                    hasFbfBenefits = true,
                    query = query,
                    filterBrandCartsByKeys = filterBrandCartsByKeys,
                    savedForLater = null,
                ),
            )
        }

        private fun getBrandCartSortBy(
            request: GetCartRequest,
            sessionData: SessionData,
        ): List<BrandCartsSortBy> {
            val defaultSortBy = listOfNotNull(request.sortBrandCartsBy)

            if (request.hasFbfBenefits != true) return defaultSortBy
            val retailerSessionData = RetailerSessionData.fromSessionData(sessionData) ?: return defaultSortBy
            if (!settings.get(retailerSessionData, ENABLE_SAVE_FOR_LATER_FAIRE_SOURCE_260203)) return defaultSortBy

            return listOf(BrandCartsSortBy.STATE) + defaultSortBy
        }
    }
}
