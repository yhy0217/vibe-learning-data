package com.faire.catalogs.taxonomy.endpoint

import com.faire.api.requireRequestNotNull
import com.faire.catalogs.proto.CatalogsRPCServiceUpdateProductTaxonomyAttributeValuesBlockingServer
import com.faire.catalogs.proto.UpdateProductTaxonomyAttributeValuesRequest
import com.faire.catalogs.proto.UpdateProductTaxonomyAttributeValuesResponse
import com.faire.catalogs.taxonomy.service.ProductTaxonomyConstrainedAttributesLinker
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE_VALUE
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.persistence.Transactor
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

/**
 * RPC action to update taxonomy attribute values for a product.
 *
 * Part of FD-265391 - Converting UpdateProductTaxonomyAttributeValuesEventConsumer to RPC.
 */
@Singleton
@TagProductArea(ProductArea.TAXONOMY)
@OpenForTesting
internal class UpdateProductTaxonomyAttributeValuesRPCAction @Inject constructor(
    private val transactor: Transactor,
    private val productTaxonomyConstrainedAttributesLinker: ProductTaxonomyConstrainedAttributesLinker,
) : WebAction, CatalogsRPCServiceUpdateProductTaxonomyAttributeValuesBlockingServer {

    /**
     * Updates taxonomy attribute values for a product.
     *
     * This RPC replaces the event-driven UpdateProductTaxonomyAttributeValuesEventConsumer
     * with synchronous RPC-based updates. It validates and links the specified attribute
     * values to the product, unlinking any previous values from the same source.
     *
     * @param request Contains product_token, attribute_value_tokens, and source
     * @return Empty response on success; throws exceptions on validation failures
     */
    @BackendAccess
    @LogRequest
    override fun UpdateProductTaxonomyAttributeValues(
        request: UpdateProductTaxonomyAttributeValuesRequest,
    ): UpdateProductTaxonomyAttributeValuesResponse {
        // Parse and convert request fields to domain types
        val productToken = requireRequestNotNull(request.productToken?.toToken<PRODUCT>()) { "productToken" }
        val attributeValueTokens = request.attributeValueTokens.mapToSet { it.toToken<TAXONOMY_ATTRIBUTE_VALUE>() }
        val source = requireRequestNotNull(request.source) { "source" }

        // Execute business logic in transaction
        transactor.callPrimary { session ->
            productTaxonomyConstrainedAttributesLinker.updateProductAttributeValuesInSession(
                session = session,
                productToken = productToken,
                attributeValueTokens = attributeValueTokens,
                source = source,
            )
        }

        return UpdateProductTaxonomyAttributeValuesResponse()
    }
}
