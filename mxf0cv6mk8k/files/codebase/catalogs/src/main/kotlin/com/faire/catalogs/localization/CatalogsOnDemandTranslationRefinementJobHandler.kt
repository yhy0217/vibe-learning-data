package com.faire.catalogs.localization

import com.faire.catalogs.localization.jobs.CatalogsOnDemandTranslationRefinementJob
import com.faire.catalogs.localization.jobs.CatalogsWriteOnDemandTranslationJob
import com.faire.catalogs.localization.service.MachineTranslationTargetUpdatePolicy
import com.faire.catalogs.localization.service.OnDemandTranslationRefinementAttemptMarkers
import com.faire.catalogs.localization.service.OnDemandTranslationRefinementGate
import com.faire.catalogs.localization.service.OnDemandTranslationStalenessGuard
import com.faire.catalogs.localization.service.metrics.OnDemandTranslationRefinementMetric
import com.faire.catalogs.localization.service.metrics.OnDemandTranslationRefinementMetric.TranslationRefinementOutcome
import com.faire.catalogs.localization.service.metrics.OnDemandTranslationRefinementRepeatMetric
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toTokenOrNull
import com.faire.core.env.ServiceName
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableField
import com.faire.localization.TranslationSource
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.settings.Settings
import com.faire.translations.SynchronousMachineTranslationRequest
import com.faire.translations.SynchronousTranslationClient
import com.faire.translations.metrics.TranslationPurpose
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.TRANSLATIONS)
private val slowLogger = SlowLogger(logger)

/**
 * Refinement pass of two-step on-demand translation: replaces the stored Amazon translation, which covers only the
 * first chunk of the source, with a higher-quality model translation of the full source.
 *
 * The staleness check runs before the model call so that an edit between the two legs costs nothing here; the eager
 * edit refresh already pays for that edit. The result goes through [CatalogsWriteOnDemandTranslationJob], which
 * re-runs the staleness guard and applies [MachineTranslationTargetUpdatePolicy] before writing.
 */
