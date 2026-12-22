package com.faire.shop_integration.faire.brand.sync.content_sync

import com.faire.changetracking.ChangeSet
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.core.jobqueue.JobHandler.SkipJobException
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.shop_integration.faire.brand.catalog.sync.ProductAutoCreationAndStatusSyncReleaseHelper
import com.faire.shop_integration.faire.brand.sync.ShopifySyncJobValidationHelper
import com.faire.shop_integration.faire.brand.sync.content_sync.BrandProductContentSyncService.ContentSyncSettings
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import jakarta.inject.Inject

/**
 * Base validator for content sync operations. Validates common requirements for syncing
 * product content from Shopify to Faire.
 */
internal abstract class BaseContentSyncValidator {
    abstract val contentTypeDescription: String

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var productAutoCreationAndStatusSyncReleaseHelper: ProductAutoCreationAndStatusSyncReleaseHelper

    /**
     * Validates whether content should be synced for a brand.
     *
     * Validates:
     * - Brand link is active and setup is complete
     * - Brand has upgraded to V2 Sales Channel
     * - Brand has relevant content sync fields enabled
     * - Enabled fields have changes (or pushAll is true)
     * - POS product is matched to exactly one Faire product
     * - Faire product is matched to exactly one POS product
     */
    fun validate(
        brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
        posProductId: Id<DbPosProduct>,
        changeSet: ChangeSet?,
        pushAll: Boolean,
    ): ValidationResult {
        return try {
            transactor.callPrimaryReadOnly { session ->
                val dbBrandLink = ShopifySyncJobValidationHelper.validateBrandLinkFromBrandLinkToken(
                    session = session,
                    brandLinkToken = brandLinkToken,
                )

                if (!productAutoCreationAndStatusSyncReleaseHelper.isReleasedForBrandLink(session, dbBrandLink)) {
                    return@callPrimaryReadOnly ValidationResult.Invalid("Brand has not upgraded to V2 Sales Channel.")
                }

                val contentSyncSettings = dbBrandLink.toContentSyncSettings()

                // If pushAll is true, we just need at least 1 relevant field enabled
                if (!hasAnyRelevantFieldEnabled(contentSyncSettings)) {
                    return@callPrimaryReadOnly ValidationResult.Invalid("Brand does not have $contentTypeDescription sync enabled.")
                }

                // If pushAll is false, we need at least 1 enabled field to have changes
                if (!pushAll && !hasAnyEnabledFieldChanged(contentSyncSettings, changeSet)) {
                    return@callPrimaryReadOnly ValidationResult.Invalid("No $contentTypeDescription changes detected.")
                }

                val faireProductToken =
                    ShopifySyncJobValidationHelper.validateShopifyProductIsMatchedToExactlyOneNonDeletedFaireProduct(
                        session = session,
                        posProductId = posProductId,
                        posLinkToken = dbBrandLink.pos_link.token,
                    )

                ShopifySyncJobValidationHelper.validateFaireProductIsMatchedToExactlyOnePosProduct(
                    session = session,
                    brandLinkId = dbBrandLink.id,
                    faireProductToken = faireProductToken,
                    posProductId = posProductId,
                )

                ValidationResult.Valid(
                    brandToken = dbBrandLink.faire_brand.token,
                    faireProductToken = faireProductToken,
                )
            }
        } catch (e: SkipJobException) {
            ValidationResult.Invalid(e.message ?: "Validation failed")
        }
    }

    /**
     * Determines whether any relevant content sync fields are enabled for this validator's content type.
     * Subclasses implement this to check for image-specific or text-specific field enablement.
     */
    internal abstract fun hasAnyRelevantFieldEnabled(contentSyncSettings: ContentSyncSettings): Boolean

    /**
     * Determines whether any enabled content sync fields have changes in the changeSet.
     * Subclasses implement this to check for image-specific or text-specific changes.
     */
    internal abstract fun hasAnyEnabledFieldChanged(
        contentSyncSettings: ContentSyncSettings,
        changeSet: ChangeSet?,
    ): Boolean

    sealed interface ValidationResult {
        fun getOrThrowSkipJobException(): Pair<Token<BRAND>, Token<PRODUCT>>

        data class Valid(
            val brandToken: Token<BRAND>,
            val faireProductToken: Token<PRODUCT>,
        ) : ValidationResult {
            override fun getOrThrowSkipJobException(): Pair<Token<BRAND>, Token<PRODUCT>> {
                return Pair(brandToken, faireProductToken)
            }
        }

        data class Invalid(val reason: String) : ValidationResult {
            override fun getOrThrowSkipJobException(): Pair<Token<BRAND>, Token<PRODUCT>> {
                throw SkipJobException(reason)
            }
        }
    }
}
