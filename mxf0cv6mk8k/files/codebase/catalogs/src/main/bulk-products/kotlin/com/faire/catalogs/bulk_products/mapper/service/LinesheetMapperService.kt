package com.faire.catalogs.bulk_products.mapper.service

import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.ENABLED_LINESHEET_INGESTION_USER_TEMPLATES
import com.faire.catalogs.bulk_products.LinesheetMapperFailureRecorder
import com.faire.catalogs.bulk_products.mapper.config.service.LinesheetMapperConfigProvider
import com.faire.catalogs.bulk_products.metrics.LinesheetMapperFailureMetric.Reason
import com.faire.catalogs.bulk_products.metrics.N41DetectionMetric
import com.faire.catalogs.bulk_products.metrics.N41DetectionMetric.Result.HIT
import com.faire.catalogs.bulk_products.metrics.N41DetectionMetric.Result.NO_MATCH
import com.faire.catalogs.bulk_products.metrics.N41DetectionMetric.Result.VALIDATION_FAILED
import com.faire.catalogs.bulk_products.n41.N41DetectionRecorder
import com.faire.catalogs.bulk_products.settings.LlmBulkUploadAndActionsExperiment
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.DOCUMENT
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea.BULK_PRODUCT_UPLOAD
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.documents.InternalDocumentClient
import com.faire.localization.LocaleKey
import com.faire.mapper.Mapper
import com.faire.mapper.MapperContext
import com.faire.mapper.MapperResult
import com.faire.mapper.common.MapperError
import com.faire.mapper.config.MapperConfig
import com.faire.mapper.input.MapperInputResult
import com.faire.mapper.match.MapperMatchResult
import com.faire.mapper.validation.MapperValidationResult
import com.faire.proto.data.BulkProductImportRun.LinesheetConfigType
import com.faire.proto.data.BulkUploadDocumentClassification
import com.faire.settings.Settings
import com.faire.xlsx.sheets.WritableSheet
import datadog.trace.api.Trace
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit
import java.io.ByteArrayInputStream

private val slowLogger = SlowLogger(Logger.getLogger(BULK_PRODUCT_UPLOAD))

/**
 * Carries the failure reason out of the S3 read so the job can attribute it to the import run after commit.
 */
internal sealed interface LinesheetMappingOutcome {
    data class Mapped(val sheets: List<WritableSheet>) : LinesheetMappingOutcome

    data class Failed(val reason: Reason) : LinesheetMappingOutcome
}

