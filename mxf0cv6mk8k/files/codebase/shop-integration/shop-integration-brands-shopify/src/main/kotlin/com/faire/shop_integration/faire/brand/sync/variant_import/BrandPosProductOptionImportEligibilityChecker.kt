package com.faire.shop_integration.faire.brand.sync.variant_import

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.retailers.internal_service.InternalProduct
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_ENTITY_RESOLUTION_MATCHING_261106
import com.faire.shop_integration.faire.brand.DbFaireBrandProductOption
import com.faire.shop_integration.faire.brand.entity_resolution.BrandEntityResolutionPendingLinkQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.shopify_sales_channel.BrandPosProductOptionValidator
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import org.joda.time.Duration

private const val IMPORT_ELIGIBILITY_WINDOW_DAYS = 30L

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_VARIANT_IMPORT)
internal class BrandPosProductOptionImportEligibilityChecker @Inject internal constructor(
    private val clock: Clock,
    private val settings: Settings,
) {
    fun isPosProductOptionEligibleForImportOrVariationUpdate(
        session: ReadSession,
        dbPosProductOption: DbPosProductOption,
        dbBrandLink: DbBrandLink,
        internalFaireProduct: InternalProduct,
        matchedDbFaireBrandProductOption: DbFaireBrandProductOption?,
        matchedFaireBrandProductOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): Boolean {
        if (dbPosProductOption.deleted) {
            return false
        }

        return if (matchedDbFaireBrandProductOption != null) {
            true
        } else {
            val dbImportMetadata = getPosProductOptionImportMetadata(session, dbBrandLink, dbPosProductOption.id)
            isUnmatchedOptionEligibleForImport(
                session,
                dbPosProductOption,
                dbBrandLink,
                internalFaireProduct,
                matchedFaireBrandProductOptionTokens,
                dbImportMetadata,
            )
        }
    }

    private fun isUnmatchedOptionEligibleForImport(
        session: ReadSession,
        dbPosProductOption: DbPosProductOption,
        dbBrandLink: DbBrandLink,
        internalFaireProduct: InternalProduct,
        matchedFaireBrandProductOptionTokens: Set<Token<PRODUCT_OPTION>>,
        dbImportMetadata: DbBrandPosProductOptionImportMetadata?,
    ): Boolean {
        return isValid(session, dbPosProductOption, dbBrandLink) &&
            !hasPendingEntityResolutionLink(session, dbPosProductOption, dbBrandLink) &&
            dbImportMetadata?.wasMatchedAfterLastMadeAvailable != true &&
            hasBeenMadeAvailableWithinTheAllowedTimePeriod(session, dbPosProductOption) &&
            FaireProductOptionVariationMatcher.hasNoUnmatchedFaireOptionWithTheSameVariations(
                posVariations = dbPosProductOption.variations.mapToSet { it.toPosVariation() },
                internalFaireProduct = internalFaireProduct,
                matchedFaireBrandProductOptionTokens = matchedFaireBrandProductOptionTokens,
            )
    }

    private fun isValid(session: ReadSession, dbPosProductOption: DbPosProductOption, dbBrandLink: DbBrandLink): Boolean {
        val validationErrors = BrandPosProductOptionValidator.validate(
            session,
            dbPosProductOption,
            faireBrandShopCurrency = dbBrandLink.faire_brand.shopCurrency,
        )
        return validationErrors.isEmpty()
    }

    private fun hasPendingEntityResolutionLink(
        session: ReadSession,
        dbPosProductOption: DbPosProductOption,
        dbBrandLink: DbBrandLink,
    ): Boolean {
        if (!settings.get(dbBrandLink.faire_brand.token, ENABLE_SHOPIFY_ENTITY_RESOLUTION_MATCHING_261106)) {
            return false
        }
        val shopifyVariantId = dbPosProductOption.external_id.toLongOrNull() ?: return false
        return BrandEntityResolutionPendingLinkQueries.findPendingShopifyVariantIds(
            session = session,
            brandLinkId = dbBrandLink.id,
            shopifyVariantIds = listOf(shopifyVariantId),
        ).isNotEmpty()
    }

    private fun hasBeenMadeAvailableWithinTheAllowedTimePeriod(
        session: ReadSession,
        dbPosProductOption: DbPosProductOption,
    ): Boolean {
        return dbPosProductOption.lastMadeAvailableAt() >= getImportEligibilityCutoffDate()
    }

    private fun getImportEligibilityCutoffDate(): DateTime {
        return clock.currentDateTime().minus(Duration.standardDays(IMPORT_ELIGIBILITY_WINDOW_DAYS))
    }

    private fun getPosProductOptionImportMetadata(
        session: ReadSession,
        dbBrandLink: DbBrandLink,
        posProductOptionId: Id<DbPosProductOption>,
    ): DbBrandPosProductOptionImportMetadata? {
        return BrandPosProductOptionImportMetadataQueries.getImportMetadataForPosProductOptionIds(
            session = session,
            brandLinkId = dbBrandLink.id,
            posProductOptionIds = listOf(posProductOptionId),
        )[posProductOptionId]
    }
}
