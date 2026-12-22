package com.faire.shop_integration.faire.brand.admin.diagnostics.sections

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState
import com.faire.shop_integration.BrandLinkSummary.IntegrationOnboardingStage
import com.faire.shop_integration.faire.brand.admin.diagnostics.ShopifyDiagnosticsQueries
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticContext
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticSection
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticSectionLoader
import com.faire.shop_integration.faire.brand.catalog.sync.ProductAutoCreationAndStatusSyncReleaseHelper
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.link.brand.DbBrandLink.BrandLinkState
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

internal data class BrandLinkSnapshot(
    val brandLinks: List<BrandLinkFacts>,
    val isReleased: Boolean?,
) {
    val activeBrandLinks: List<BrandLinkFacts> = brandLinks.filter { it.linkState in DbBrandLink.ACTIVE_STATES }

    val activeBrandLink: BrandLinkFacts? = brandLinks.singleOrNull { it.linkState in DbBrandLink.ACTIVE_STATES }
}

internal data class BrandLinkFacts(
    val id: Id<DbBrandLink>,
    val token: Token<RETAILER_POS_BRAND_LINK>,
    val linkState: BrandLinkState,
    val integrationOnboardingStage: IntegrationOnboardingStage,
    val importProductsToFaireAs: ProductCreationLifecycleState?,
    val defaultCaseSize: Int,
    val retailPricePercentage: Long,
    val wholesalePricePercentage: Long,
    val faireBrandToken: Token<BRAND>,
    val shopCurrency: CurrencyUnit,
)

@Singleton
internal class BrandLinkSectionLoader @Inject constructor(
    private val transactor: Transactor,
    private val releaseHelper: ProductAutoCreationAndStatusSyncReleaseHelper,
) : DiagnosticSectionLoader<BrandLinkSnapshot> {
    override val section: DiagnosticSection<BrandLinkSnapshot> = DiagnosticSections.BRAND_LINKS

    override val dependsOn: Set<DiagnosticSection<*>> = setOf()

    override fun load(context: DiagnosticContext): BrandLinkSnapshot? {
        val posProductId = context.subject.posProductId ?: return null
        return transactor.callReplicaReadOnly { session ->
            val dbBrandLinks = ShopifyDiagnosticsQueries.findBrandLinksByPosLinkId(
                session = session,
                posLinkId = session.load(posProductId).pos_link.id,
            )
            val activeBrandLink = dbBrandLinks.singleOrNull { it.linkState in DbBrandLink.ACTIVE_STATES }
            BrandLinkSnapshot(
                brandLinks = dbBrandLinks.map { toFacts(session, it) },
                isReleased = activeBrandLink?.let { releaseHelper.isReleasedForBrandLink(session, it) },
            )
        }
    }

    private fun toFacts(session: ReadSession, dbBrandLink: DbBrandLink): BrandLinkFacts = BrandLinkFacts(
        id = dbBrandLink.id,
        token = dbBrandLink.token,
        linkState = dbBrandLink.linkState,
        integrationOnboardingStage = dbBrandLink.integrationOnboardingStage,
        importProductsToFaireAs = dbBrandLink.importProductsToFaireAs,
        defaultCaseSize = dbBrandLink.defaultCaseSize,
        retailPricePercentage = dbBrandLink.price_conversion_settings.retail_price_percentage,
        wholesalePricePercentage = dbBrandLink.price_conversion_settings.wholesale_price_percentage,
        faireBrandToken = dbBrandLink.faire_brand.token,
        shopCurrency = dbBrandLink.faire_brand.shopCurrency,
    )
}