@Singleton
@TagProductArea(BULK_PRODUCT_UPLOAD)
internal class LinesheetMapperService @Inject constructor(
    private val mapper: Mapper,
    private val s3Client: S3Client,
    private val internalDocumentClient: InternalDocumentClient,
    private val builtInConfigMap: MutableMap<LinesheetConfigType, LinesheetMapperConfigProvider>,
    private val settings: Settings,
    private val llmBulkUploadAndActionsExperiment: LlmBulkUploadAndActionsExperiment,
) {
    fun matchConfig(
        locale: LocaleKey,
        documentToken: Token<DOCUMENT>,
        brandShopCurrency: CurrencyUnit,
        brandToken: Token<BRAND>,
    ): Pair<LinesheetConfigType, MapperConfig>? {
        // TODO: get possible config from database when that is implemented
        return matchBuiltInConfig(
            locale = locale,
            documentToken = documentToken,
            brandShopCurrency = brandShopCurrency,
            brandToken = brandToken,
        )
    }

    fun mapLinesheet(
        locale: LocaleKey,
        brandName: String,
        brandToken: Token<BRAND>,
        documentToken: Token<DOCUMENT>,
        configType: LinesheetConfigType,
        brandShopCurrency: CurrencyUnit,
    ): List<WritableSheet>? {
        val outcome = mapLinesheetWithOutcome(locale, brandName, brandToken, documentToken, configType, brandShopCurrency)
        return (outcome as? LinesheetMappingOutcome.Mapped)?.sheets
    }

    fun mapLinesheetWithOutcome(
        locale: LocaleKey,
        brandName: String,
        brandToken: Token<BRAND>,
        documentToken: Token<DOCUMENT>,
        configType: LinesheetConfigType,
        brandShopCurrency: CurrencyUnit,
    ): LinesheetMappingOutcome {
        val outcome = mapDocument(
            locale = locale,
            brandName = brandName,
            brandToken = brandToken,
            documentToken = documentToken,
            configType = configType,
            brandShopCurrency = brandShopCurrency,
        )
        if (outcome is LinesheetMappingOutcome.Failed) {
            LinesheetMapperFailureRecorder.record(
                reason = outcome.reason,
                linesheetType = configType,
                brandToken = brandToken,
                documentToken = documentToken,
            )
        }
        return outcome
    }

    private fun mapDocument(
        locale: LocaleKey,
        brandName: String,
        brandToken: Token<BRAND>,
        documentToken: Token<DOCUMENT>,
        configType: LinesheetConfigType,
        brandShopCurrency: CurrencyUnit,
    ): LinesheetMappingOutcome {
        if (isN41Blocked(configType, brandToken)) {
            return LinesheetMappingOutcome.Failed(Reason.BLOCKED)
        }

        val s3FileName = internalDocumentClient.getFileNamesByTokens(listOf(documentToken))[documentToken]

        if (s3FileName.isNullOrBlank()) {
            return LinesheetMappingOutcome.Failed(Reason.DOCUMENT_MISSING)
        }

        val config = builtInConfigMap[configType]?.get(locale, brandShopCurrency)
            ?: return LinesheetMappingOutcome.Failed(Reason.CONFIG_MISSING)

        return s3Client.getDocument<LinesheetMappingOutcome>(s3FileName) { inputStream ->
            val resettableStream = if (inputStream.markSupported()) {
                inputStream
            } else {
                ByteArrayInputStream(inputStream.readAllBytes())
            }
            val mapperInput = mapper.parseInput(config, resettableStream)
            if (configType == LinesheetConfigType.N41_LINESHEET &&
                mapper.matchInputToConfig(config, mapperInput) !is MapperMatchResult.Match
            ) {
                return@getDocument LinesheetMappingOutcome.Failed(Reason.NO_MATCH)
            }

            if (mapper.validateInput(config, mapperInput) is MapperValidationResult.Error) {
                return@getDocument LinesheetMappingOutcome.Failed(Reason.VALIDATION_FAILED)
            }

            val mapperResult = mapper.executeMapping(
                config = config,
                input = mapperInput,
                context = MapperContext(
                    brandName = brandName,
                    brandToken = brandToken,
                ),
            )
            when (mapperResult) {
                is MapperResult.Success -> LinesheetMappingOutcome.Mapped(mapperResult.result.sheets)
                is MapperResult.Error -> LinesheetMappingOutcome.Failed(Reason.MAPPING_FAILED)
            }
        } ?: LinesheetMappingOutcome.Failed(Reason.MAPPING_FAILED)
    }

    @Trace
    private fun matchBuiltInConfig(
        locale: LocaleKey,
        documentToken: Token<DOCUMENT>,
        brandShopCurrency: CurrencyUnit,
        brandToken: Token<BRAND>,
    ): Pair<LinesheetConfigType, MapperConfig>? {
        val s3FileName = internalDocumentClient.getFileNamesByTokens(listOf(documentToken))[documentToken]

        if (s3FileName.isNullOrBlank()) {
            return null
        }

        return s3Client.getDocument(s3FileName) { inputStream ->
            val enabledTemplates = enabledUserTemplatesKnownToThisBuild()
                .map { it.toLinesheetConfigType() }
                .filterNot { isN41Blocked(it, brandToken) }
            val resettableStream = if (inputStream.markSupported()) {
                inputStream
            } else {
                ByteArrayInputStream(inputStream.readAllBytes())
            }
            for (configType in enabledTemplates) {
                resettableStream.reset()
                val config = builtInConfigMap[configType]?.get(locale, brandShopCurrency) ?: continue
                val input = mapper.parseInput(config, resettableStream)
                val matchResult = mapper.matchInputToConfig(config, input)
                if (matchResult is MapperMatchResult.NoMatch) {
                    recordIfN41(configType, brandToken, documentToken, input, NO_MATCH, matchResult.error)
                    continue
                }

                val validationResult = mapper.validateInput(config, input)
                if (validationResult is MapperValidationResult.Error) {
                    recordIfN41(configType, brandToken, documentToken, input, VALIDATION_FAILED, validationResult.error)
                    continue
                }

                recordIfN41(configType, brandToken, documentToken, input, HIT)
                return@getDocument configType to config
            }

            null
        }
    }

    private fun recordIfN41(
        configType: LinesheetConfigType,
        brandToken: Token<BRAND>,
        documentToken: Token<DOCUMENT>,
        input: MapperInputResult,
        result: N41DetectionMetric.Result,
        missReason: MapperError? = null,
    ) {
        if (configType != LinesheetConfigType.N41_LINESHEET) return
        N41DetectionRecorder.record(
            brandToken = brandToken,
            documentToken = documentToken,
            input = input,
            result = result,
            missReason = missReason,
        )
    }

    private fun enabledUserTemplatesKnownToThisBuild(): List<BulkUploadDocumentClassification> {
        val configuredTemplates: Set<BulkUploadDocumentClassification?> =
            settings.get(ENABLED_LINESHEET_INGESTION_USER_TEMPLATES)
        val knownTemplates = configuredTemplates.filterNotNull()
        if (knownTemplates.size < configuredTemplates.size) {
            slowLogger.warn("linesheet-unknown-enabled-template") {
                "ENABLED_LINESHEET_INGESTION_USER_TEMPLATES names a template this build does not define, skipping it"
            }
        }
        return knownTemplates
    }

    private fun isN41Blocked(configType: LinesheetConfigType, brandToken: Token<BRAND>): Boolean {
        return configType == LinesheetConfigType.N41_LINESHEET && !llmBulkUploadAndActionsExperiment.isEnabled(brandToken)
    }
}

internal fun BulkUploadDocumentClassification.toLinesheetConfigType(): LinesheetConfigType {
    return when (this) {
        BulkUploadDocumentClassification.ETSY_TEMPLATE -> LinesheetConfigType.ETSY_LINESHEET
        BulkUploadDocumentClassification.FAIRE_LEGACY_MULTI_IMAGE_COLUMN_TEMPLATE,
        -> LinesheetConfigType.FAIRE_LEGACY_MULTI_IMAGE_COLUMN_LINESHEET
        BulkUploadDocumentClassification.FAIRE_TEMPLATE -> LinesheetConfigType.FAIRE_LINESHEET
        BulkUploadDocumentClassification.WOO_COMMERCE_TEMPLATE -> LinesheetConfigType.WOO_COMMERCE_LINESHEET
        BulkUploadDocumentClassification.SHOPIFY_TEMPLATE -> LinesheetConfigType.SHOPIFY_LINESHEET
        BulkUploadDocumentClassification.N41_TEMPLATE -> LinesheetConfigType.N41_LINESHEET
        BulkUploadDocumentClassification.BULK_UPLOAD_DOCUMENT_CLASSIFICATION_UNKNOWN,
        BulkUploadDocumentClassification.USER_TEMPLATE,
        BulkUploadDocumentClassification.ERROR,
        -> LinesheetConfigType.LINESHEET_CONFIG_TYPE_UNKNOWN
    }
}
