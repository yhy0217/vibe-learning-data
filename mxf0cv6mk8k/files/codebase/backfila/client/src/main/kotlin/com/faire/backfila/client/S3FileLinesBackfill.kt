package com.faire.backfila.client

import app.cash.backfila.client.NoParameters
import app.cash.backfila.client.PrepareBackfillConfig
import app.cash.backfila.client.s3.S3DatasourceBackfill
import app.cash.backfila.client.s3.record.RecordStrategy
import app.cash.backfila.client.s3.record.Utf8StringNewlineStrategy
import com.faire.core.env.Env
import com.faire.core.vendor.amazon.s3.S3Buckets
import jakarta.inject.Inject

/**
 * Extend to iterate S3 files line by line.
 *
 * Does not support gzip files!
 */
abstract class S3FileLinesBackfill : S3DatasourceBackfill<String, NoParameters>() {
    @Inject
    private lateinit var env: Env

    abstract override val staticPrefix: String

    override val recordStrategy: RecordStrategy<String> = Utf8StringNewlineStrategy()

    override fun getBucket(config: PrepareBackfillConfig<NoParameters>): String {
        return S3Buckets.getTempEngineeringBucket(env)
    }
}
