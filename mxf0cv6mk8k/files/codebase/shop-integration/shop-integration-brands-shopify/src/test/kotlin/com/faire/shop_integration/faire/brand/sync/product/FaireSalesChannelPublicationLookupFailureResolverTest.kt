package com.faire.shop_integration.faire.brand.sync.product

import com.expediagroup.graphql.client.types.GraphQLClientError
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.client.ApiFailure
import com.faire.shop_integration.client.ApiFailureException
import com.faire.shop_integration.client.ApiFailureReason
import com.faire.shop_integration.syncpos.shopify.client.GraphQLError
import com.faire.shop_integration.syncpos.shopify.client.ShopifyGraphQLClient.ErrorExtensionCodes
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_STATUS_SYNC)
internal class FaireSalesChannelPublicationLookupFailureResolverTest {
    @Test
    fun `skips when access is denied for the read_publications scope`() {
        val result = FaireSalesChannelPublicationLookupFailureResolver.resolve(
            accessDeniedGraphQLError(requiredAccess = "`read_publications` access scope."),
        )

        assertThat(result).isNotNull()
        assertThat(result!!.state).isEqualTo(RunState.SKIPPED)
        assertThat(result.message).isEqualTo("Access denied for getting Faire Sales Channel publication")
    }

    @Test
    fun `returns null when the GraphQL error is access denied for an unrelated scope`() {
        val result = FaireSalesChannelPublicationLookupFailureResolver.resolve(
            accessDeniedGraphQLError(requiredAccess = "`read_metaobjects` access scope."),
        )

        assertThat(result).isNull()
    }

    @Test
    fun `returns null when the GraphQL error is not access denied`() {
        val result = FaireSalesChannelPublicationLookupFailureResolver.resolve(
            graphQLError(message = "Throttled", extensions = mapOf("code" to ErrorExtensionCodes.THROTTLED.name)),
        )

        assertThat(result).isNull()
    }

    @Test
    fun `skips when the publication lookup returns a 404`() {
        val result = FaireSalesChannelPublicationLookupFailureResolver.resolve(apiFailureException(httpCode = 404))

        assertThat(result).isNotNull()
        assertThat(result!!.state).isEqualTo(RunState.SKIPPED)
        assertThat(result.message).isEqualTo("Faire Sales Channel publication not found")
    }

    @Test
    fun `returns null when the api failure is not a 404`() {
        val result = FaireSalesChannelPublicationLookupFailureResolver.resolve(apiFailureException(httpCode = 500))

        assertThat(result).isNull()
    }

    @Test
    fun `returns null for exceptions it does not recognize`() {
        val result = FaireSalesChannelPublicationLookupFailureResolver.resolve(IllegalStateException("boom"))

        assertThat(result).isNull()
    }

    private fun accessDeniedGraphQLError(requiredAccess: String): GraphQLError {
        return graphQLError(
            message = "Access denied for publications field.",
            extensions = mapOf(
                "code" to ErrorExtensionCodes.ACCESS_DENIED.name,
                "requiredAccess" to requiredAccess,
            ),
        )
    }

    private fun graphQLError(message: String, extensions: Map<String, Any?>?): GraphQLError {
        return GraphQLError(
            errors = listOf(
                object : GraphQLClientError {
                    override val message: String = message
                    override val extensions: Map<String, Any?>? = extensions
                },
            ),
        )
    }

    private fun apiFailureException(httpCode: Int): ApiFailureException {
        return ApiFailureException(
            ApiFailure(
                reason = ApiFailureReason.INTERNAL_SERVER_ERROR,
                httpCode = httpCode,
            ),
        )
    }
}
