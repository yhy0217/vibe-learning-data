package com.faire.backfila.client.internal

import app.cash.backfila.client.BackfillConfig
import app.cash.backfila.client.NoParameters
import app.cash.backfila.client.PrepareBackfillConfig
import app.cash.backfila.client.s3.S3DatasourceBackfillModule
import app.cash.backfila.client.s3.record.RecordStrategy
import app.cash.backfila.client.s3.record.Utf8StringNewlineStrategy
import app.cash.backfila.embedded.Backfila
import app.cash.backfila.embedded.createWetRun
import com.faire.backfila.BackfilaSetting
import com.faire.backfila.client.FakeFaireBackfilaModule
import com.faire.backfila.client.S3FileLinesBackfill
import com.faire.core.common.NeverNotify
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.vendor.amazon.s3.FakeAmazonS3
import com.faire.core.vendor.amazon.s3.TestAmazonS3Module
import com.faire.persistence.FakeTransactor
import com.faire.persistence.Transactor
import com.faire.settings.FakeSettings
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.BACKFILA)
internal class S3BackfillTest {
    @get:Rule
    val rule = FaireTestRule.Builder()
        .extraModules(
            FakeFaireBackfilaModule,
            TestAmazonS3Module,
            FakeSettings.createModule(definitions = setOf(BackfilaSetting)),
            object : KAbstractModule() {
                override fun configure() {
                    install(S3DatasourceBackfillModule.create<TestS3Backfill>())
                    bind<Transactor>().toInstance(FakeTransactor)
                }
            },
        )
        .build()

    @Inject
    private lateinit var amazonS3: FakeAmazonS3

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var s3Backfill: TestS3Backfill

    @Test
    fun `s3 backfill`() {
        amazonS3.putObject(
            bucketName = "testbucket",
            key = "testfile",
            content = "testline1\ntestline2",
        )

        backfila.createWetRun<TestS3Backfill>().execute()

        assertThat(s3Backfill.seenLines).containsExactly(
            "testline1",
            "testline2",
        )
    }

    @TagProductArea(ProductArea.AWS_INFRA)
    @Singleton
    @NeverNotify
    private class TestS3Backfill @Inject constructor() : S3FileLinesBackfill() {
        override val recordStrategy: RecordStrategy<String> = Utf8StringNewlineStrategy()
        override val staticPrefix: String = "testfile"
        override fun getBucket(config: PrepareBackfillConfig<NoParameters>): String = "testbucket"

        val seenLines = mutableListOf<String>()

        override fun runOne(record: String, config: BackfillConfig<NoParameters>) {
            seenLines += record
        }
    }
}
