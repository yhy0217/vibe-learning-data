package com.faire.catalogs.false_oos.endpoint

import com.faire.api.ApiException.Companion.forbidden
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.false_oos.service.FalseOosDetectionService
import com.faire.catalogs.false_oos.service.FalseOosDetectionService.FalseOosDetectionResult
import com.faire.catalogs.false_oos.service.FalseOosDetectionService.InventorySource
import com.faire.catalogs.false_oos.service.FalseOosInventoryDataLoader
import com.faire.catalogs.proto.GetFalseOosBannerResponse
import com.faire.catalogs.proto.GetFalseOosBannerResponse.FalseOosInventorySource
import com.faire.catalogs.proto.GetFalseOosBannerResponse.FalseOosTopProduct
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

/**
 * `GET /api/catalogs/brand/false-oos/banner`.
 *
 * Returns whether the false-OOS banner should be shown to the authenticated brand and, if so, the
 * detection result needed to render it.
 *
 * Authentication: the caller must have a valid maker session. The brand token is sourced from the
 * session — `brandOrEditAsBrandToken` so maker-editor sessions editing as a brand work too — never
 * from the request (see IDOR rules in the `endpoints` skill). `@RequiredCapabilities` gates the
 * endpoint on catalog-read access, matching other maker-facing catalog read endpoints (e.g.
 * `GetOptionInventoriesAction`).
 *
 * Detection itself is delegated to [FalseOosDetectionService.detectFalseOos], which short-circuits
 * for brands in the [com.faire.catalogs.settings.FalseOosNudgeSetting.FALSE_OOS_NUDGE_XP_260325]
 * control group and never makes downstream RPCs or DB reads in that case.
 */
@Singleton
@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
internal class FalseOosBannerAction @Inject internal constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val falseOosDetectionService: FalseOosDetectionService,
    private val inventoryDataLoader: FalseOosInventoryDataLoader,
) : WebAction {
    @Get("/api/catalogs/brand/false-oos/banner")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR, UserRole.CUSTOMER_SUPPORT])
    @RequiredCapabilities([CapabilityEnum.READ_CATALOG_PRODUCTS])
    @EndpointPriority(Priority.NORMAL)
    fun getBanner(): GetFalseOosBannerResponse {
        val brandToken = sessionDataProvider.getOrThrow().brandOrEditAsBrandToken ?: throw forbidden()
        val result = falseOosDetectionService.detectFalseOos(brandToken)
        // Resolve the thumbnail for the single featured option only (detection results are cached
        // without images; the banner shows one product, so this is at most one option lookup).
        val topImageUrl = result.topProduct?.let { top ->
            inventoryDataLoader.loadInventoryByProductOptionToken(listOf(top.productOptionToken))[top.productOptionToken]
                ?.imageUrl
        }
        return result.toResponse(topImageUrl)
    }
}

private fun FalseOosDetectionResult.toResponse(topImageUrl: String?): GetFalseOosBannerResponse {
    if (!shouldShowBanner) {
        // Control group / ineligible brands return only `shouldShowBanner = false` with no
        // other fields populated.
        return GetFalseOosBannerResponse(shouldShowBanner = false)
    }
    // `FalseOosDetectionService.buildResult` co-sets `shouldShowBanner` from `topProduct != null`,
    // so by the time we're here both `topProduct` and `inventorySource` are guaranteed to be set.
    // Assert the invariant so a misrouted code path can't silently emit a banner with no detail
    // fields attached.
    val topProduct = requireNotNull(topProduct) { "shouldShowBanner=true requires non-null topProduct" }
    val inventorySource = requireNotNull(inventorySource) { "shouldShowBanner=true requires non-null inventorySource" }
    return GetFalseOosBannerResponse(
        shouldShowBanner = true,
        falseOosCount = falseOosCount,
        topProduct = FalseOosTopProduct(
            productToken = topProduct.productToken.id,
            productOptionToken = topProduct.productOptionToken.id,
            productName = topProduct.productName,
            productOptionName = topProduct.productOptionName,
            imageUrl = topImageUrl,
        ),
        inventorySource = inventorySource.toProto(),
    )
}

private fun InventorySource.toProto(): FalseOosInventorySource = when (this) {
    InventorySource.SHOPIFY -> FalseOosInventorySource.SHOPIFY
    InventorySource.CATALOG_CONNECT -> FalseOosInventorySource.CATALOG_CONNECT
}
