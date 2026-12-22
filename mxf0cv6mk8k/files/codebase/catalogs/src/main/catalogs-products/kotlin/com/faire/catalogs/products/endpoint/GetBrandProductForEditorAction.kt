package com.faire.catalogs.products.endpoint

import com.faire.api.Docs
import com.faire.api.common.toValidatedRequiredToken
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.inventory.api.quantitiesByInventoryLocationToken
import com.faire.catalogs.products.service.BrandProductReadService
import com.faire.catalogs.proto.CatalogsRPCServiceMigratingApisGetBrandProductBlockingServer
import com.faire.catalogs.proto.GetBrandProductRequest
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.toBrandProduct
import com.faire.core.session.UserSession
import com.faire.misk.authentication.BackendAccess
import com.faire.product.health_metrics.ProductsInfraHealthMetadataRecording.MetadataComputer
import com.faire.product.health_metrics.ProductsInfraHealthMetadataRecording.MetadataComputer.Companion.summedCollectionOf
import com.faire.product.health_metrics.RecordProductsInfraHealthMetadata
import com.faire.proto.data.ProductOptionLocationInventoryQuantities
import com.faire.proto.data.UserRole
import com.faire.proto.languages.Language
import com.faire.proto.products.GetBrandProductResponse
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
 * This API returns a lean proto for the Product Editor
 *
 * Replaces [GetBrandProductAction]
 */
@Singleton
@TagProductArea(ProductArea.PRODUCTS_API)
@OpenForTesting
internal class GetBrandProductForEditorAction @Inject constructor(
    private val brandProductReadService: BrandProductReadService,
) : WebAction, CatalogsRPCServiceMigratingApisGetBrandProductBlockingServer {
    @Docs(
        """
    The endpoint to be used by the brand portal to allow for editing a product. Migrated from /api/product/{token} to
    separate the responsibilities.
      """,
    )
    @Get("/api/catalogs/v2/brand/products/{product_token}")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR])
    @RequiredCapabilities([CapabilityEnum.READ_CATALOG_PRODUCTS])
    @RecordProductsInfraHealthMetadata(
        request = MetadataComputer.Ignore::class,
        response = GetBrandProductResponseMetadataComputer::class,
    )
    fun getProduct(
        // The token of the product to retrieve. Required
        @PathParam("product_token") productToken: String,
        // Whether to include inactive prepacks in the prepack list. By default, only active prepacks are included.
        @QueryParam("include_inactive_prepacks") includeInactivePrepacks: Boolean?,
        @QueryParam("override_language") overrideLanguage: Language?,
        @QueryParam("include_translation_overrides") includeTranslationOverrides: Boolean?,
    ): GetBrandProductResponse {
        return GetBrandProduct(
            GetBrandProductRequest(
                productToken = productToken,
                includeInactivePrepacks = includeInactivePrepacks,
                overrideLanguage = overrideLanguage,
                includeTranslationOverrides = includeTranslationOverrides,
            ),
        )
    }

    internal object GetBrandProductResponseMetadataComputer :
        MetadataComputer<GetBrandProductResponse> by
        MetadataComputer.BrandProduct.summedCollectionOf({ it.products.values })

    @BackendAccess
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR])
    @RequiredCapabilities([CapabilityEnum.READ_CATALOG_PRODUCTS])
    @LogRequest
    override fun GetBrandProduct(request: GetBrandProductRequest): GetBrandProductResponse {
        return brandProductReadService.getBrandProductForEditor(
            productToken = request.productToken.toValidatedRequiredToken<PRODUCT>(),
            includeInactivePrepacks = request.includeInactivePrepacks ?: false,
            overrideLanguage = request.overrideLanguage,
            includeTranslationOverrides = request.includeTranslationOverrides ?: false,
        ).let { result ->
            val multiLocationInventory = result.multiLocationInventory
            GetBrandProductResponse(
                products = mapOf(result.data.product.token!! to result.data.product.toBrandProduct()),
                productTaxConfigurations = result.data.taxConfigurations,
                collections = result.data.prePacks.associateBy { it.token!! },
                swatchPromotionBannerDismissed = result.data.swatchPromotionBannerDismissed,
                productOptionInventoryQuantities = result.data.productOptionInventoryQuantities,
                signals = result.signals,
                inventoryLocations = multiLocationInventory?.inventoryLocations ?: listOf(),
                productOptionLocationInventoryQuantities = if (multiLocationInventory != null) {
                    result.data.product.options
                        .mapNotNull { it.token?.toToken<PRODUCT_OPTION>() }
                        .associate { productOptionToken ->
                            productOptionToken.id to ProductOptionLocationInventoryQuantities(
                                quantitiesByInventoryLocationToken = multiLocationInventory.quantitiesByLocation
                                    .quantitiesByInventoryLocationToken(productOptionToken)
                                    .mapKeys { it.key.id },
                            )
                        }
                } else {
                    mapOf()
                },
            )
        }
    }
}