@Singleton
@TagProductArea(ProductArea.TRANSLATIONS)
internal class CatalogsOnDemandTranslationRefinementJobHandler @Inject constructor(
    private val transactor: Transactor,
    private val jobPublisher: JobPublisher,
    private val settings: Settings,
    private val synchronousTranslationClient: SynchronousTranslationClient,
    private val serviceName: ServiceName,
    private val attemptMarkers: OnDemandTranslationRefinementAttemptMarkers,
) : JobHandler<CatalogsOnDemandTranslationRefinementJob> {

    private sealed interface SourceCheck {
        data class Translate(val source: String) : SourceCheck
        data class Skip(val outcome: TranslationRefinementOutcome) : SourceCheck
    }

    override fun handle(job: CatalogsOnDemandTranslationRefinementJob): JobRun {
        val outcome = runRefinement(job)
        OnDemandTranslationRefinementMetric.increment(
            OnDemandTranslationRefinementMetric.Labels.OUTCOME withValue outcome,
            OnDemandTranslationRefinementMetric.Labels.TARGET_LANGUAGE withValue job.targetLocaleKey.language,
        )
        if (outcome == TranslationRefinementOutcome.FAILED) {
            return JobRun.retry("On-demand refinement failed for ${job.entityToken} (${job.targetLocaleKey})")
        }
        return JobRun.done()
    }

    private fun runRefinement(job: CatalogsOnDemandTranslationRefinementJob): TranslationRefinementOutcome {
        if (job.field != LocalizableField.PRODUCTS__DESCRIPTION) {
            logger.warn("On-demand refinement: unsupported field ${job.field}")
            return TranslationRefinementOutcome.SKIPPED_UNSUPPORTED_FIELD
        }
        if (!OnDemandTranslationRefinementGate.isEnabledFor(settings, job.entityToken, job.targetLocaleKey)) {
            return TranslationRefinementOutcome.SKIPPED_LOCALE_NOT_ENABLED
        }
        val productToken = job.entityToken.id.toTokenOrNull<PRODUCT>()
        if (productToken == null) {
            logger.warn("On-demand refinement: invalid product token ${job.entityToken}")
            return TranslationRefinementOutcome.SKIPPED_INVALID_ENTITY_TOKEN
        }

        val sourceCheck = transactor.callPrimaryReadOnly { session ->
            checkProductDescriptionSource(session, productToken, job)
        }
        val source = when (sourceCheck) {
            is SourceCheck.Skip -> return sourceCheck.outcome
            is SourceCheck.Translate -> sourceCheck.source
        }

        recordRepeatAttempt(job)
        val translation = translateFullSource(source, job) ?: return TranslationRefinementOutcome.FAILED
        jobPublisher.publish(
            CatalogsWriteOnDemandTranslationJob(
                field = job.field,
                entityToken = job.entityToken,
                sourceLocaleKey = job.sourceLocaleKey,
                targetLocaleKey = job.targetLocaleKey,
                sourceHash = job.sourceHash,
                translation = translation,
                translationSource = TranslationSource.GPT5_MINI,
            ),
        )
        return TranslationRefinementOutcome.TRANSLATED
    }

    /** Never blocks the model call: a Redis failure is logged and the refinement proceeds. */
    private fun recordRepeatAttempt(job: CatalogsOnDemandTranslationRefinementJob) {
        val repeat = try {
            attemptMarkers.markAndCheckRepeat(job)
        } catch (e: Exception) {
            slowLogger.warn(
                key = "refinement-attempt-marker-unavailable",
                throwable = e,
                messageSupplier = { "On-demand refinement attempt marker unavailable" },
                metadataSupplier = { CustomLogDetails.metadata("targetLocale" to job.targetLocaleKey.toLocaleId()) },
            )
            return
        }
        if (!repeat) {
            return
        }
        OnDemandTranslationRefinementRepeatMetric.increment(
            OnDemandTranslationRefinementRepeatMetric.Labels.SOURCE_LANGUAGE withValue job.sourceLocaleKey.language,
            OnDemandTranslationRefinementRepeatMetric.Labels.TARGET_LANGUAGE withValue job.targetLocaleKey.language,
        )
        logger.debug {
            "On-demand refinement repeat attempt for ${job.entityToken.id}:${job.field}:" +
                "${job.targetLocaleKey.toLocaleId()}:${job.sourceHash}"
        }
    }

    private fun checkProductDescriptionSource(
        session: ReadSession,
        productToken: Token<PRODUCT>,
        job: CatalogsOnDemandTranslationRefinementJob,
    ): SourceCheck {
        val product = ProductQueries.findByTokenOrNull(session, productToken)
            ?: return SourceCheck.Skip(TranslationRefinementOutcome.SKIPPED_ENTITY_NOT_FOUND)

        val source = product.getUntranslatedDescription()
        val currentSourceLocaleKey = product.getOriginalLocaleId()?.let { LocaleKey.parseOrNull(it) }
        if (source == null ||
            !OnDemandTranslationStalenessGuard.matchesCurrentSource(
                source,
                currentSourceLocaleKey,
                job.sourceHash,
                job.sourceLocaleKey,
            )
        ) {
            logger.info(
                "On-demand refinement skipped: source changed since translation for " +
                    "${productToken.id} (${job.targetLocaleKey})",
            )
            return SourceCheck.Skip(TranslationRefinementOutcome.SKIPPED_SOURCE_CHANGED)
        }
        return SourceCheck.Translate(source)
    }

    private fun translateFullSource(source: String, job: CatalogsOnDemandTranslationRefinementJob): String? {
        val result = synchronousTranslationClient.requestMachineTranslation(
            request = SynchronousMachineTranslationRequest(
                sourceLocaleKey = job.sourceLocaleKey.toProto(),
                targetLocaleKey = job.targetLocaleKey.toProto(),
                sourceContent = source,
                terminologyFileNames = setOf(),
                translationSourceToUse = TranslationSource.GPT5_MINI,
                field = job.field,
            ),
            serviceName = serviceName.serviceName,
            purpose = TranslationPurpose.PRODUCT_DETAILS_PAGE,
        )
        val translation = result.extractTranslation()?.takeIf { it.isNotBlank() }
        if (translation == null) {
            logger.warn(
                "On-demand refinement produced no translation for ${job.entityToken} (${job.targetLocaleKey}): " +
                    (result.extractErrorMessage() ?: "empty translation"),
            )
        }
        return translation
    }
}
