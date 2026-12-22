package com.faire.shop_integration.faire.brand.admin.diagnostics.rules

internal object DiagnosticEvidence {
    fun joinOrNone(items: Collection<Any>): String = if (items.isEmpty()) "none" else items.joinToString()

    fun affectedVariants(externalIds: List<String>?): String = when {
        externalIds == null -> "Needs the brand's shop currency"
        externalIds.isEmpty() -> "No affected variants"
        else -> "Affected Shopify variants: ${externalIds.joinToString()}"
    }
}
