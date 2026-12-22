package com.faire.shop_integration.faire.brand.sync.content_sync

import com.faire.catalogs.proto.UpdateProductRequest
import com.faire.changetracking.ChangeSet
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.common.runIf
import com.faire.common.toToken
import com.faire.core.jobqueue.JobHandler.SkipJobException
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fieldmask.FieldMaskBuilder
import com.faire.persistence.Id
import com.faire.proto.measurements.Measurements
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import com.faire.shop_integration.converters.ShopifyGtinConversion
import com.faire.shop_integration.faire.brand.sync.content_sync.BrandProductContentSyncService.ContentSyncSettings
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.google.protobuf.faire.FieldMask
import com.google.protobuf.faire.isEmpty
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_CONTENT_SYNC)

/**
 * Decides which product- and option-level fields belong in a Shopify -> Faire content sync
 * update, given the current [ContentSyncSettings], the caller's [ContentSyncField] scope, and
 * what actually changed. Pure decision logic extracted from [FaireProductContentChangedJobHandler]
 * so every field/branch combination can be covered by fast unit tests instead of full sync runs.
 */
@Singleton
internal class ContentSyncUpdateMaskCalculator @Inject constructor(
    private val nonImageContentSyncValidator: NonImageContentSyncValidator,
) {
    fun shouldPushOptionLevelFields(
        pushAllContent: Boolean,
        changeSet: ChangeSet?,
        contentSyncSettings: ContentSyncSettings,
        fields: Set<ContentSyncField>?,
    ): Boolean {
        if (pushAllContent || changeSet == null) {
            return ContentSyncField.OPTION_LEVEL_OPTION_MASK_FIELDS.any {
                fields.includes(it) && contentSyncSettings.isEnabled(it)
            }
        }

        return nonImageContentSyncValidator.hasAnyEnabledOptionLevelFieldChanged(
            changeSet = changeSet,
            contentSyncSettings = contentSyncSettings,
        )
    }

    fun shouldPushWeight(
        pushAllContent: Boolean,
        changeSet: ChangeSet?,
        contentSyncSettings: ContentSyncSettings,
        fields: Set<ContentSyncField>?,
    ): Boolean {
        return fields.includes(ContentSyncField.WEIGHT) &&
            contentSyncSettings.isEnabled(ContentSyncField.WEIGHT) &&
            (pushAllContent || changeSet?.let { ContentSyncField.WEIGHT.hasChangedIn(it) } == true)
    }

    /**
     * @throws SkipJobException when, after applying [fields] and [contentSyncSettings], no field
     * ends up in the resulting update mask.
     */
    fun buildUpdateRequest(
        brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
        brandProductUpdateWithoutFieldMask: BrandProductUpdate,
        productOptionTokenToPosOptionId: Map<Token<PRODUCT_OPTION>, Id<DbPosProductOption>>,
        invalidGtinsByProductOptionToken: Map<Token<PRODUCT_OPTION>, ShopifyGtinConversion.Invalid>,
        existingFaireMeasurementsByOptionToken: Map<Token<PRODUCT_OPTION>, Measurements>,
        shouldSyncOptionLevelFields: Boolean,
        pushAllContent: Boolean,
        changeSet: ChangeSet?,
        contentSyncSettings: ContentSyncSettings,
        fields: Set<ContentSyncField>?,
    ): UpdateProductRequest {
        val optionUpdates = if (shouldSyncOptionLevelFields) {
            addOptionUpdateMaskToOptions(
                brandLinkToken = brandLinkToken,
                faireProductToken = brandProductUpdateWithoutFieldMask.token,
                brandProductOptionUpdates = brandProductUpdateWithoutFieldMask.options,
                productOptionTokenToPosOptionId = productOptionTokenToPosOptionId,
                invalidGtinsByProductOptionToken = invalidGtinsByProductOptionToken,
                existingFaireMeasurementsByOptionToken = existingFaireMeasurementsByOptionToken,
                pushAllContent = pushAllContent,
                changeSet = changeSet,
                contentSyncSettings = contentSyncSettings,
                fields = fields,
            )
        } else {
            listOf()
        }

        val nameChanged = changeSet?.containsProperty(DbPosProduct::name) == true
        val descriptionChanged = changeSet?.containsProperty(DbPosProduct::description) == true
        val countryOfOriginChanged =
            changeSet?.anyUpdatedItemHasPropertyChange(DbPosProduct::options, DbPosProductOption::countryOfOrigin) == true

        val brandProductUpdate = brandProductUpdateWithoutFieldMask.copy(
            options = optionUpdates,
            updateMask = FieldMaskBuilder<BrandProductUpdate>()
                .runIf(
                    fields.includes(ContentSyncField.NAME) &&
                        contentSyncSettings.isEnabled(ContentSyncField.NAME) && (pushAllContent || nameChanged),
                ) {
                    add(BrandProductUpdate::name)
                }
                .runIf(
                    fields.includes(ContentSyncField.DESCRIPTION) &&
                        contentSyncSettings.isEnabled(ContentSyncField.DESCRIPTION) && (pushAllContent || descriptionChanged),
                ) {
                    add(BrandProductUpdate::description)
                }
                // Shopify stores the countryOfOrigin at the option level, but faire's madeInCountry is at the product level
                .runIf(
                    fields.includes(ContentSyncField.COUNTRY_OF_ORIGIN) &&
                        contentSyncSettings.isEnabled(ContentSyncField.COUNTRY_OF_ORIGIN) &&
                        (pushAllContent || countryOfOriginChanged),
                ) {
                    add(BrandProductUpdate::madeInCountry)
                }
                .runIf(optionUpdates.isNotEmpty()) {
                    add(BrandProductUpdate::options)
                }
                .build(),
        )

        // An empty mask already implies no option updates: the options path is only added to the mask when
        // optionUpdates is non-empty (see .runIf(optionUpdates.isNotEmpty()) above).
        val updateMask = brandProductUpdate.updateMask
        val hasNoFieldsToSync = updateMask == null || updateMask.isEmpty()
        if (hasNoFieldsToSync) {
            throw SkipJobException("No content fields to push after applying field scope")
        }

        return UpdateProductRequest(
            product = brandProductUpdate,
        )
    }

    private fun addOptionUpdateMaskToOptions(
        brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
        faireProductToken: String?,
        brandProductOptionUpdates: List<BrandProductOptionUpdate>,
        productOptionTokenToPosOptionId: Map<Token<PRODUCT_OPTION>, Id<DbPosProductOption>>,
        invalidGtinsByProductOptionToken: Map<Token<PRODUCT_OPTION>, ShopifyGtinConversion.Invalid>,
        existingFaireMeasurementsByOptionToken: Map<Token<PRODUCT_OPTION>, Measurements>,
        pushAllContent: Boolean,
        changeSet: ChangeSet?,
        contentSyncSettings: ContentSyncSettings,
        fields: Set<ContentSyncField>?,
    ): List<BrandProductOptionUpdate> {
        val optionsChangeSet = changeSet?.get(DbPosProduct::options)
        return brandProductOptionUpdates.mapNotNull { option ->
            val faireProductOptionToken = option.token?.toToken<PRODUCT_OPTION>()
                ?: return@mapNotNull null
            val posOptionId = productOptionTokenToPosOptionId[faireProductOptionToken]
                ?: return@mapNotNull null
            val invalidGtin = invalidGtinsByProductOptionToken[faireProductOptionToken]
            val optionChangeSet = optionsChangeSet?.updated?.get(posOptionId)

            if (!pushAllContent && optionChangeSet == null) {
                return@mapNotNull null
            }

            val upcChanged = optionChangeSet?.containsProperty(DbPosProductOption::upc) == true
            val shouldSyncInvalidGtin = invalidGtin != null &&
                fields.includes(ContentSyncField.UPC) &&
                contentSyncSettings.isEnabled(ContentSyncField.UPC) && (pushAllContent || upcChanged)
            if (shouldSyncInvalidGtin) {
                logger.warn(
                    message = "Skipping invalid Shopify GTIN during content sync",
                    metadata = CustomLogDetails.metadata(
                        "brandLinkToken" to brandLinkToken,
                        "posProductOptionId" to posOptionId,
                        "faireProductOptionToken" to faireProductOptionToken,
                        "upc" to invalidGtin.rawUpc,
                        "gtinValidationError" to invalidGtin.validationError,
                    ),
                )
            }

            val massChanged = optionChangeSet?.containsProperty(DbPosProductOption::mass) == true ||
                optionChangeSet?.containsProperty(DbPosProductOption::mass_unit) == true
            val shouldSyncWeight = fields.includes(ContentSyncField.WEIGHT) &&
                contentSyncSettings.isEnabled(ContentSyncField.WEIGHT) && (pushAllContent || massChanged)
            val isMissingOnFaire = faireProductOptionToken !in existingFaireMeasurementsByOptionToken
            if (shouldSyncWeight && isMissingOnFaire) {
                logger.warn(
                    message = "Skipping weight sync for option not found on Faire during content sync",
                    metadata = CustomLogDetails.metadata(
                        "brandLinkToken" to brandLinkToken,
                        "faireProductToken" to faireProductToken.orEmpty(),
                        "faireProductOptionToken" to faireProductOptionToken,
                    ),
                )
            }

            val fieldMask = buildOptionUpdateMask(
                pushAllContent = pushAllContent,
                optionChangeSet = optionChangeSet,
                hasInvalidGtin = invalidGtin != null,
                shouldSyncWeight = shouldSyncWeight && !isMissingOnFaire,
                contentSyncSettings = contentSyncSettings,
                fields = fields,
            ) ?: return@mapNotNull null

            option.copy(updateMask = fieldMask)
        }
    }

    private fun buildOptionUpdateMask(
        pushAllContent: Boolean,
        optionChangeSet: ChangeSet?,
        hasInvalidGtin: Boolean,
        shouldSyncWeight: Boolean,
        contentSyncSettings: ContentSyncSettings,
        fields: Set<ContentSyncField>?,
    ): FieldMask? {
        val skuChanged = optionChangeSet?.containsProperty(DbPosProductOption::sku) == true
        val upcChanged = optionChangeSet?.containsProperty(DbPosProductOption::upc) == true
        val hscChanged = optionChangeSet?.containsProperty(DbPosProductOption::harmonized_system_code) == true

        val fieldMask = FieldMaskBuilder<BrandProductOptionUpdate>()
            .runIf(
                fields.includes(ContentSyncField.SKU) &&
                    contentSyncSettings.isEnabled(ContentSyncField.SKU) && (pushAllContent || skuChanged),
            ) {
                add(BrandProductOptionUpdate::brandCode)
            }
            .runIf(
                shouldAddGtinToOptionUpdateMask(
                    fields = fields,
                    contentSyncSettings = contentSyncSettings,
                    pushAllContent = pushAllContent,
                    upcChanged = upcChanged,
                    hasInvalidGtin = hasInvalidGtin,
                ),
            ) {
                add(BrandProductOptionUpdate::gtin)
            }
            .runIf(
                fields.includes(ContentSyncField.HARMONIZED_SYSTEM_CODE) &&
                    contentSyncSettings.isEnabled(ContentSyncField.HARMONIZED_SYSTEM_CODE) && (pushAllContent || hscChanged),
            ) {
                add(BrandProductOptionUpdate::tariffCode)
            }
            .runIf(shouldSyncWeight) {
                add(BrandProductOptionUpdate::measurements)
            }
            .build()

        if (fieldMask.isEmpty()) {
            return null
        }

        return fieldMask
    }

    private fun shouldAddGtinToOptionUpdateMask(
        fields: Set<ContentSyncField>?,
        contentSyncSettings: ContentSyncSettings,
        pushAllContent: Boolean,
        upcChanged: Boolean,
        hasInvalidGtin: Boolean,
    ): Boolean {
        return fields.includes(ContentSyncField.UPC) &&
            contentSyncSettings.isEnabled(ContentSyncField.UPC) && (pushAllContent || upcChanged) &&
            !hasInvalidGtin
    }
}
