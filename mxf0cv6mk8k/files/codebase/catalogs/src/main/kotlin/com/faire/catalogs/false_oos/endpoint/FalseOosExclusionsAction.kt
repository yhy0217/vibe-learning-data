package com.faire.catalogs.false_oos.endpoint

import com.faire.api.ApiException.Companion.forbidden
import com.faire.api.common.toValidatedRequiredToken
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.false_oos.persistence.entities.FalseOosExclusionReason
import com.faire.catalogs.false_oos.persistence.queries.BrandProductOptionExclusionKey
import com.faire.catalogs.false_oos.service.FalseOosExclusionService
import com.faire.catalogs.proto.DeleteFalseOosExclusionsRequest
import com.faire.catalogs.proto.DeleteFalseOosExclusionsResponse
import com.faire.catalogs.proto.UpsertFalseOosExclusionsRequest
import com.faire.catalogs.proto.UpsertFalseOosExclusionsResponse
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.product.ProductOwnershipChecker
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import com.faire.validation.annotations.EnableInputValidation
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import com.faire.catalogs.proto.FalseOosExclusionReason as FalseOosExclusionReasonProto

/**
 * WebAction for false-OOS product-option exclusion endpoints.
 *
 * Exposes:
 *  - `POST /api/catalogs/false-oos/exclusions`        — upsert exclusion entries
 *  - `POST /api/catalogs/false-oos/exclusions/delete` — delete exclusion entries by product option
 *
 * The delete operation needs a request body (a list of product-option tokens) but Misk's `@Delete`
 * annotation does not support `@RequestBody`. We therefore expose the delete as `POST /…/delete`
 * while still satisfying the "DELETE /false-oos/exclusions" contract semantically.
 *
 * Both endpoints require an authenticated brand session and verify that the calling brand owns
 * each `productOptionToken` in the request. Business logic, including banner-cache invalidation,
 * is delegated to [FalseOosExclusionService].
 *
 * Both endpoints opt out of request-body logging via [DoNotLogRequest] because the upsert payload
 * carries brand-supplied free-form [reasonText] that must not be persisted to logs.
 */
@Singleton
@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
@OpenForTesting
internal class FalseOosExclusionsAction @Inject internal constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val productOwnershipChecker: ProductOwnershipChecker,
    private val falseOosExclusionService: FalseOosExclusionService,
) : WebAction {
    @Post("/api/catalogs/false-oos/exclusions")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR, UserRole.CUSTOMER_SUPPORT, UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.MANAGE_CATALOG_PRODUCTS])
    @EnableInputValidation
    @DoNotLogRequest
    fun upsertExclusions(
        @RequestBody request: UpsertFalseOosExclusionsRequest,
    ): UpsertFalseOosExclusionsResponse {
        val brandToken = requireBrandToken()
        // Dedupe by productOptionToken keeping the last entry, so a batch that repeats a token
        // only advances the exclusion-history/cadence once for that token (matching a single
        // dismissal). Last-write-wins lets clients send corrections in the same payload.
        val dedupedEntries = request.entries.associateBy { it.productOptionToken }.values.toList()
        val productOptionTokens = dedupedEntries.map {
            it.productOptionToken.toValidatedRequiredToken<PRODUCT_OPTION>()
        }
        if (productOptionTokens.isNotEmpty() &&
            !productOwnershipChecker.areProductOptionsOwnedByBrand(brandToken, productOptionTokens.toSet())
        ) {
            throw forbidden()
        }
        falseOosExclusionService.upsertExclusions(
            entries = dedupedEntries.mapIndexed { index, entry ->
                val reason = entry.reason.toDomain()
                FalseOosExclusionService.ExclusionEntry(
                    brandToken = brandToken,
                    productOptionToken = productOptionTokens[index],
                    reason = reason,
                    // Per the proto contract, `reasonText` is only meaningful when `reason == OTHER`.
                    // For any other reason (including the UNKNOWN/omitted → OUT_OF_STOCK default), drop
                    // brand-supplied text at the boundary so it cannot accidentally leak into the row.
                    reasonText = entry.reasonText?.takeIf { reason == FalseOosExclusionReason.OTHER },
                )
            },
        )
        return UpsertFalseOosExclusionsResponse()
    }

    @Post("/api/catalogs/false-oos/exclusions/delete")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR, UserRole.CUSTOMER_SUPPORT, UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.MANAGE_CATALOG_PRODUCTS])
    @EnableInputValidation
    @DoNotLogRequest
    fun deleteExclusions(
        @RequestBody request: DeleteFalseOosExclusionsRequest,
    ): DeleteFalseOosExclusionsResponse {
        val brandToken = requireBrandToken()
        val productOptionTokens = request.productOptionTokens.map {
            it.toValidatedRequiredToken<PRODUCT_OPTION>()
        }
        if (productOptionTokens.isNotEmpty() &&
            !productOwnershipChecker.areProductOptionsOwnedByBrand(brandToken, productOptionTokens.toSet())
        ) {
            throw forbidden()
        }
        falseOosExclusionService.deleteExclusions(
            keys = productOptionTokens.map { BrandProductOptionExclusionKey(brandToken, it) },
        )
        return DeleteFalseOosExclusionsResponse()
    }

    private fun requireBrandToken(): Token<BRAND> {
        val sessionData: SessionData = sessionDataProvider.getOrThrow()
        return sessionData.brandToken ?: sessionData.editingAsBrandToken ?: throw forbidden()
    }
}

/**
 * Map a wire [FalseOosExclusionReasonProto] enum value to the domain [FalseOosExclusionReason].
 *
 * `null` and the wire-default `FALSE_OOS_EXCLUSION_REASON_UNKNOWN` are both treated as
 * "no reason supplied" per FR-008. We persist `OUT_OF_STOCK` as the default reason because the
 * underlying column is non-null; `reasonText` is left empty to convey the absence of a
 * brand-supplied reason for ignored products.
 */
private fun FalseOosExclusionReasonProto?.toDomain(): FalseOosExclusionReason {
    return when (this) {
        FalseOosExclusionReasonProto.FALSE_OOS_EXCLUSION_REASON_OUT_OF_STOCK -> FalseOosExclusionReason.OUT_OF_STOCK
        FalseOosExclusionReasonProto.FALSE_OOS_EXCLUSION_REASON_DISCONTINUED -> FalseOosExclusionReason.DISCONTINUED
        FalseOosExclusionReasonProto.FALSE_OOS_EXCLUSION_REASON_RESERVED_FOR_DTC ->
            FalseOosExclusionReason.RESERVED_FOR_DTC
        FalseOosExclusionReasonProto.FALSE_OOS_EXCLUSION_REASON_RESERVED_FOR_OTHER_WHOLESALE ->
            FalseOosExclusionReason.RESERVED_FOR_OTHER_WHOLESALE
        FalseOosExclusionReasonProto.FALSE_OOS_EXCLUSION_REASON_LOW_INVENTORY -> FalseOosExclusionReason.LOW_INVENTORY
        FalseOosExclusionReasonProto.FALSE_OOS_EXCLUSION_REASON_OTHER -> FalseOosExclusionReason.OTHER
        FalseOosExclusionReasonProto.FALSE_OOS_EXCLUSION_REASON_UNKNOWN, null -> FalseOosExclusionReason.OUT_OF_STOCK
    }
}
