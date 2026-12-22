package com.faire.shop_integration.faire.brand.sync.variant_import

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.load
import com.faire.proto.data.PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND
import com.faire.shop_integration.BrandLinkSummary.IntegrationOnboardingStage.PREFERENCES_SAVED
import com.faire.shop_integration.faire.brand.FaireBrandProductQueries
import com.faire.shop_integration.faire.brand.catalog.sync.ProductAutoCreationAndStatusSyncReleaseHelper
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.faire.brand.sync.variant_import.BrandProductOptionsImportValidator.ValidationResult.Invalid
import com.faire.shop_integration.faire.brand.sync.variant_import.BrandProductOptionsImportValidator.ValidationResult.Valid
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_VARIANT_IMPORT)
internal class BrandProductOptionsImportValidator @Inject internal constructor(
    private val productAutoCreationAndStatusSyncReleaseHelper: ProductAutoCreationAndStatusSyncReleaseHelper,
) {
    /**
     * Validates whether a POS product option can be imported to a Faire brand.
     *
     * Validates:
     * - Feature toggle is active for the brand
     * - The brand link is active and setup is complete
     * - The POS product is not deleted
     * - The POS product is matched to exactly one Faire product
     * - The POS product option is not already matched
     */
    fun validate(
        session: ReadSession,
        brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
        posProductId: Id<DbPosProduct>,
        targetFaireProductToken: Token<PRODUCT>? = null,
    ): ValidationResult {
        val dbPosProduct = session.load(posProductId)
        val posLinkToken = dbPosProduct.pos_link.token

        if (dbPosProduct.pos_link.posSource != SHOPIFY_SALES_CHANNEL_BRAND) {
            return Invalid("Pos link source is not SHOPIFY_SALES_CHANNEL_BRAND")
        }

        val dbBrandLink = BrandLinkQueries.findActiveByPosLinkToken(session, posLinkToken)
            ?: return Invalid("No active brand link found for pos link")

        if (brandLinkToken != dbBrandLink.token) {
            return Invalid(
                "Provided brand link doesn't match to the brand link associated with the product's pos link.",
            )
        }

        if (dbBrandLink.integrationOnboardingStage != PREFERENCES_SAVED) {
            return Invalid("Brand hasn't finished the integration setup yet")
        }

        if (!productAutoCreationAndStatusSyncReleaseHelper.isReleasedForBrandLink(session, dbBrandLink)) {
            return Invalid("Brand doesn't have product auto import enabled")
        }

        if (dbPosProduct.deleted) {
            return Invalid("POS product is deleted")
        }

        val nonDeletedOptionExternalIds = dbPosProduct.undeletedOptions.map { it.external_id }
        if (nonDeletedOptionExternalIds.isEmpty()) {
            return Invalid("POS product has no non-deleted options")
        }

        val dbMatches = BrandProductOptionMatchQueries.findAllMatchedByPosOptionExternalId(
            session = session,
            brandLinkId = dbBrandLink.id,
            posOptionExternalIds = nonDeletedOptionExternalIds,
        )

        val distinctFaireProductTokens = dbMatches.mapToSet { it.faire_product_option.productToken } +
            setOfNotNull(targetFaireProductToken)
        val matchedFaireProductToken = when (
            val matchResult = MatchedFaireProductResolver.resolve(posProductId, distinctFaireProductTokens)
        ) {
            is MatchedFaireProductResolver.Result.NoMatch -> return Invalid(matchResult.reason)
            is MatchedFaireProductResolver.Result.CrossMatch -> return Invalid(matchResult.reason, warnBrand = true)
            is MatchedFaireProductResolver.Result.SingleMatch -> matchResult.productToken
        }

        val dbFaireBrandProduct = FaireBrandProductQueries.findByToken(session, matchedFaireProductToken)
        if (dbFaireBrandProduct.brand_token != dbBrandLink.faire_brand.token) {
            return Invalid("Faire product belongs to another brand")
        }
        // Compare variation names ignoring Unicode normalization differences. The same name (e.g. "Länge") can be
        // stored in different byte forms (NFC vs NFD) on Faire vs the POS system, and a raw comparison would wrongly
        // treat the Faire name as missing on the POS product and pause variant import for the whole product. Case and
        // whitespace are intentionally NOT normalized (POS names are case-sensitive; see VariationNameNormalizer).
        val posVariationCanonicalNames = dbPosProduct.variationNames.mapToSet { VariationNameNormalizer.canonicalize(it) }
        val faireOnlyVariations = dbFaireBrandProduct.variationNames
            .filterNot { VariationNameNormalizer.canonicalize(it) in posVariationCanonicalNames }
        if (faireOnlyVariations.isNotEmpty()) {
            return Invalid(
                "Faire product has variations that don't exist on the POS product: ${faireOnlyVariations.joinToString()}",
                warnBrand = true,
            )
        }

        val matchedExternalIds = dbMatches.mapToSet { it.pos_product_option!!.external_id }
        if (nonDeletedOptionExternalIds.all { it in matchedExternalIds }) {
            return Invalid("No new pos product options to create")
        }

        return Valid
    }

    sealed interface ValidationResult {
        object Valid : ValidationResult
        data class Invalid(
            val reason: String,
            val warnBrand: Boolean = false,
        ) : ValidationResult
    }
}
