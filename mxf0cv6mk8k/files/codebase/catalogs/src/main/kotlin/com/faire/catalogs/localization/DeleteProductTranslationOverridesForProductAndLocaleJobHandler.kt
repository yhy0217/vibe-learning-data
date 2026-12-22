package com.faire.catalogs.localization

import com.faire.catalogs.localization.jobs.DeleteProductTranslationOverridesForProductAndLocaleJob
import com.faire.catalogs.localization.service.ProductTranslationOverrideManager
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.localization.InternalTranslationOverride
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.TranslationSource
import com.faire.persistence.Transactor
import com.faire.proto.data.Product
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.TRANSLATIONS)
internal class DeleteProductTranslationOverridesForProductAndLocaleJobHandler @Inject constructor(
    private val transactor: Transactor,
    private val productTranslationOverrideManager: ProductTranslationOverrideManager,
) : JobHandler<DeleteProductTranslationOverridesForProductAndLocaleJob> {
    override fun handle(job: DeleteProductTranslationOverridesForProductAndLocaleJob): JobRun {
        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(
                session = session,
                token = job.productToken,
            )
            val dbTranslations = dbProduct.getLocalizedDataForLocale(job.localeKey)?.getTranslations()
                ?: return@callPrimary

            val overrideTranslations = dbTranslations.filter { it.source == TranslationSource.OVERRIDE }

            val internalTranslationOverrides = overrideTranslations.map { dbTranslation ->
                InternalTranslationOverride(
                    fieldName = getFieldNameFromColumnName(dbTranslation.localizableEntityColumnName),
                    value = null,
                    localeKey = job.localeKey,
                )
            }

            productTranslationOverrideManager.overrideTranslations(
                session = session,
                dbLocalizableEntity = dbProduct,
                translationOverrides = internalTranslationOverrides,
            )
        }
        return JobRun.done()
    }

    private fun getFieldNameFromColumnName(
        columnName: String,
    ): String {
        val fieldName = when (columnName) {
            "name" -> Product.TranslatableField.NAME
            "description" -> Product.TranslatableField.DESCRIPTION
            "short_description" -> Product.TranslatableField.SHORT_DESCRIPTION
            else -> Product.TranslatableField.TRANSLATABLE_FIELD_UNKNOWN
        }
        return fieldName.name
    }
}
