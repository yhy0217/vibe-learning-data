package com.faire.catalogs.brand_product_tags.endpoint

import com.faire.api.common.toValidatedToken
import com.faire.api.requireRequest
import com.faire.api.requireRequestNotNull
import com.faire.catalogs.brand_product_tags.service.BrandProductTagCountValidator
import com.faire.catalogs.brand_product_tags.service.BrandProductTagManager
import com.faire.catalogs.proto.CatalogsRPCServiceSetProductTagsBlockingServer
import com.faire.catalogs.proto.SetProductTagsRequest
import com.faire.catalogs.proto.SetProductTagsResponse
import com.faire.catalogs.settings.BrandProductTagSettings.MAX_BRAND_PRODUCT_TAGS_PER_PRODUCT
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.containsDuplicates
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@TagProductArea(ProductArea.BRAND_PRODUCT_TAGS)
internal class SetProductTagsRPCAction @Inject constructor(
    private val brandProductTagManager: BrandProductTagManager,
    private val settings: Settings,
) : WebAction, CatalogsRPCServiceSetProductTagsBlockingServer {
    @BackendAccess
    @LogRequest
    override fun SetProductTags(request: SetProductTagsRequest): SetProductTagsResponse {
        val brandToken = requireRequestNotNull(request.brandToken?.toValidatedToken<BRAND>()) {
            "brandToken"
        }
        val productToken = requireRequestNotNull(request.productToken?.toValidatedToken<PRODUCT>()) {
            "productToken"
        }
        validateTagNames(
            tagNames = request.tagNames,
            maxTagsPerProduct = settings.get(MAX_BRAND_PRODUCT_TAGS_PER_PRODUCT),
        )

        brandProductTagManager.setBrandProductTags(
            productToken = productToken,
            brandToken = brandToken,
            tagNames = request.tagNames,
        )
        return SetProductTagsResponse()
    }

    companion object {
        internal fun validateTagNames(tagNames: List<String>, maxTagsPerProduct: Int) {
            requireRequest(!tagNames.containsDuplicates { it.lowercase() }) {
                "Cannot specify duplicate tags"
            }
            BrandProductTagCountValidator.requireWithinLimit(tagNames, maxTagsPerProduct)
        }
    }
}
