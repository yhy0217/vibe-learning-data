package com.faire.catalogs.pricing_parity.brand_admin.service

import com.faire.catalog_verification.client.InternalCatalogVerificationCheckServiceApi
import com.faire.common.Token
import com.faire.common.TokenType.CATALOG_VERIFICATION_CHECK
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.catalog_verification.GetInternalCatalogVerificationCheckResponse
import com.faire.proto.catalog_verification.InternalCatalogVerificationCheckItem
import com.faire.proto.pricing_parity.admin.CatalogCheck
import com.faire.proto.pricing_parity.admin.CatalogCheckItem
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRICING_PARITY)

/**
 * Fetches the safe catalog verification check summary from the monolith for the single-cycle admin GET.
 * Failures are logged and return null so the cycle page degrades cleanly instead of failing.
 */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class CatalogVerificationCheckFetcher @Inject constructor(
    private val catalogVerificationCheckServiceApi: InternalCatalogVerificationCheckServiceApi,
) {
    fun fetchOrNull(catalogVerificationCheckToken: Token<CATALOG_VERIFICATION_CHECK>): CatalogCheck? {
        return try {
            val response = catalogVerificationCheckServiceApi
                .getCatalogVerificationCheck(catalogVerificationCheckToken.id)
                .execute()
            val body = response.body()
            if (!response.isSuccessful || body == null) {
                logger.warn(
                    "Failed to fetch catalog verification check from monolith",
                    CustomLogDetails.metadata(
                        "catalogVerificationCheckToken" to catalogVerificationCheckToken,
                        "statusCode" to response.code(),
                    ),
                )
                return null
            }
            body.toCatalogCheck()
        } catch (e: Exception) {
            logger.warn(
                e,
                "Failed to fetch catalog verification check from monolith",
                CustomLogDetails.metadata("catalogVerificationCheckToken" to catalogVerificationCheckToken),
            )
            null
        }
    }

    private fun GetInternalCatalogVerificationCheckResponse.toCatalogCheck(): CatalogCheck = CatalogCheck(
        status = status,
        submittedAt = submittedAt,
        decisionMadeAt = decisionMadeAt,
        deadlineAt = deadlineAt,
        items = items.map { item ->
            CatalogCheckItem(
                label = item.label,
                type = when (item.type) {
                    InternalCatalogVerificationCheckItem.Type.SITE -> CatalogCheckItem.Type.SITE
                    InternalCatalogVerificationCheckItem.Type.DOCUMENT -> CatalogCheckItem.Type.DOCUMENT
                    InternalCatalogVerificationCheckItem.Type.TYPE_UNKNOWN -> CatalogCheckItem.Type.TYPE_UNKNOWN
                    null -> null
                },
                issue = item.issue,
                adminComment = item.adminComment,
            )
        },
        noCatalogReason = noCatalogReason,
        noCatalogReasonIssue = noCatalogReasonIssue,
        noCatalogValidationReason = noCatalogValidationReason,
    )
}
