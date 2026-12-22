package com.faire.catalogs.localization

import com.faire.catalogs.localization.jobs.CatalogsUpdateMachineTranslatedEnglishFieldJob
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.settings.CatalogsTranslatedStringsSettings.ENABLE_MACHINE_TRANSLATED_ENGLISH_FIELD_UPDATE_FROM_TRANSLATOR_EVENT_260717
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.localization.persistence.LocalizationDataAccessor
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocalizableField
import com.faire.localization.LocalizableStringId
import com.faire.persistence.Transactor
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.TRANSLATIONS)
private const val MAX_TRANSLATED_PRODUCT_NAME_LENGTH = 255

@Singleton
@TagProductArea(ProductArea.TRANSLATIONS)
internal class CatalogsUpdateMachineTranslatedEnglishFieldJobHandler @Inject constructor(
    private val transactor: Transactor,
    private val settings: Settings,
    private val localizationDataAccessor: LocalizationDataAccessor,
) : JobHandler<CatalogsUpdateMachineTranslatedEnglishFieldJob> {
    override fun handle(job: CatalogsUpdateMachineTranslatedEnglishFieldJob): JobRun {
        val localizableStringId = transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByTokenOrNull(session, job.productToken)
            if (dbProduct == null) {
                logger.warn("Translation completed write-back: product ${job.productToken.id} not found")
                return@callPrimaryReadOnly null
            }

            val stringId = when (job.field) {
                LocalizableField.PRODUCTS__NAME -> dbProduct.nameLocalizableStringId
                LocalizableField.PRODUCTS__DESCRIPTION -> dbProduct.descriptionLocalizableStringId
                else -> null
            }
            if (stringId == null) {
                logger.warn("Translation completed write-back: unsupported field ${job.field}")
                return@callPrimaryReadOnly null
            }

            LocalizableStringId(
                rootEntityId = dbProduct.token.id,
                field = job.field,
                stringId = stringId.value,
            )
        } ?: return JobRun.done()

        val sourceVersion = localizationDataAccessor.getUserSourceTranslation(localizableStringId)?.version
        if (sourceVersion != job.version) {
            return JobRun.done()
        }

        val enabled = settings.get(
            job.productToken,
            ENABLE_MACHINE_TRANSLATED_ENGLISH_FIELD_UPDATE_FROM_TRANSLATOR_EVENT_260717,
        )
        if (!enabled) {
            return JobRun.done()
        }

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByTokenOrNull(session, job.productToken)
            if (dbProduct == null) {
                logger.warn("Translation completed write-back: product ${job.productToken.id} not found")
                return@callPrimary
            }

            when (job.field) {
                LocalizableField.PRODUCTS__NAME ->
                    dbProduct.machineTranslatedEnglishName = job.translatedText.take(MAX_TRANSLATED_PRODUCT_NAME_LENGTH)
                LocalizableField.PRODUCTS__DESCRIPTION ->
                    dbProduct.machineTranslatedEnglishDescription = job.translatedText
                else -> return@callPrimary
            }
            session.update(dbProduct)
        }
        return JobRun.done()
    }
}
