package com.faire.catalogs.pricing_parity.mispricing.service
import com.faire.api.ApiException.Companion.badRequest
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.common.mapToSet
import com.faire.proto.data.product.pricing.MispricingIssue.MispricingIssueStatus

internal object MispricingIssueStatusMappings {
    fun toProductUniverseProductOptionPriceStatus(
        proto: MispricingIssueStatus?,
    ): ProductUniverseProductOptionPriceStatus = when (proto) {
        null,
        MispricingIssueStatus.MISPRICING_ISSUE_STATUS_UNKNOWN,
        MispricingIssueStatus.PENDING,
        -> ProductUniverseProductOptionPriceStatus.PENDING
        MispricingIssueStatus.RESOLVED -> ProductUniverseProductOptionPriceStatus.RESOLVED
        MispricingIssueStatus.REVIEW_REQUIRED -> ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED
        MispricingIssueStatus.REJECTED -> ProductUniverseProductOptionPriceStatus.REJECTED
        MispricingIssueStatus.APPEALED -> ProductUniverseProductOptionPriceStatus.APPEALED
        MispricingIssueStatus.INVALID -> ProductUniverseProductOptionPriceStatus.INVALID
        MispricingIssueStatus.STALE -> ProductUniverseProductOptionPriceStatus.STALE
    }

    fun toProductUniverseProductOptionPriceStatuses(
        criteria: List<MispricingIssueStatus>,
    ): Set<ProductUniverseProductOptionPriceStatus> {
        if (criteria.isEmpty()) return setOf()
        return criteria.mapToSet { proto ->
            if (proto == MispricingIssueStatus.MISPRICING_ISSUE_STATUS_UNKNOWN) {
                throw badRequest("existing_issue_status_criteria contains unknown status")
            }
            toProductUniverseProductOptionPriceStatus(proto)
        }
    }
}
