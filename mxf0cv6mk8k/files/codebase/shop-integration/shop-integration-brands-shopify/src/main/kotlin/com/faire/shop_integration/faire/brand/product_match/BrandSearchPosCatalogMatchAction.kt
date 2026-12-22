package com.faire.shop_integration.faire.brand.product_match

import com.faire.BaseUrlSubdomain
import com.faire.api.Subdomain
import com.faire.core.logging.RateLimitAccessLogging
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.persistence.Transactor
import com.faire.proto.data.UserRole
import com.faire.shop_integration.PosProductOptionSearchBy
import com.faire.shop_integration.RetailerPosMatchSearchResponse
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.link.brand.BrandLinkManager
import com.faire.shop_integration.match.BrandPosCatalogSearcher
import com.faire.shop_integration.web.ShopifySalesChannelAppScoping
import com.faire.shop_integration.web.WebConstants.API_BRAND_PATH
import com.faire.shop_integration.web.WebConstants.SHOPIFY_SALES_CHANNEL_PATH
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.security.authz.Authenticated
import misk.web.Get
import misk.web.QueryParam
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import org.jetbrains.annotations.VisibleForTesting

private const val DEFAULT_SEARCH_POS_CATALOG_MAX_RESULTS = 50
private const val MAX_SEARCH_POS_CATALOG_MAX_RESULTS = 200

@Singleton
@TagProductArea(ProductArea.BRAND_INTEGRATIONS)
internal class BrandSearchPosCatalogMatchAction @Inject constructor(
    private val brandLinkManager: BrandLinkManager,
    private val brandPosCatalogSearcher: BrandPosCatalogSearcher,
    private val linkScoping: BrandLinkScoping,
    private val transactor: Transactor,
) : WebAction {

    /**
     * don't add code here, all the functionality should be in [handleRequest]
     */
    @Get("$API_BRAND_PATH/match")
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @UserSession(allowedRoles = [UserRole.MAKER])
    fun searchPosItems(
        @QueryParam("q") query: String,
        @QueryParam("maxResults") maxResults: Int?,
        @QueryParam("searchBy") searchBy: PosProductOptionSearchBy?,
    ): RetailerPosMatchSearchResponse {
        return handleRequest(query, maxResults, searchBy)
    }

    /**
     * don't add code here, all the functionality should be in [handleRequest]
     */
    @Get("$SHOPIFY_SALES_CHANNEL_PATH/match")
    @Subdomain(BaseUrlSubdomain.SHOP_INTEGRATION)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @Authenticated(services = ["shopify-sales-channel"])
    @ShopifySalesChannelAppScoping
    fun searchPosItemsSalesChannel(
        @QueryParam("q") query: String,
        @QueryParam("maxResults") maxResults: Int?,
        @QueryParam("searchBy") searchBy: PosProductOptionSearchBy?,
    ): RetailerPosMatchSearchResponse {
        return handleRequest(query, maxResults, searchBy)
    }

    @VisibleForTesting
    internal fun handleRequest(
        query: String,
        maxResults: Int?,
        searchBy: PosProductOptionSearchBy?,
    ): RetailerPosMatchSearchResponse {
        brandLinkManager.verifyStateIsLinked()

        val validatedMaxResults = if (maxResults != null && maxResults > 0) {
            if (maxResults > MAX_SEARCH_POS_CATALOG_MAX_RESULTS) {
                MAX_SEARCH_POS_CATALOG_MAX_RESULTS
            } else {
                maxResults
            }
        } else {
            DEFAULT_SEARCH_POS_CATALOG_MAX_RESULTS
        }

        val searchResults = brandPosCatalogSearcher.searchProducts(
            posLinkId = linkScoping.posLinkId,
            query = query,
            maxResults = validatedMaxResults,
            searchBy = searchBy,
        )

        val alreadyMatchedItemVariations = transactor.callPrimaryReadOnly { session ->
            BrandProductOptionMatchQueries.findExternalIdsByPosOptionExternalIds(
                session = session,
                brandLinkId = linkScoping.brandLinkId,
                posOptionExternalIds = searchResults.map { it.pos_product_option_external_id!! },
            )
        }

        val matchedFaireProductTokensByExternalId = transactor.callPrimaryReadOnly { session ->
            BrandProductOptionMatchQueries.findMatchedFaireProductTokensByPosOptionExternalId(
                session = session,
                brandLinkId = linkScoping.brandLinkId,
                posOptionExternalIds = searchResults.map { it.pos_product_option_external_id!! },
            )
        }

        val sortedSearchResults = searchResults
            .asSequence()
            .map { variation ->
                variation.copy(
                    is_already_matched = variation.pos_product_option_external_id in alreadyMatchedItemVariations,
                    matchedFaireProductTokens = matchedFaireProductTokensByExternalId[variation.pos_product_option_external_id]
                        .orEmpty()
                        .map { token -> token.id },
                )
            }
            .sortedWith(compareBy({ it.is_already_matched }, { it.pos_product_external_id }))
            .toList()

        return RetailerPosMatchSearchResponse(sortedSearchResults)
    }
}
