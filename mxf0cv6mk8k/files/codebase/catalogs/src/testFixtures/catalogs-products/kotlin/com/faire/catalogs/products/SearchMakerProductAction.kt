@file:TagProductArea(ProductArea.PRODUCTS_API)

package com.faire.catalogs.products

import com.faire.catalogs.persistence.entities.DbCatalogProductTable
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.Product
import com.faire.proto.data.SearchMakerProductsResponse
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.PathParam
import misk.web.Post
import misk.web.QueryParam
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

/**
 * This is a test-only action used to simulate SearchApi.searchMakerProducts to make it easier to port tests from
 * backend.  Here in catalogs, it just fetches all products given a brand token and some basic filtering logic.
 */
@Singleton
@TagProductArea(ProductArea.TEST)
@OpenForTesting
internal class SearchMakerProductAction @Inject constructor(
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
) : WebAction {
    @Post("/test/get-products-for-brand/{brandToken}")
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.ALL])
    fun searchMakerProducts(
        @PathParam("brandToken") brandToken: String,
        @QueryParam("includeInactive") includeInactive: Boolean?,
    ): SearchMakerProductsResponse {
        val lifecycleStates = if (includeInactive == true) {
            Product.LifecycleState.entries.toSet() - Product.LifecycleState.SOFT_DELETED
        } else {
            setOf(Product.LifecycleState.PUBLISHED)
        }
        val products = transactor.callPrimaryReadOnly { session ->
            wireAdapter.toWire(
                session.createYawnCriteria(
                    DbCatalogProductTable,
                ) { products ->
                    addEq(products.brandToken, brandToken.toToken<BRAND>())
                    addIn(products.states.lifecycleState, lifecycleStates)
                }.list(),
            )
        }
        return SearchMakerProductsResponse(products = products)
    }
}
