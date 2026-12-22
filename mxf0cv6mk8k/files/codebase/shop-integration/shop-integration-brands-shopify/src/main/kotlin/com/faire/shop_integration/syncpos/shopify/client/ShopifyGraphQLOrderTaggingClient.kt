package com.faire.shop_integration.syncpos.shopify.client

import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.syncpos.PosCredentials
import com.graphql.client.shopify.generated.AddTags
import com.graphql.client.shopify.generated.RemoveTags
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.FAIRESYNC_INTEGRATION_SHOPIFY)

@Singleton
internal class ShopifyGraphQLOrderTaggingClient @Inject internal constructor(
    private val shopifyGraphQLClient: ShopifyGraphQLClient,
) {
    fun addTag(posCredentials: PosCredentials, orderExternalId: String, tag: String) {
        val gid = ShopifyGid.toGidString(ShopifyGid.Type.ORDER, orderExternalId)
        try {
            val result = shopifyGraphQLClient.execute(
                posCredentials = posCredentials,
                query = AddTags(
                    variables = AddTags.Variables(
                        id = gid,
                        tags = listOf(tag),
                    ),
                ),
            )
            val userErrors = result.tagsAdd?.userErrors
            if (!userErrors.isNullOrEmpty()) {
                val orderNotFound = userErrors.any { it.message == "Order does not exist" }
                if (orderNotFound) {
                    logger.warn(
                        message = "tagsAdd skipped — Shopify order does not exist",
                        metadata = mapOf(
                            "orderExternalId" to orderExternalId,
                            "tag" to tag,
                        ),
                    )
                    return
                }
                logger.warn(
                    message = "tagsAdd userErrors",
                    metadata = mapOf(
                        "orderExternalId" to orderExternalId,
                        "tag" to tag,
                        "userErrors" to userErrors.toString(),
                    ),
                )
                throw IllegalStateException("tagsAdd returned userErrors: $userErrors")
            }
        } catch (e: Exception) {
            logger.warn(
                throwable = e,
                message = "Failed to add tag to order",
                metadata = mapOf(
                    "orderExternalId" to orderExternalId,
                    "tag" to tag,
                ),
            )
            throw e
        }
    }

    fun removeTag(posCredentials: PosCredentials, orderExternalId: String, tag: String) {
        val gid = ShopifyGid.toGidString(ShopifyGid.Type.ORDER, orderExternalId)
        try {
            val result = shopifyGraphQLClient.execute(
                posCredentials = posCredentials,
                query = RemoveTags(
                    variables = RemoveTags.Variables(
                        id = gid,
                        tags = listOf(tag),
                    ),
                ),
            )
            val userErrors = result.tagsRemove?.userErrors
            if (!userErrors.isNullOrEmpty()) {
                val orderNotFound = userErrors.any { it.message == "Order does not exist" }
                if (orderNotFound) {
                    logger.warn(
                        message = "tagsRemove skipped — Shopify order does not exist",
                        metadata = mapOf(
                            "orderExternalId" to orderExternalId,
                            "tag" to tag,
                        ),
                    )
                    return
                }
                logger.warn(
                    message = "tagsRemove userErrors",
                    metadata = mapOf(
                        "orderExternalId" to orderExternalId,
                        "tag" to tag,
                        "userErrors" to userErrors.toString(),
                    ),
                )
                throw IllegalStateException("tagsRemove returned userErrors: $userErrors")
            }
        } catch (e: Exception) {
            logger.warn(
                throwable = e,
                message = "Failed to remove tag from order",
                metadata = mapOf(
                    "orderExternalId" to orderExternalId,
                    "tag" to tag,
                ),
            )
            throw e
        }
    }
}
