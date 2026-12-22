package com.faire.catalogs.products.endpoint

import com.faire.api.Docs
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.products.service.BrandProductReadService
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.product.health_metrics.ProductsInfraHealthMetadataRecording.MetadataComputer
import com.faire.product.health_metrics.ProductsInfraHealthMetadataRecording.MetadataComputer.Companion.map
import com.faire.product.health_metrics.RecordProductsInfraHealthMetadata
import com.faire.proto.data.UserRole
import com.faire.proto.languages.Language
import com.faire.proto.products.GetProductResponse
import com.faire.testing.OpenForTesting
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.PathParam
import misk.web.QueryParam
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

/**
 * This is the API brands call to load information for a Product (e.g. from the web brand portal).
 * Note this is different from [GetProductAction], which is intended for non-brands.
 *
 * Ported from [BrandProductsApi].getProduct.
 */
@Singleton
@TagProductArea(ProductArea.PRODUCTS_API)
@OpenForTesting
internal class GetBrandProductAction @Inject constructor(
    private val brandProductReadService: BrandProductReadService,
) : WebAction {
    @Docs(
        """
    The endpoint to be used by the brand portal to allow for editing a product. Migrated from /api/product/{token} to
    separate the responsibilities.
      """,
    )
    @Get("/api/catalogs/brand/products/{product_token}")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR])
    @RequiredCapabilities([CapabilityEnum.READ_CATALOG_PRODUCTS])
    @RecordProductsInfraHealthMetadata(
        request = MetadataComputer.Ignore::class,
        response = GetProductResponseMetadataComputer::class,
    )
    fun getProduct(
        // The token of the product to retrieve. Required
        @PathParam("product_token") productToken: String,
        // Whether to include inactive prepacks in the prepack list. By default, only active prepacks are included.
        @QueryParam("include_inactive_prepacks") includeInactivePrepacks: Boolean = false,
        @QueryParam("override_language") overrideLanguage: Language?,
        @QueryParam("include_translation_overrides") includeTranslationOverrides: Boolean = false,
    ): GetProductResponse {
        return brandProductReadService.getBrandProduct(
            productToken = productToken.toToken(),
            includeInactivePrepacks = includeInactivePrepacks,
            overrideLanguage = overrideLanguage,
            includeTranslationOverrides = includeTranslationOverrides,
        ).let { data ->
            GetProductResponse(
                product = data.product,
                userTranslatedProductName = data.userTranslatedProductName,
                userTranslatedProductDescription = data.userTranslatedProductDescription,
                userTranslatedProductMadeIn = data.userTranslatedProductMadeIn,
                prePacks = data.prePacks.associateBy { it.token!! },
                swatchPromotionBannerDismissed = data.swatchPromotionBannerDismissed,
            )
        }
    }

    internal object GetProductResponseMetadataComputer :
        MetadataComputer<GetProductResponse> by MetadataComputer.Product.map({ it.product })
}
