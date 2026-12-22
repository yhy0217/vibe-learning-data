package com.faire.catalogs.category.endpoint

import com.faire.api.common.toValidatedToken
import com.faire.api.requireRequestNotNull
import com.faire.catalogs.products.service.LinkProductCategoryTreeNodeHelper
import com.faire.catalogs.proto.CatalogsRPCServiceResetCategoryTreeNodeProductLinksBlockingServer
import com.faire.catalogs.proto.ResetCategoryTreeNodeProductLinksRequest
import com.faire.catalogs.proto.ResetCategoryTreeNodeProductLinksResponse
import com.faire.common.TokenType.CATEGORY_TREE_NODE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.mapToSet
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@TagProductArea(ProductArea.NAVIGATION_INFRASTRUCTURE)
@Singleton
internal class ResetCategoryTreeNodeProductLinksAction @Inject constructor(
    private val linkProductCategoryTreeNodeHelper: LinkProductCategoryTreeNodeHelper,
) : WebAction,
    CatalogsRPCServiceResetCategoryTreeNodeProductLinksBlockingServer {

    @BackendAccess
    @LogRequest
    override fun ResetCategoryTreeNodeProductLinks(
        request: ResetCategoryTreeNodeProductLinksRequest,
    ): ResetCategoryTreeNodeProductLinksResponse {
        val productToken = requireRequestNotNull(request.productToken?.toValidatedToken<PRODUCT>()) {
            "productToken"
        }

        val taxonomyTypeToken = request.taxonomyTypeToken?.toValidatedToken<TAXONOMY_TYPE>()

        val categoryTreeNodeTokens = request.categoryTreeNodeTokens.mapToSet {
            it.toValidatedToken<CATEGORY_TREE_NODE>()
        }

        linkProductCategoryTreeNodeHelper.resetCategoryTreeNodeProductLinks(
            productToken = productToken,
            taxonomyTypeToken = taxonomyTypeToken,
            categoryTreeNodeTokens = categoryTreeNodeTokens,
        )

        return ResetCategoryTreeNodeProductLinksResponse()
    }
}
