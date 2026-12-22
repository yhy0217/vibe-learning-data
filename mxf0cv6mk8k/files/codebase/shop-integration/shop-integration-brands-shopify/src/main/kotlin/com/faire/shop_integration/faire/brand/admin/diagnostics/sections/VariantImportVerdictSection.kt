package com.faire.shop_integration.faire.brand.admin.diagnostics.sections

import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticContext
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticSection
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticSectionLoader
import com.faire.shop_integration.faire.brand.sync.variant_import.BrandPosProductOptionImportEligibilityChecker
import com.faire.shop_integration.faire.brand.sync.variant_import.BrandProductOptionsImportValidator
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data class VariantImportVerdicts(
    val brandIsWarned: Boolean,
    val liveEligibilityByOptionId: Map<Id<DbPosProductOption>, Boolean>,
) {
    companion object {
        val NONE = VariantImportVerdicts(brandIsWarned = false, liveEligibilityByOptionId = mapOf())
    }
}

@Singleton
internal class VariantImportVerdictSectionLoader @Inject constructor(
    private val transactor: Transactor,
    private val importValidator: BrandProductOptionsImportValidator,
    private val eligibilityChecker: BrandPosProductOptionImportEligibilityChecker,
) : DiagnosticSectionLoader<VariantImportVerdicts> {
    override val section: DiagnosticSection<VariantImportVerdicts> = DiagnosticSections.VARIANT_IMPORT_VERDICTS

    override val dependsOn: Set<DiagnosticSection<*>> = setOf(
        DiagnosticSections.BRAND_LINKS,
        DiagnosticSections.SHOPIFY_PRODUCT,
        DiagnosticSections.PRODUCT_MATCHES,
        DiagnosticSections.LIVE_CATALOG,
    )

    override fun load(context: DiagnosticContext): VariantImportVerdicts {
        val activeBrandLink = context[DiagnosticSections.BRAND_LINKS].activeBrandLink ?: return VariantImportVerdicts.NONE
        val product = context[DiagnosticSections.SHOPIFY_PRODUCT]
        val matches = context[DiagnosticSections.PRODUCT_MATCHES]
        val liveFaireProduct = context[DiagnosticSections.LIVE_CATALOG].productOrNull(matches.singleMatchedFaireProductToken)
        val focusedOptionId = context.subject.focusedOptionId
        val unmatchedVariantIds = product.undeletedVariants
            .map { it.id }
            .filter { it !in matches.matchedFaireOptionsByPosOptionId && (focusedOptionId == null || it == focusedOptionId) }

        return transactor.callReplicaReadOnly { session ->
            val validationResult = importValidator.validate(session, activeBrandLink.token, product.id)
            val dbBrandLink = session.load(activeBrandLink.id)
            VariantImportVerdicts(
                brandIsWarned = validationResult is BrandProductOptionsImportValidator.ValidationResult.Invalid &&
                    validationResult.warnBrand,
                liveEligibilityByOptionId = if (liveFaireProduct == null) {
                    mapOf()
                } else {
                    unmatchedVariantIds.associateWith { optionId ->
                        eligibilityChecker.isPosProductOptionEligibleForImportOrVariationUpdate(
                            session = session,
                            dbPosProductOption = session.load(optionId),
                            dbBrandLink = dbBrandLink,
                            internalFaireProduct = liveFaireProduct,
                            matchedDbFaireBrandProductOption = null,
                            matchedFaireBrandProductOptionTokens = matches.matchedFaireOptionTokens,
                        )
                    }
                },
            )
        }
    }
}
