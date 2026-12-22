package com.faire.catalogs.localization

import com.faire.catalogs.localization.jobs.MachineTranslatedFieldJob
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.core.env.ServiceName
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableField
import com.faire.localization.TranslationSource
import com.faire.persistence.ReadSession
import com.faire.persistence.TransactionRetryStrategy
import com.faire.persistence.Transactor
import com.faire.proto.languages.Language
import com.faire.settings.LocalizationSetting.DEFAULT_MACHINE_TRANSLATION_SOURCE
import com.faire.settings.Settings
import com.faire.translations.SynchronousMachineTranslationRequest
import com.faire.translations.SynchronousMachineTranslationResult
import com.faire.translations.SynchronousTranslationClient
import com.faire.translations.metrics.TranslationPurpose.FIELD_JOB_HANDLER
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration
import javax.persistence.OptimisticLockException

private val logger = Logger.getLogger(ProductArea.TRANSLATIONS)
private const val MAX_TRANSLATED_PRODUCT_NAME_LENGTH = 255

@Singleton
@TagProductArea(ProductArea.TRANSLATIONS)
internal class MachineTranslatedFieldJobHandler @Inject constructor(
    private val serviceName: ServiceName,
    private val settings: Settings,
    private val synchronousTranslationClient: SynchronousTranslationClient,
    private val transactor: Transactor,
) : JobHandler<MachineTranslatedFieldJob> {
    override fun handle(job: MachineTranslatedFieldJob): JobRun {
        try {
            val productData = transactor.callPrimaryReadOnly { session ->
                val entity = ProductQueries.findByToken(session, job.productToken)
                ProductData.create(session, entity)
            } ?: return JobRun.skip()

            val machineTranslatedEnglishName = getMachineTranslatedEnglish(productData.name, LocalizableField.PRODUCTS__NAME)
            val machineTranslatedEnglishDescription = productData.description?.let {
                getMachineTranslatedEnglish(it, LocalizableField.PRODUCTS__DESCRIPTION)
            }

            if (productData.name.currentText == machineTranslatedEnglishName
                && productData.description?.currentText == machineTranslatedEnglishDescription
            ) {
                return JobRun.skip("machine translations didn't change")
            }

            transactor.callPrimary(retryStrategy = TransactionRetryStrategy.NO_RETRIES) { session ->
                val entity = ProductQueries.findByToken(session, job.productToken)
                val updatedMachineTranslatedFieldData = ProductData.create(session, entity)
                if (updatedMachineTranslatedFieldData != productData) return@callPrimary

                // TODO(FD-269709): Refactor this when we can specify the max translated length on the request
                // The product name has a fixed length of 255 chars, however product names near the max length
                // can be larger than 255 when translated. This is a stopgap until we can specify the max length
                entity.machineTranslatedEnglishName =
                    machineTranslatedEnglishName.take(MAX_TRANSLATED_PRODUCT_NAME_LENGTH)
                entity.machineTranslatedEnglishDescription = machineTranslatedEnglishDescription
                session.update(entity)
            }
            return JobRun.done("Updated machine translation fields")
        } catch (e: OptimisticLockException) {
            return JobRun.tryLater(
                cause = e,
                duration = Duration.ofSeconds(30),
            )
        } catch (e: MachineTranslationFailedException) {
            return JobRun.tryLater(
                cause = e,
                duration = Duration.ofSeconds(30),
            )
        }
    }

    private fun getMachineTranslatedEnglish(
        fieldData: ProductData.MachineTranslatedFieldData,
        field: LocalizableField,
    ): String {
        val isClonedSourceText = fieldData.englishTranslationSource == TranslationSource.OVERRIDE &&
            fieldData.englishTranslation == fieldData.sourceText
        return if (isClonedSourceText) {
            getMachineTranslation(fieldData, field)
        } else {
            fieldData.englishTranslation
        }
    }

    private fun getMachineTranslation(
        productData: ProductData.MachineTranslatedFieldData,
        field: LocalizableField,
    ): String {
        val sourceLocale = LocaleKey.Companion.fromLanguageByDefaultCountry(productData.sourceLanguage)

        val result = synchronousTranslationClient.requestMachineTranslation(
            request = SynchronousMachineTranslationRequest(
                sourceLocaleKey = sourceLocale.toProto(),
                targetLocaleKey = LocaleKey.Companion.ENGLISH.toProto(),
                sourceContent = productData.sourceText,
                terminologyFileNames = setOf(),
                translationSourceToUse = settings.get(DEFAULT_MACHINE_TRANSLATION_SOURCE),
                field = field,
            ),
            serviceName = serviceName.toString(),
            purpose = FIELD_JOB_HANDLER,
        )
        if (result !is SynchronousMachineTranslationResult.Success) {
            logger.error(
                "Exception ${result.extractErrorMessage()} " +
                    "when translating text: ${productData.sourceText} from ${sourceLocale.toLocaleId()}",
            )
        }

        return result.extractTranslation()
            ?: throw MachineTranslationFailedException(
                "Machine translation to English failed for text from ${sourceLocale.toLocaleId()}",
            )
    }

    private data class ProductData(
        val name: MachineTranslatedFieldData,
        val description: MachineTranslatedFieldData?,
    ) {
        data class MachineTranslatedFieldData(
            val currentText: String?,
            val sourceLanguage: Language,
            val sourceText: String,
            val englishTranslation: String,
            val englishTranslationSource: TranslationSource,
        )

        companion object {
            fun create(session: ReadSession, dbProduct: DbCatalogProduct): ProductData? {
                // we are getting english translations from englishLocalizedData to save money on Amazon Translate
                val englishLocalizedData = dbProduct.getLocalizedDataForLocale(LocaleKey.Companion.ENGLISH)
                val sourceLanguage = dbProduct.getOriginalLocaleKey()!!.language

                if (englishLocalizedData == null) {
                    logger.info {
                        "englishLocalizedData is null when trying to set machine translated fields"
                    }
                    return null
                }

                val productName = MachineTranslatedFieldData(
                    currentText = dbProduct.machineTranslatedEnglishName,
                    sourceLanguage = sourceLanguage,
                    sourceText = dbProduct.getUntranslatedName(),
                    englishTranslation = englishLocalizedData.nameTranslation.text,
                    englishTranslationSource = englishLocalizedData.nameTranslation.source,
                )

                return if (dbProduct.description == null && englishLocalizedData.descriptionTranslation != null) {
                    logger.info("product ${dbProduct.token} has a description translation but no description")
                    ProductData(
                        name = productName,
                        description = null,
                    )
                } else {
                    ProductData(
                        name = productName,
                        description = englishLocalizedData.descriptionTranslation?.let { dbTranslation ->
                            MachineTranslatedFieldData(
                                currentText = dbProduct.machineTranslatedEnglishDescription,
                                sourceLanguage = sourceLanguage,
                                sourceText = dbProduct.getUntranslatedDescription()!!,
                                englishTranslation = dbTranslation.text,
                                englishTranslationSource = dbTranslation.source,
                            )
                        },
                    )
                }
            }
        }
    }
}

private class MachineTranslationFailedException(message: String) : RuntimeException(message)
