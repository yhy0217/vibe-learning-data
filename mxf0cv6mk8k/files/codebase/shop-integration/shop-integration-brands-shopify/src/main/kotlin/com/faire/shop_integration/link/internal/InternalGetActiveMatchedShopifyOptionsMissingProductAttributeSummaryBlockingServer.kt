package com.faire.shop_integration.link.internal

import com.faire.api.common.isTokenOf
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.misk.authentication.CatalogsAccess
import com.faire.persistence.Transactor
import com.faire.retailers.pos.internal.ActiveMatchedShopifyOptionsMissingProductAttributeSummary
import com.faire.retailers.pos.internal.GetActiveMatchedShopifyOptionsMissingProductAttributeSummaryRequest
import com.faire.retailers.pos.internal.GetActiveMatchedShopifyOptionsMissingProductAttributeSummaryRequest.ProductAttribute
import com.faire.retailers.pos.internal.GetActiveMatchedShopifyOptionsMissingProductAttributeSummaryResponse
import com.faire.retailers.pos.internal.RetailersPosInternalGetActiveMatchedShopifyOptionsMissingProductAttributeSummaryBlockingServer
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.faire.brand.sync.content_sync.ContentSyncField
import com.faire.shop_integration.faire.brand.sync.content_sync.toContentSyncSettings
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.pos.shopify.ShopifyAdminUrl.SHOPIFY_ADMIN_URL
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.exceptions.BadRequestException
import misk.web.actions.WebAction

private const val PRODUCT_ATTRIBUTE_URL_DELIMITER = "%2C"
private val PRODUCT_ATTRIBUTE_TO_URL_STRING: Map<ProductAttribute, String> = mapOf(
    ProductAttribute.GTIN to "variants.barcode",
    ProductAttribute.WEIGHT to "variants.weight",
    ProductAttribute.COUNTRY_OF_ORIGIN to "variants.country_code_of_origin",
    ProductAttribute.PRODUCT_ATTRIBUTE_UNKNOWN to "",
)

@Singleton
@TagProductArea(ProductArea.FAIRE_PLUS)
internal class InternalGetActiveMatchedShopifyOptionsMissingProductAttributeSummaryBlockingServer @Inject constructor(
    private val transactor: Transactor,
) : WebAction, RetailersPosInternalGetActiveMatchedShopifyOptionsMissingProductAttributeSummaryBlockingServer {

    @BackendAccess
    @CatalogsAccess
    @LogRequest
    override fun GetActiveMatchedShopifyOptionsMissingProductAttributeSummary(
        request: GetActiveMatchedShopifyOptionsMissingProductAttributeSummaryRequest,
    ): GetActiveMatchedShopifyOptionsMissingProductAttributeSummaryResponse {
        // Validate the brand token
        if (request.brandToken == null) {
            throw BadRequestException("Brand token is required")
        } else if (!request.brandToken.isTokenOf(BRAND)) {
            throw BadRequestException("Brand token is not in a valid format -> ${request.brandToken}")
        }
        val brandToken = (request.brandToken!!).toToken<BRAND>()

        // Validate the product attributes we are checking
        if (request.productAttributesToCheck.isEmpty()) {
            throw BadRequestException("Need to provide at least one product attribute")
        }
        val productAttributesToCheck = request.productAttributesToCheck

        // Check if content sync is enabled for the requested attributes.
        // If not, then we can return early since the caller (UPM+ Pod) won't need the product option count.
        val isContentSyncEnabled = transactor.callReplicaReadOnly { readSession ->
            val brandLink = BrandLinkQueries.findActiveByBrandToken(readSession, brandToken)
            brandLink?.isContentSyncEnabledForProductAttributes(productAttributesToCheck) ?: false
        }

        if (!isContentSyncEnabled) {
            return GetActiveMatchedShopifyOptionsMissingProductAttributeSummaryResponse(
                ActiveMatchedShopifyOptionsMissingProductAttributeSummary(
                    isContentSyncEnabled = false,
                    numOfProductOptionsMissingAttributes = null,
                    shopifyBulkProductEditLink = null,
                ),
            )
        }

        // Content sync is enabled. Fetch the num of product option tokens for active Shopify matched products missing at least one
        // of the attributes defined in productAttributesToCheck
        val numOfProductOptionsMissingAttributes = transactor.callReplicaReadOnly { readSession ->
            BrandProductOptionMatchQueries
                .countActiveShopifyMatchedProductOptionsMissingAttributesByBrandToken(readSession, brandToken, productAttributesToCheck)
        }

        if (numOfProductOptionsMissingAttributes == 0L) {
            return GetActiveMatchedShopifyOptionsMissingProductAttributeSummaryResponse(
                ActiveMatchedShopifyOptionsMissingProductAttributeSummary(
                    isContentSyncEnabled = true,
                    numOfProductOptionsMissingAttributes = 0,
                    shopifyBulkProductEditLink = null,
                ),
            )
        }

        // If there is at least one product option missing attributes then we need to generate a link to the Shopify bulk product editor
        // for the specific Shopify store (merchant) linked to the Faire brand
        val merchantId = transactor.callReplicaReadOnly { readSession ->
            BrandLinkQueries.findActiveByBrandToken(readSession, brandToken)?.pos_link?.merchantId
        }

        val shopifyBulkProductEditorLink: String?
        if (merchantId == null) {
            shopifyBulkProductEditorLink = SHOPIFY_ADMIN_URL
        } else {
            var productAttributesToShow = ""

            for (productAttribute in productAttributesToCheck) {
                if (!PRODUCT_ATTRIBUTE_TO_URL_STRING.containsKey(productAttribute)) {
                    continue
                }
                productAttributesToShow += PRODUCT_ATTRIBUTE_TO_URL_STRING[productAttribute] + PRODUCT_ATTRIBUTE_URL_DELIMITER
            }

            shopifyBulkProductEditorLink =
                "$SHOPIFY_ADMIN_URL/store/$merchantId/bulk/product?edit=$productAttributesToShow"
        }

        return GetActiveMatchedShopifyOptionsMissingProductAttributeSummaryResponse(
            ActiveMatchedShopifyOptionsMissingProductAttributeSummary(
                isContentSyncEnabled = true,
                numOfProductOptionsMissingAttributes = numOfProductOptionsMissingAttributes,
                shopifyBulkProductEditLink = shopifyBulkProductEditorLink,
            ),
        )
    }
}

private fun DbBrandLink.isContentSyncEnabledForProductAttributes(
    productAttributesToCheck: List<ProductAttribute>,
): Boolean {
    val contentSyncSettings = toContentSyncSettings()
    return productAttributesToCheck.any { productAttribute ->
        productAttribute.toContentSyncField()?.let(contentSyncSettings::isEnabled) ?: false
    }
}

private fun ProductAttribute.toContentSyncField(): ContentSyncField? {
    return when (this) {
        ProductAttribute.GTIN -> ContentSyncField.UPC
        ProductAttribute.WEIGHT -> ContentSyncField.WEIGHT
        ProductAttribute.COUNTRY_OF_ORIGIN -> ContentSyncField.COUNTRY_OF_ORIGIN
        ProductAttribute.PRODUCT_ATTRIBUTE_UNKNOWN -> null
    }
}
