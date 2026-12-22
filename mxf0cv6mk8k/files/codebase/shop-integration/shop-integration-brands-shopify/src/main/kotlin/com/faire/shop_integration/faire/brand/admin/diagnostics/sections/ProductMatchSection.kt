package com.faire.shop_integration.faire.brand.admin.diagnostics.sections

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.data.Product.LifecycleState
import com.faire.shop_integration.BrandProductOptionMatchDetails.BrandMatchSource
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.faire.brand.FaireBrandProductOptionQueries
import com.faire.shop_integration.faire.brand.FaireBrandProductQueries
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticContext
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticSection
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticSectionLoader
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatch
import com.faire.shop_integration.faire.brand.sync.variant_import.BrandPosProductOptionImportMetadataQueries
import com.faire.shop_integration.faire.brand.sync.variant_import.DbBrandPosProductOptionImportMetadata
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

internal data class ProductMatchSnapshot(
    val matches: List<OptionMatchFacts>,
    val faireOptionsByToken: Map<Token<PRODUCT_OPTION>, FaireOptionFacts>,
    val replicaFaireProductsByToken: Map<Token<PRODUCT>, ReplicaFaireProductFacts>,
    val importFlagsByOptionId: Map<Id<DbPosProductOption>, ImportFlagFacts>,
) {
    val matchedFaireOptionsByPosOptionId: Map<Id<DbPosProductOption>, FaireOptionFacts> = matches
        .asSequence()
        .filter { it.status == MatchStatus.MATCHED && it.posOptionDeleted == false }
        .mapNotNull { match ->
            val posOptionId = match.posOptionId ?: return@mapNotNull null
            faireOptionsByToken[match.faireOptionToken]?.let { posOptionId to it }
        }
        .toMap()

    val matchedFaireOptionTokens: Set<Token<PRODUCT_OPTION>> = matchedFaireOptionsByPosOptionId.values.mapToSet { it.token }

    val matchedFaireProductTokens: Set<Token<PRODUCT>> = matchedFaireOptionsByPosOptionId.values.mapToSet { it.productToken }

    val singleMatchedFaireProductToken: Token<PRODUCT>? = matchedFaireProductTokens.singleOrNull()

    companion object {
        val EMPTY = ProductMatchSnapshot(listOf(), mapOf(), mapOf(), mapOf())
    }
}

internal data class OptionMatchFacts(
    val posOptionId: Id<DbPosProductOption>?,
    val posOptionExternalId: String?,
    val posOptionDeleted: Boolean?,
    val faireOptionToken: Token<PRODUCT_OPTION>,
    val status: MatchStatus,
    val source: BrandMatchSource?,
    val updatedAt: DateTime,
) {
    companion object {
        fun from(session: ReadSession, dbMatch: DbBrandProductOptionMatch): OptionMatchFacts = OptionMatchFacts(
            posOptionId = dbMatch.posProductOptionId,
            posOptionExternalId = dbMatch.pos_product_option?.external_id,
            posOptionDeleted = dbMatch.pos_product_option?.deleted,
            faireOptionToken = dbMatch.faireProductOptionToken,
            status = dbMatch.match_status,
            source = dbMatch.match_source,
            updatedAt = dbMatch.updatedAt,
        )
    }
}

internal data class FaireOptionFacts(
    val token: Token<PRODUCT_OPTION>,
    val productToken: Token<PRODUCT>,
    val name: String,
    val lifecycleState: LifecycleState,
)

internal data class ReplicaFaireProductFacts(
    val token: Token<PRODUCT>,
    val variationNames: Set<String>,
    val lifecycleState: LifecycleState,
)

internal data class ImportFlagFacts(
    val wasMatchedAfterLastMadeAvailable: Boolean,
    val updatedAt: DateTime,
) {
    companion object {
        fun from(session: ReadSession, dbMetadata: DbBrandPosProductOptionImportMetadata): ImportFlagFacts =
            ImportFlagFacts(
                wasMatchedAfterLastMadeAvailable = dbMetadata.wasMatchedAfterLastMadeAvailable,
                updatedAt = dbMetadata.updatedAt,
            )
    }
}

@Singleton
internal class ProductMatchSectionLoader @Inject constructor(
    private val transactor: Transactor,
) : DiagnosticSectionLoader<ProductMatchSnapshot> {
    override val section: DiagnosticSection<ProductMatchSnapshot> = DiagnosticSections.PRODUCT_MATCHES

    override val dependsOn: Set<DiagnosticSection<*>> =
        setOf(DiagnosticSections.BRAND_LINKS, DiagnosticSections.SHOPIFY_PRODUCT)

    override fun load(context: DiagnosticContext): ProductMatchSnapshot {
        val brandLinkId = context[DiagnosticSections.BRAND_LINKS].activeBrandLink?.id
        val optionIds = context[DiagnosticSections.SHOPIFY_PRODUCT].variants.map { it.id }
        if (brandLinkId == null || optionIds.isEmpty()) {
            return ProductMatchSnapshot.EMPTY
        }
        return transactor.callReplicaReadOnly { session ->
            val dbMatches = BrandProductOptionMatchQueries.getByPosOptionIds(session, brandLinkId, optionIds)
            val faireOptionTokens = dbMatches.map { it.faireProductOptionToken }.distinct()
            val faireOptions = if (faireOptionTokens.isEmpty()) {
                listOf()
            } else {
                FaireBrandProductOptionQueries.findByTokens(session, faireOptionTokens)
                    .map { dbOption ->
                        FaireOptionFacts(
                            token = dbOption.token,
                            productToken = dbOption.productToken,
                            name = dbOption.name,
                            lifecycleState = dbOption.lifecycle_state2,
                        )
                    }
            }
            val faireProductTokens = faireOptions.map { it.productToken }.distinct()
            val replicaFaireProducts = if (faireProductTokens.isEmpty()) {
                listOf()
            } else {
                FaireBrandProductQueries.findByTokens(session, faireProductTokens).map { dbProduct ->
                    ReplicaFaireProductFacts(
                        token = dbProduct.token,
                        variationNames = dbProduct.variationNames,
                        lifecycleState = dbProduct.lifecycle_state2,
                    )
                }
            }
            ProductMatchSnapshot(
                matches = dbMatches.map { OptionMatchFacts.from(session, it) },
                faireOptionsByToken = faireOptions.associateBy { it.token },
                replicaFaireProductsByToken = replicaFaireProducts.associateBy { it.token },
                importFlagsByOptionId = BrandPosProductOptionImportMetadataQueries
                    .getImportMetadataForPosProductOptionIds(
                        session = session,
                        brandLinkId = brandLinkId,
                        posProductOptionIds = optionIds,
                    )
                    .mapValues { (_, dbMetadata) -> ImportFlagFacts.from(session, dbMetadata) },
            )
        }
    }
}
