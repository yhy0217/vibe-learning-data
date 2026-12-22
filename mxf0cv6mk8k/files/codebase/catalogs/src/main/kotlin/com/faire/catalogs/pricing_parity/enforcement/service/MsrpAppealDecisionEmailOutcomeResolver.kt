package com.faire.catalogs.pricing_parity.enforcement.service

import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.INVALID
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.PENDING
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.REJECTED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.RESOLVED
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea

@TagProductArea(ProductArea.PRICING_PARITY)
internal object MsrpAppealDecisionEmailOutcomeResolver {

    enum class Outcome {
        REJECTION,
        APPROVAL,
        NONE,
    }

    fun resolve(issueStatuses: Collection<ProductUniverseProductOptionPriceStatus>): Outcome {
        if (issueStatuses.any { it == PENDING }) {
            return Outcome.REJECTION
        }
        if (issueStatuses.isEmpty() || issueStatuses.all { it == RESOLVED || it == INVALID }) {
            return Outcome.NONE
        }
        if (issueStatuses.any { it == REJECTED }) {
            return Outcome.APPROVAL
        }
        return Outcome.NONE
    }
}
