package com.faire.catalogs.products

import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.customization.service.ProductCustomizationService
import com.faire.catalogs.products.service.ProductValidator
import com.faire.catalogs.products.service.ProductVariationManager
import com.faire.catalogs.products.service.ProductVariationValidator
import com.faire.catalogs.products.validation.service.BrandProductUpdateValidator
import com.faire.catalogs.products.validation.service.asValidatedOptionData
import com.faire.catalogs.products.validation.service.toSemiValidatedProductData
import com.faire.catalogs.products.validation.service.toValidatedProductDataBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.WireAdapter
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fieldmask.FieldMaskTree
import com.faire.localization.DbTranslation
import com.faire.localization.LocaleKey
import com.faire.localization.TranslationSource
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Job to update a product with bad translations.
 */
internal data class UpdateProductWithBadTranslationsJob(
    val productToken: Token<PRODUCT>,
    val localeKey: LocaleKey,
) : MqJob

/**
 * Updates a product with bad translations.
 */
@TagProductArea(ProductArea.TRANSLATIONS)
@Singleton
internal class UpdateProductWithBadTranslationsJobHandler @Inject constructor(
    private val productCustomizationService: ProductCustomizationService,
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
    private val variationManager: ProductVariationManager,
    private val productVariationValidator: ProductVariationValidator,
) : JobHandler<UpdateProductWithBadTranslationsJob> {
    override fun handle(job: UpdateProductWithBadTranslationsJob): JobRun {
        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, job.productToken)
            val localizedData = dbProduct.getLocalizedDataForLocale(job.localeKey)
            val originalLocaleData = dbProduct.getDataForOriginalLocale()

            // If the field has an translation override for the target locale of the job, we should respect
            // the overrides. Otherwise, the translation for the target locale should be the untranslated
            // content (user provided)
            if (localizedData?.nameTranslation?.source != TranslationSource.OVERRIDE) {
                dbProduct.setName(
                    session = session,
                    newName = dbProduct.getUntranslatedName(),
                    localeKey = job.localeKey,
                )
            } else {
                updateTranslationSources(
                    session = session,
                    newUserTranslation = localizedData.nameTranslation,
                    originalUserTranslation = originalLocaleData?.nameTranslation,
                )
            }

            if (localizedData?.descriptionTranslation?.source != TranslationSource.OVERRIDE) {
                dbProduct.setDescription(
                    session = session,
                    newDescription = dbProduct.getUntranslatedDescription(),
                    localeKey = job.localeKey,
                )
                // description is nullable, so setDescription can take setNullableField's create branch, which inserts
                // the new source=USER row via session.save with no update event. Only name uses setNonNullableField
                // (update-only); the create branch skips the update-path demotion in TranslationRequestService, leaving
                // the original locale's source=USER row in place -- two source=USER rows for one column, which
                // dead-letters getSource().uniqueResult() in BatchProcessMachineTranslationResultsJobHandler. Demote the
                // previous source here so the create path enforces the single-USER invariant like the update path.
                demotePreviousUserSource(
                    session = session,
                    newSourceLocaleKey = job.localeKey,
                    previousSource = originalLocaleData?.descriptionTranslation,
                )
            } else {
                updateTranslationSources(
                    session = session,
                    newUserTranslation = localizedData.descriptionTranslation,
                    originalUserTranslation = originalLocaleData?.descriptionTranslation,
                )
            }

            if (localizedData?.shortDescriptionTranslation?.source != TranslationSource.OVERRIDE) {
                dbProduct.setShortDescription(
                    session = session,
                    newShortDescription = dbProduct.shortDescription,
                    localeKey = job.localeKey,
                )
                // short_description has the same nullable setNullableField create-branch gap as description above;
                // demote the previous source so the create path enforces the single-USER invariant like the update
                // path.
                demotePreviousUserSource(
                    session = session,
                    newSourceLocaleKey = job.localeKey,
                    previousSource = originalLocaleData?.shortDescriptionTranslation,
                )
            } else {
                updateTranslationSources(
                    session = session,
                    newUserTranslation = localizedData.shortDescriptionTranslation,
                    originalUserTranslation = originalLocaleData?.shortDescriptionTranslation,
                )
            }
        }

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, job.productToken)
            val dbMutableProductOptions = dbProduct.getNonDeletedOptions()

            val variationMap = ProductVariationMap(
                entries = dbProduct.variationMap.entries.map { dbMutableProductVariationMapEntry ->
                    ProductVariationMap.Entry(
                        name = dbMutableProductVariationMapEntry.name.normalizedName,
                        type = dbMutableProductVariationMapEntry.type,
                        values = dbMutableProductVariationMapEntry.values,
                        entryValues = dbMutableProductVariationMapEntry.valueEntries.map { wireAdapter.toWire(it) },
                    )
                },
            )

            val updatedProduct = BrandProductUpdate(
                token = job.productToken.id,
                options = dbMutableProductOptions.map { dbMutableProductOption ->
                    BrandProductOptionUpdate(
                        token = dbMutableProductOption.token.id,
                        variations = dbMutableProductOption.getOrderedVariations().map { dbProductOptionVariation ->
                            ProductVariation(
                                name = dbProductOptionVariation.name,
                                value_ = dbProductOptionVariation.value,
                                type = dbProductOptionVariation.type,
                            )
                        },
                    )
                },
                variationMap = variationMap,
            )

            val validationContext = BrandProductUpdateValidator.ValidationContext(
                productUpdate = updatedProduct,
                updateMask = FieldMaskTree.create(updatedProduct.updateMask),
                validationFor = ProductValidator.ValidationFor.PRE_UPDATE,
                productCreationSource = null,
                validatedProductDataBuilder = updatedProduct.toValidatedProductDataBuilder(),
            )
            productVariationValidator.validate(validationContext).throwIfErrors()
            variationManager.validateAndUpdateProductVariationMap(
                session = session,
                dbProduct = dbProduct,
                product = updatedProduct.toSemiValidatedProductData(
                    validatedOptions = updatedProduct.options.asValidatedOptionData(),
                ),
                localeKey = job.localeKey,
                updateMask = FieldMaskTree.allFields(),
            )
        }

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, job.productToken)
            val options = dbProduct.getNonDeletedOptions()
            for (option in options) {
                val variations = option.getOrderedVariations()
                for (variation in variations) {
                    variation.setValueIfNew(session, variation.value, dbProduct.variationMap)
                }
                session.update(option)
            }
        }
        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, job.productToken)
            val dbProductCustomizations = dbProduct.getCustomizationsIncludingInactive()

            for (customization in dbProductCustomizations) {
                val updatedCustomization = wireAdapter.toWire(customization)
                    .copy(instructions = customization.instructions)

                productCustomizationService.update(
                    session = session,
                    dbProductCustomization = customization,
                    productCustomization = updatedCustomization,
                    localeKey = job.localeKey,
                    persistImprovedCustomizationFields = false,
                )
            }
            session.update(dbProduct)
        }
        return JobRun.done()
    }

    private fun updateTranslationSources(
        session: WriteSession,
        newUserTranslation: DbTranslation?,
        originalUserTranslation: DbTranslation?,
    ) {
        if (newUserTranslation == null) {
            return
        }

        if (originalUserTranslation != null) {
            originalUserTranslation.source = TranslationSource.OVERRIDE
        }

        newUserTranslation.source = TranslationSource.USER

        // We need to do both updates at the end together because if we save originalUserTranslation first and update
        //  newUserTranslation, there will be no DbBackendTranslation whose source is USER when the
        //  TranslationUpdateListener is run when saving the changes for newUserTranslation, causing translator-client's
        //  version of the listener to log an error
        if (originalUserTranslation != null) {
            session.update(originalUserTranslation)
        }
        session.update(newUserTranslation)
    }

    private fun demotePreviousUserSource(
        session: WriteSession,
        newSourceLocaleKey: LocaleKey,
        previousSource: DbTranslation?,
    ) {
        // No-op unless the previous source is a different locale still marked USER. When job.localeKey is the original
        // locale the row just set is the source, and for name/description the update-path demotion already reset the
        // previous source, so the source != USER guard falls through. Demoting to OVERRIDE matches how
        // updateTranslationSources handles the previous source, and it runs after the new source=USER row exists so
        // there is always at least one source=USER row for the column.
        if (previousSource == null || previousSource.source != TranslationSource.USER) {
            return
        }
        if (previousSource.localeKey == newSourceLocaleKey) {
            return
        }
        previousSource.source = TranslationSource.OVERRIDE
        session.update(previousSource)
    }
}
