package com.faire.shop_integration.faire.brand.sync.product

import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.client.ApiFailureException
import com.faire.shop_integration.shopify.ShopifyAccessScopes.READ_PUBLICATIONS
import com.faire.shop_integration.syncpos.shopify.client.GraphQLError
import com.faire.shop_integration.syncpos.shopify.client.ShopifyMissingAccessScopeResolver
import org.eclipse.jetty.http.HttpStatus.NOT_FOUND_404

/**
 * Classifies a failure raised while looking up the Faire Sales Channel publication into the
 * [JobRun] the handler should return, or null when the exception should be rethrown unhandled.
 */
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_STATUS_SYNC)
internal object FaireSalesChannelPublicationLookupFailureResolver {
    fun resolve(exception: Exception): JobRun? {
        return when (exception) {
            is GraphQLError -> resolveGraphQLError(exception)
            is ApiFailureException -> resolveApiFailureException(exception)
            else -> null
        }
    }

    private fun resolveGraphQLError(exception: GraphQLError): JobRun? {
        if (READ_PUBLICATIONS !in ShopifyMissingAccessScopeResolver.getMissingAccessScopes(exception)) return null

        return JobRun.skip("Access denied for getting Faire Sales Channel publication")
    }

    private fun resolveApiFailureException(exception: ApiFailureException): JobRun? {
        if (exception.failure.httpCode != NOT_FOUND_404) return null

        return JobRun.skip("Faire Sales Channel publication not found")
    }
}
