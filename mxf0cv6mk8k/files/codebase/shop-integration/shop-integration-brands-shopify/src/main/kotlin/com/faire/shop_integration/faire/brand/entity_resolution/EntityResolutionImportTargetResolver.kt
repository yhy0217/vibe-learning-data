package com.faire.shop_integration.faire.brand.entity_resolution

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT

private const val MIN_PENDING_VARIANTS_FOR_TARGET = 5

internal object EntityResolutionImportTargetResolver {
    fun resolve(pendingVariants: List<PendingVariant>): Token<PRODUCT>? {
        val bestTarget = pendingVariants
            .groupBy { it.faireProductToken }
            .entries
            .maxWithOrNull(
                compareBy<Map.Entry<Token<PRODUCT>, List<PendingVariant>>> { it.value.size }
                    .thenBy { (_, variants) -> variants.maxOf { it.confidenceScore } },
            )
            ?: return null

        return bestTarget.key.takeIf { bestTarget.value.size >= MIN_PENDING_VARIANTS_FOR_TARGET }
    }

    data class PendingVariant(
        val faireProductToken: Token<PRODUCT>,
        val confidenceScore: Double,
    )
}
