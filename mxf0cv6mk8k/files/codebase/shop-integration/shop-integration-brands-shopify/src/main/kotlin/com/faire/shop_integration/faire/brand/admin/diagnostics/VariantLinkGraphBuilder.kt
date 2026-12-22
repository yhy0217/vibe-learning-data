package com.faire.shop_integration.faire.brand.admin.diagnostics

import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse.VariantLink
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticContext
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticSection
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.DiagnosticSections
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.OptionMatchFacts
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.ProductMatchSnapshot
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.ShopifyVariantSnapshot

internal object VariantLinkGraphBuilder {
    val requiredSections: Set<DiagnosticSection<*>> =
        setOf(DiagnosticSections.SHOPIFY_PRODUCT, DiagnosticSections.PRODUCT_MATCHES)

    fun build(context: DiagnosticContext): List<VariantLink> {
        val productMatches = context[DiagnosticSections.PRODUCT_MATCHES]
        val matchesByPosOptionId = productMatches.matches.groupBy { it.posOptionId }
        return context[DiagnosticSections.SHOPIFY_PRODUCT].variants.flatMap { variant ->
            matchesByPosOptionId[variant.id]
                ?.map { match -> link(variant, match, productMatches) }
                ?: listOf(link(variant = variant, match = null, productMatches = productMatches))
        }
    }

    private fun link(
        variant: ShopifyVariantSnapshot,
        match: OptionMatchFacts?,
        productMatches: ProductMatchSnapshot,
    ): VariantLink {
        val faireOption = match?.let { productMatches.faireOptionsByToken[it.faireOptionToken] }
        return VariantLink(
            shopifyVariantId = variant.externalId,
            shopifyVariantLabel = variant.label,
            shopifyVariantDeleted = variant.deleted,
            faireOptionToken = match?.faireOptionToken?.toString(),
            faireOptionName = faireOption?.name,
            faireProductToken = faireOption?.productToken?.toString(),
            matchStatus = match?.status,
            matchSource = match?.source,
            faireOptionLifecycleState = faireOption?.lifecycleState,
            faireProductLifecycleState = faireOption
                ?.let { productMatches.replicaFaireProductsByToken[it.productToken] }
                ?.lifecycleState,
        )
    }
}
