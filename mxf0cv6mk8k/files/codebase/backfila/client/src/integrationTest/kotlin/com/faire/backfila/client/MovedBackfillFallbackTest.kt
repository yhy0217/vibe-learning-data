package com.faire.backfila.client

import app.cash.backfila.client.NoParameters
import app.cash.backfila.client.PrepareBackfillConfig
import app.cash.backfila.client.UnknownBackfillException
import app.cash.backfila.client.internal.BackfillOperatorFactory
import app.cash.backfila.client.s3.S3DatasourceBackfill
import app.cash.backfila.client.s3.S3DatasourceBackfillModule
import app.cash.backfila.client.s3.record.RecordStrategy
import app.cash.backfila.client.s3.record.Utf8StringNewlineStrategy
import com.faire.backfila.BackfilaSetting
import com.faire.backfila.client.internal.SimpleBackfill
import com.faire.core.common.NeverNotify
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.vendor.amazon.s3.TestAmazonS3Module
import com.faire.persistence.FakeTransactor
import com.faire.persistence.Transactor
import com.faire.settings.FakeSettings
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.BACKFILA)
internal class MovedBackfillFallbackTest {
    @get:Rule
    val rule = FaireTestRule.Builder()
        .extraModules(
            FakeFaireBackfilaModule,
            TestAmazonS3Module,
            FakeSettings.createModule(definitions = setOf(BackfilaSetting)),
            object : KAbstractModule() {
                override fun configure() {
                    install(BackfillModule.create<SimpleBackfill>())
                    install(S3DatasourceBackfillModule.create<MovedS3Backfill>())
                    bind<Transactor>().toInstance(FakeTransactor)
                }
            },
        )
        .build()

    @Inject
    private lateinit var operatorFactory: BackfillOperatorFactory

    @Test
    fun `current names resolve to their backfill`() {
        val hibernate = operatorFactory.create(SimpleBackfill::class.java.name)
        val s3 = operatorFactory.create(MovedS3Backfill::class.java.name)

        assertThat(hibernate.backfill).isInstanceOf(SimpleBackfill::class.java)
        assertThat(s3.backfill).isInstanceOf(MovedS3Backfill::class.java)
    }

    @Test
    fun `names declared in MovedFrom resolve to the moved backfill`() {
        val hibernate = operatorFactory.create("com.faire.previous_package.SimpleBackfill")
        val s3 = operatorFactory.create("com.faire.previous_package.MovedS3Backfill")

        assertThat(hibernate.backfill).isInstanceOf(SimpleBackfill::class.java)
        assertThat(s3.backfill).isInstanceOf(MovedS3Backfill::class.java)
    }

    @Test
    fun `undeclared names with the same simple name still fail`() {
        assertThatThrownBy { operatorFactory.create("com.faire.undeclared_package.SimpleBackfill") }
            .isInstanceOf(UnknownBackfillException::class.java)
        assertThatThrownBy { operatorFactory.create("com.faire.undeclared_package.MovedS3Backfill") }
            .isInstanceOf(UnknownBackfillException::class.java)
    }

    @Test
    fun `unknown names still fail`() {
        assertThatThrownBy { operatorFactory.create("com.faire.previous_package.DeletedBackfill") }
            .isInstanceOf(UnknownBackfillException::class.java)
    }

    @MovedFrom("com.faire.previous_package.MovedS3Backfill")
    @TagProductArea(ProductArea.JOBS)
    @Singleton
    @NeverNotify
    private class MovedS3Backfill @Inject constructor() : S3DatasourceBackfill<String, NoParameters>() {
        override val recordStrategy: RecordStrategy<String> = Utf8StringNewlineStrategy()
        override val staticPrefix: String = "test"

        override fun getBucket(config: PrepareBackfillConfig<NoParameters>): String = "test"
    }
}
