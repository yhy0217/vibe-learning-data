package com.faire.shop_integration.faire.brand.admin.diagnostics.sections

import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticContext
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticSection
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticSectionLoader
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.faire.brand.sync.variant_import.BrandPosProductOptionImportMetadataQueries
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data class FaireProductLinksSnapshot(
    val activeBrandLinkCount: Int,
    val matchedPosProductIds: Set<Id<DbPosProduct>>?,
)

internal data class FaireOptionLinksSnapshot(
    val matches: List<OptionMatchFacts>?,
    val importFlag: ImportFlagFacts?,
)

@Singleton
internal class FaireProductLinksSectionLoader @Inject constructor(
    private val transactor: Transactor,
) : DiagnosticSectionLoader<FaireProductLinksSnapshot> {
    override val section: DiagnosticSection<FaireProductLinksSnapshot> = DiagnosticSections.FAIRE_PRODUCT_LINKS

    override val dependsOn: Set<DiagnosticSection<*>> = setOf()

    override fun load(context: DiagnosticContext): FaireProductLinksSnapshot? {
        val faireProductToken = context.subject.faireProductToken ?: return null
        return transactor.callReplicaReadOnly { session ->
            val activeBrandLinks = BrandLinkQueries.findAllActiveByBrandToken(session, context.subject.brandToken)
            FaireProductLinksSnapshot(
                activeBrandLinkCount = activeBrandLinks.size,
                matchedPosProductIds = activeBrandLinks.singleOrNull()?.let { dbBrandLink ->
                    BrandProductOptionMatchQueries.getMatchedPosProductIds(session, dbBrandLink.id, faireProductToken)
                },
            )
        }
    }
}

@Singleton
internal class FaireOptionLinksSectionLoader @Inject constructor(
    private val transactor: Transactor,
) : DiagnosticSectionLoader<FaireOptionLinksSnapshot> {
    override val section: DiagnosticSection<FaireOptionLinksSnapshot> = DiagnosticSections.FAIRE_OPTION_LINKS

    override val dependsOn: Set<DiagnosticSection<*>> = setOf()

    override fun load(context: DiagnosticContext): FaireOptionLinksSnapshot? {
        val faireOptionToken = context.subject.faireOptionToken ?: return null
        return transactor.callReplicaReadOnly { session ->
            val activeBrandLink = BrandLinkQueries.findAllActiveByBrandToken(session, context.subject.brandToken)
                .singleOrNull()
                ?: return@callReplicaReadOnly FaireOptionLinksSnapshot(matches = null, importFlag = null)
            val dbMatches = BrandProductOptionMatchQueries.findByFaireOptionTokens(
                session = session,
                brandLinkId = activeBrandLink.id,
                faireOptionTokens = listOf(faireOptionToken),
            )
            val matchedPosOptionId = dbMatches.firstOrNull { it.isMatched() }?.posProductOptionId
            FaireOptionLinksSnapshot(
                matches = dbMatches.map { OptionMatchFacts.from(session, it) },
                importFlag = matchedPosOptionId?.let { posOptionId ->
                    BrandPosProductOptionImportMetadataQueries.getImportMetadataForPosProductOptionIds(
                        session = session,
                        brandLinkId = activeBrandLink.id,
                        posProductOptionIds = listOf(posOptionId),
                    )[posOptionId]?.let { ImportFlagFacts.from(session, it) }
                },
            )
        }
    }
}
