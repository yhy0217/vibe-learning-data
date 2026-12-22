package com.faire.catalogs.false_oos.endpoint

import com.faire.api.ApiException.Companion.forbidden
import com.faire.api.common.toValidatedRequiredToken
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.false_oos.service.FalseOosDetectionService
import com.faire.catalogs.false_oos.service.FalseOosInventoryDataLoader
import com.faire.common.TokenType.BRAND
import com.faire.core.EncodedCursor
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole
import com.faire.proto.products.false_oos.FalseOosProduct
import com.faire.proto.products.false_oos.GetFalseOosProductsResponse
import com.faire.testing.OpenForTesting
import com.faire.webserver.ExtraMediaTypes
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.PathParam
import misk.web.QueryParam
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

private const val DEFAULT_LIMIT = 50
private const val MAX_LIMIT = 200

/**
 * `GET /false-oos/products` — cursor-paginated list of false-OOS product options for the review modal.
 *
 * On cache hit, reads the ranked false-OOS list from the same Redis cache populated by
 * [FalseOosDetectionService] (TTL keyed by brand token; 3h prod, 1min staging). On cache miss, the underlying loading
 * cache triggers a full detection run and the result is cached so subsequent pages do not re-run
 * detection.
 *
 * Each returned [FalseOosProduct] carries its `onHandInventory` and `committedInventory`, summed across
 * inventory locations. It also carries the parent
 * product's `minOrderQuantity` and `unitMultiplier` so the UI can explain why a low-stock option is still
 * flagged (an option counts as in stock only once available units reach `max(minOrderQuantity, unitMultiplier)`).
 *
 * Brands with Shopify auto-sync enabled are ineligible for the review modal (Shopify already keeps
 * inventory in sync) and receive HTTP 403.
 *
 * Pagination is cursor-based: the cursor is an opaque offset into the cached, GMV-sorted list. Clients
 * pass the previous response's `nextCursor` back as the `cursor` query param to fetch the next page.
 *
 * Banner detection caching and analytics event firing are out of scope; both ship separately.
 */
@Singleton
@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
@OpenForTesting
internal class FalseOosProductsAction @Inject internal constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val falseOosDetectionService: FalseOosDetectionService,
    private val inventoryDataLoader: FalseOosInventoryDataLoader,
    private val gson: Gson,
) : WebAction {
    @Get("/api/catalogs/brand/{brand_token}/false-oos/products")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR, UserRole.CUSTOMER_SUPPORT])
    @RequiredCapabilities([CapabilityEnum.READ_CATALOG_PRODUCTS])
    @EndpointPriority(Priority.NORMAL)
    fun getFalseOosProducts(
        @PathParam("brand_token") brandTokenString: String,
        @QueryParam("cursor") cursor: String?,
        @QueryParam("limit") requestLimit: Int?,
    ): GetFalseOosProductsResponse {
        val brandToken = brandTokenString.toValidatedRequiredToken<BRAND>()
        if (!sessionDataProvider.getOrThrow().isUserOf(brandToken)) throw forbidden()

        val result = falseOosDetectionService.detectFalseOos(brandToken)
        if (result.isAutoSyncIneligible == true) {
            // Shopify auto-sync brands have inventory continuously synced; the review modal is gated off.
            throw forbidden("Brand has Shopify auto-sync enabled and is ineligible for false-OOS review.")
        }

        val limit = (requestLimit ?: DEFAULT_LIMIT).coerceIn(1, MAX_LIMIT)
        val falseOosProducts = result.falseOosProducts.orEmpty()
        // Clamp the decoded offset to the list size before adding limit so a tampered/stale cursor near
        // Int.MAX_VALUE can't overflow `offset + limit` into a negative `pageEnd`.
        val offset = decodeCursor(cursor).coerceAtMost(falseOosProducts.size)

        val pageEnd = (offset + limit).coerceAtMost(falseOosProducts.size)
        val page = if (offset >= falseOosProducts.size) listOf() else falseOosProducts.subList(offset, pageEnd)

        val inventoryByOptionToken = inventoryDataLoader.loadInventoryByProductOptionToken(
            page.map { it.productOptionToken },
        )

        val productProtos = page.map { oosProduct ->
            val inventory = inventoryByOptionToken[oosProduct.productOptionToken]
            FalseOosProduct(
                productToken = oosProduct.productToken.id,
                productOptionToken = oosProduct.productOptionToken.id,
                productName = oosProduct.productName,
                productOptionName = oosProduct.productOptionName,
                last180DGmv = oosProduct.last180DGmv,
                onHandInventory = inventory?.onHandInventory,
                committedInventory = inventory?.committedInventory,
                imageUrl = inventory?.imageUrl,
                minOrderQuantity = inventory?.minOrderQuantity,
                unitMultiplier = inventory?.unitMultiplier,
            )
        }

        val nextCursor = if (pageEnd < falseOosProducts.size) {
            EncodedCursor.encode(gson, FalseOosProductsCursor(offset = pageEnd)).value
        } else {
            null
        }

        return GetFalseOosProductsResponse(
            brandToken = brandToken.id,
            products = productProtos,
            nextCursor = nextCursor,
            totalResults = falseOosProducts.size,
        )
    }

    private fun decodeCursor(raw: String?): Int {
        if (raw.isNullOrBlank()) return 0
        return runCatching { EncodedCursor(raw).decode<FalseOosProductsCursor>(gson).offset }
            .getOrNull()
            ?.coerceAtLeast(0)
            ?: 0
    }

    private data class FalseOosProductsCursor(val offset: Int)
}
