package com.faire.catalogs.localization.backfill

import app.cash.backfila.client.BackfillConfig
import app.cash.backfila.client.Description
import app.cash.backfila.client.PrepareBackfillConfig
import app.cash.backfila.client.s3.S3DatasourceBackfill
import app.cash.backfila.client.s3.record.RecordStrategy
import app.cash.backfila.client.s3.record.Utf8StringNewlineStrategy
import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslatedString
import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslatedStringTable
import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslation
import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslationTable
import com.faire.core.common.NeverNotify
import com.faire.core.env.Env
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.vendor.amazon.s3.S3Buckets
import com.faire.localization.TranslationSource
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.toId
import com.faire.translator.client.jobs.BumpEntityVersionJob
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.TRANSLATIONS)

/**
 * S3-based backfill to update translations that were mistranslated by redirecting them to a different
 * [DbCatalogTranslatedString].
 *
 * Use cases:
 * - Fix translations that point to incorrect translated text
 * - Consolidate duplicate translations to canonical versions
 * - Batch update mistranslations discovered through quality audits
 *
 * The S3 file should contain translation IDs (one per line) that need to be updated.
 * All translations in the file will be updated to point to the target translated string.
 *
 * Example workflow:
 * 1. Identify translations to fix with a query:
 *    `SELECT id FROM translations WHERE translated_string_id = <original_string_id>`
 * 2. Export translation IDs to S3 file (one per line)
 * 3. Upload file to analytics bucket
 * 4. Run backfill in dry run mode to preview changes
 * 5. Execute backfill to update translations
 */
@TagProductArea(ProductArea.TRANSLATIONS)
@Singleton
// This backfill can still be useful even with admin translation overrides since it allows large scale
// translation fixes without using overrides
@NeverNotify
internal class CatalogsUpdateMistranslatedStringsBackfill @Inject constructor(
    private val env: Env,
    private val transactor: Transactor,
    private val jobPublisher: JobPublisher,
) : S3DatasourceBackfill<String, CatalogsUpdateMistranslatedStringsBackfill.Parameters>() {

    override val recordStrategy: RecordStrategy<String> = Utf8StringNewlineStrategy()

    override fun getBucket(config: PrepareBackfillConfig<Parameters>): String {
        return S3Buckets.getBucket(
            env = env,
            suffix = config.parameters.bucketSuffix,
            region = config.parameters.bucketRegion,
        )
    }

    override fun getPrefix(config: PrepareBackfillConfig<Parameters>): String {
        return config.parameters.s3FileName
    }

    override fun runBatch(records: List<String>, config: BackfillConfig<Parameters>) {
        if (records.isEmpty()) {
            logger.info("No translation IDs to process")
            return
        }

        val targetStringId = config.parameters.targetTranslatedStringId.toId<DbCatalogTranslatedString>()
        val translationIds = records.map { it.toId<DbCatalogTranslation>() }

        if (config.dryRun) {
            logger.info("Dry run would've modified ${records.size} translations to use $targetStringId")
            return
        }

        transactor.callPrimary { session ->
            val targetString = session.createYawnCriteria(DbCatalogTranslatedStringTable) { string ->
                addEq(string.id, targetStringId)
            }.uniqueResult()
            checkNotNull(targetString) { "Target translated string with ID $targetStringId not found" }
            val translations = session.createYawnCriteria(DbCatalogTranslationTable) { translation ->
                addIn(translation.id, translationIds)
            }.list()

            val bumpJobs = mutableListOf<BumpEntityVersionJob>()
            for (translation in translations) {
                if (translation.source == TranslationSource.USER) {
                    logger.warn(
                        "Skipping translation with USER source",
                        mapOf("translationId" to translation.id),
                    )
                    continue
                }
                translation.translatedString = targetString
                session.update(translation)
                bumpJobs.add(BumpEntityVersionJob.fromDbTranslation(session, translation))
            }
            jobPublisher.publishInBatch(bumpJobs)
        }
    }

    data class Parameters(
        @Description("Name of S3 file containing translation IDs to update (one per line)")
        val s3FileName: String,

        @Description("ID of the target translated string to update all translations to (required)")
        val targetTranslatedStringId: String,

        @Description("S3 bucket suffix (default: `temp-deleted-after-30-days`)")
        val bucketSuffix: String = S3Buckets.TEMP_ENGINEER_BUCKET_SUFFIX,

        @Description("S3 bucket region (default: `us-east-1`)")
        val bucketRegion: String = "us-east-1",
    )
}
