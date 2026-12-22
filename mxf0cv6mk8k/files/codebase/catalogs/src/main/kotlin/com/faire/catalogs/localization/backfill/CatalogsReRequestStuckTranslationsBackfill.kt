package com.faire.catalogs.localization.backfill

import app.cash.backfila.client.BackfillConfig
import app.cash.backfila.client.Description
import app.cash.backfila.client.PrepareBackfillConfig
import app.cash.backfila.client.s3.S3DatasourceBackfill
import app.cash.backfila.client.s3.record.RecordStrategy
import app.cash.backfila.client.s3.record.Utf8StringNewlineStrategy
import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslation
import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslationTable
import com.faire.common.trimToNull
import com.faire.core.common.NeverNotify
import com.faire.core.env.Env
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.vendor.amazon.s3.S3Buckets
import com.faire.localization.Translation
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.toId
import com.faire.translator.client.jobs.RequestMachineTranslationJob
import com.faire.translator.client.machine_translations.TranslationRequestService
import com.faire.translator.client.machine_translations.TranslationToRequest
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.TRANSLATIONS)

/**
 * S3-based backfill to re-request machine translations that are stuck in a given [Translation.State] — their original
 * request was never made or never came back, so the row sits unTRANSLATED indefinitely.
 *
 * [com.faire.catalogs.localization.backfill.EagerProductTranslationsBackfill] can repair the same rows, but it finds
 * them by walking the entire products table, and only covers product names. Taking the translation IDs as input is
 * cheaper for a one-off repair and works for any localizable entity, including taxonomy types and product
 * customizations that no products-driven backfill reaches.
 *
 * The S3 file should contain translation IDs (one per line, no header). Blank lines are ignored.
 *
 * Example workflow:
 * 1. Identify the stuck translations with a query:
 *    `SELECT id FROM translations WHERE state = 'PENDING' AND locale_id = <locale> AND updated_at < <cutoff>`
 * 2. Export translation IDs to S3 file (one per line)
 * 3. Upload file to the temp engineering bucket
 * 4. Run backfill in dry run mode to see how many would be re-requested — the count is logged, nothing is published
 * 5. Execute the backfill, then re-run the query to confirm the backlog shrank
 *
 * The query owns which rows are worth repairing: this re-checks only that a row is still in [Parameters.stuckState], so
 * that a row fixed between export and run is skipped and the dry-run count means something. It does NOT re-check how
 * long the row has been stuck, nor the owning entity's lifecycle, so step 1 must exclude translations that are still
 * legitimately in flight and entities you do not want to spend machine translation on.
 *
 * Safety: a translation whose source is not a machine translation is skipped, so a `USER`, `OVERRIDE` or `TRANSLATOR`
 * value is never overwritten, and so is one with no `source = USER` row to translate from.
 */
@TagProductArea(ProductArea.TRANSLATIONS)
@Singleton
@NeverNotify
internal class CatalogsReRequestStuckTranslationsBackfill @Inject constructor(
    private val env: Env,
    private val transactor: Transactor,
    private val jobPublisher: JobPublisher,
    private val translationRequestService: TranslationRequestService,
) : S3DatasourceBackfill<String, CatalogsReRequestStuckTranslationsBackfill.Parameters>() {

    override val recordStrategy: RecordStrategy<String> = Utf8StringNewlineStrategy()

    override fun getBucket(config: PrepareBackfillConfig<Parameters>): String {
        return S3Buckets.getBucket(
            env = env,
            suffix = config.parameters.bucketSuffix,
            region = config.parameters.bucketRegion,
        )
    }

    override fun getPrefix(config: PrepareBackfillConfig<Parameters>): String = config.parameters.s3FileName

    override fun runBatch(records: List<String>, config: BackfillConfig<Parameters>) {
        val translationIds = records.mapNotNull { it.trimToNull() }.map { it.toId<DbCatalogTranslation>() }
        if (translationIds.isEmpty()) return

        if (config.dryRun) {
            val toRequest = transactor.callReplicaReadOnly { session ->
                determineReRequests(session, translationIds, config)
            }
            logger.info(
                "Dry run: would re-request ${toRequest.size} of ${translationIds.size} stuck translations",
                mapOf("reRequestCount" to toRequest.size, "translationCount" to translationIds.size),
            )
            return
        }

        transactor.callPrimary { session ->
            val toRequest = determineReRequests(session, translationIds, config)
            if (toRequest.isEmpty()) return@callPrimary

            jobPublisher.publish(RequestMachineTranslationJob(toRequest, shouldUseLocalTranslations = false))
            logger.info(
                "Re-requested ${toRequest.size} of ${translationIds.size} stuck translations",
                mapOf("reRequestCount" to toRequest.size, "translationCount" to translationIds.size),
            )
        }
    }

    private fun determineReRequests(
        session: ReadSession,
        translationIds: List<Id<DbCatalogTranslation>>,
        config: BackfillConfig<Parameters>,
    ): Set<TranslationToRequest> {
        val state = config.parameters.stuckTranslationState

        val stuckTranslations = session.createYawnCriteria(DbCatalogTranslationTable) { translation ->
            addIn(translation.id, translationIds)
        }
            .list()
            .filter { it.state == state }

        return translationRequestService.determineTranslationsToRequestForStuckTranslations(
            session = session,
            stuckTranslations = stuckTranslations,
        )
    }

    data class Parameters(
        @Description("Name of S3 file containing the translation IDs to re-request (one per line)")
        val s3FileName: String,
        @Description("Translation.State the translations are stuck in")
        val stuckState: String = "PENDING",
        @Description("S3 bucket suffix (default: `temp-deleted-after-30-days`)")
        val bucketSuffix: String = S3Buckets.TEMP_ENGINEER_BUCKET_SUFFIX,
        @Description("S3 bucket region (default: `us-east-1`)")
        val bucketRegion: String = "us-east-1",
    ) {
        val stuckTranslationState: Translation.State = Translation.State.valueOf(stuckState.trim())
    }
}
