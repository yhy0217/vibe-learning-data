package com.faire.shop_integration.faire.brand.admin.diagnostics

import com.faire.api.common.toTokenWithPrefix
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.data.PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND
import com.faire.shop_integration.PosLink.PosLinkState
import com.faire.shop_integration.faire.brand.FaireBrandProductOptionQueries
import com.faire.shop_integration.faire.brand.FaireBrandProductQueries
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticSubject
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.PosProductOptionQueries
import com.faire.shop_integration.syncpos.common.persistence.PosProductQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data class ResolvedLookup(
    val description: String,
    val subject: DiagnosticSubject?,
) {
    companion object {
        fun notFound(description: String) = ResolvedLookup(description = description, subject = null)
    }
}

@Singleton
internal class DiagnosticSubjectResolver @Inject constructor(
    private val transactor: Transactor,
) {
    fun resolveShopifyProduct(brandToken: Token<BRAND>, externalId: String): ResolvedLookup =
        transactor.callReplicaReadOnly { session -> resolveShopifyProduct(session, brandToken, externalId) }

    fun resolveShopifyVariant(brandToken: Token<BRAND>, externalId: String): ResolvedLookup =
        transactor.callReplicaReadOnly { session -> resolveShopifyVariant(session, brandToken, externalId) }

    fun resolveFaireProduct(brandToken: Token<BRAND>, rawToken: String): ResolvedLookup =
        transactor.callReplicaReadOnly { session -> resolveFaireProduct(session, brandToken, rawToken) }

    fun resolveFaireOption(brandToken: Token<BRAND>, rawToken: String): ResolvedLookup =
        transactor.callReplicaReadOnly { session -> resolveFaireOption(session, brandToken, rawToken) }

    private fun resolveShopifyProduct(session: ReadSession, brandToken: Token<BRAND>, externalId: String): ResolvedLookup {
        val dbPosProduct = BrandLinkQueries.findAllPosLinkForBrand(session, brandToken)
            .mapNotNull { dbPosLink -> PosProductQueries.singleOrNullByExternalId(session, dbPosLink.id, externalId) }
            .minWithOrNull(posPreference { PosRowPreference(it.pos_link, it.deleted, it.id.id) })
            ?: return ResolvedLookup.notFound("No Shopify product $externalId for this brand")
        return ResolvedLookup(
            description = "Shopify product \"${dbPosProduct.name.orEmpty()}\" (id ${dbPosProduct.external_id})",
            subject = DiagnosticSubject(brandToken = brandToken, posProductId = dbPosProduct.id),
        )
    }

    private fun resolveShopifyVariant(session: ReadSession, brandToken: Token<BRAND>, externalId: String): ResolvedLookup {
        val dbOption = BrandLinkQueries.findAllPosLinkForBrand(session, brandToken)
            .mapNotNull { dbPosLink -> PosProductOptionQueries.singleOrNullByExternalId(session, dbPosLink.id, externalId) }
            .minWithOrNull(posPreference { PosRowPreference(it.pos_link, it.deleted, it.id.id) })
            ?: return ResolvedLookup.notFound("No Shopify variant $externalId for this brand")
        val dbPosProduct = dbOption.product
        return ResolvedLookup(
            description = "Shopify variant ${dbOption.external_id} of \"${dbPosProduct.name.orEmpty()}\" " +
                "(product id ${dbPosProduct.external_id})",
            subject = DiagnosticSubject(brandToken = brandToken, posProductId = dbPosProduct.id, focusedOptionId = dbOption.id),
        )
    }

    private fun resolveFaireProduct(session: ReadSession, brandToken: Token<BRAND>, rawToken: String): ResolvedLookup {
        val faireProductToken = rawToken.toTokenWithPrefix<PRODUCT>()
            ?: return ResolvedLookup.notFound("$rawToken isn't a Faire product token")
        val dbFaireProduct = FaireBrandProductQueries.findByTokenOrNull(session, faireProductToken)
        if (dbFaireProduct != null && dbFaireProduct.brand_token != brandToken) {
            return ResolvedLookup.notFound("Faire product $faireProductToken belongs to another brand")
        }
        val matchedPosProductId = BrandLinkQueries.findAllActiveByBrandToken(session, brandToken).singleOrNull()
            ?.let { BrandProductOptionMatchQueries.getMatchedPosProductIds(session, it.id, faireProductToken) }
            ?.singleOrNull()
        return ResolvedLookup(
            description = if (dbFaireProduct == null) {
                "Faire product $faireProductToken (not in shop-integration's copy of the catalog yet)"
            } else {
                "Faire product \"${dbFaireProduct.name}\" ($faireProductToken)"
            },
            subject = DiagnosticSubject(
                brandToken = brandToken,
                posProductId = matchedPosProductId,
                faireProductToken = faireProductToken,
            ),
        )
    }

    private fun resolveFaireOption(session: ReadSession, brandToken: Token<BRAND>, rawToken: String): ResolvedLookup {
        val faireOptionToken = rawToken.toTokenWithPrefix<PRODUCT_OPTION>()
            ?: return ResolvedLookup.notFound("$rawToken isn't a Faire variant token")
        val dbFaireOption = FaireBrandProductOptionQueries.findByTokenOrNull(session, faireOptionToken)
        if (dbFaireOption != null && dbFaireOption.product.brand_token != brandToken) {
            return ResolvedLookup.notFound("Faire variant $faireOptionToken belongs to another brand")
        }
        val matchedPosOption = BrandLinkQueries.findAllActiveByBrandToken(session, brandToken).singleOrNull()
            ?.let { BrandProductOptionMatchQueries.findByFaireOptionTokens(session, it.id, listOf(faireOptionToken)) }
            ?.firstOrNull { it.isMatched() }
            ?.pos_product_option
        return ResolvedLookup(
            description = if (dbFaireOption == null) {
                "Faire variant $faireOptionToken (not in shop-integration's copy of the catalog yet)"
            } else {
                "Faire variant ${dbFaireOption.name} ($faireOptionToken) of Faire product ${dbFaireOption.productToken}"
            },
            subject = DiagnosticSubject(
                brandToken = brandToken,
                posProductId = matchedPosOption?.product?.id,
                focusedOptionId = matchedPosOption?.id,
                faireOptionToken = faireOptionToken,
            ),
        )
    }

    private fun <T> posPreference(preference: (T) -> PosRowPreference): Comparator<T> =
        compareBy<T> { preference(it).dbPosLink.posSource != SHOPIFY_SALES_CHANNEL_BRAND }
            .thenBy { preference(it).dbPosLink.linkState != PosLinkState.LINKED }
            .thenBy { preference(it).deleted }
            .thenByDescending { preference(it).rowId }

    private data class PosRowPreference(
        val dbPosLink: DbPosLink,
        val deleted: Boolean,
        val rowId: Long,
    )
}
