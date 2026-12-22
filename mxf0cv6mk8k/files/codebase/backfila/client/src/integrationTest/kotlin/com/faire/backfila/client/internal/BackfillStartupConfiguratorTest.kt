package com.faire.backfila.client.internal

import app.cash.backfila.client.Description
import app.cash.backfila.client.NoParameters
import app.cash.backfila.client.PrepareBackfillConfig
import app.cash.backfila.client.s3.S3DatasourceBackfill
import app.cash.backfila.client.s3.S3DatasourceBackfillModule
import app.cash.backfila.client.s3.record.RecordStrategy
import app.cash.backfila.client.s3.record.Utf8StringNewlineStrategy
import app.cash.backfila.embedded.Backfila
import com.faire.backfila.BackfilaSetting
import com.faire.backfila.client.Backfill
import com.faire.backfila.client.BackfillConfig
import com.faire.backfila.client.BackfillModule
import com.faire.backfila.client.BackfillParameter
import com.faire.backfila.client.FakeFaireBackfilaModule
import com.faire.backfila.client.PartitionProvider
import com.faire.backfila.client.UnshardedPartitionProvider
import com.faire.core.common.NeverNotify
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.vendor.amazon.s3.TestAmazonS3Module
import com.faire.persistence.DbEntity
import com.faire.persistence.FakeTransactor
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.TypedCriteria
import com.faire.persistence.createCriteria
import com.faire.settings.FakeSettings
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.BACKFILA)
internal class BackfillStartupConfiguratorTest {
    @get:Rule
    val rule = FaireTestRule.Builder()
        .extraModules(
            FakeFaireBackfilaModule,
            TestAmazonS3Module,
            FakeSettings.createModule(definitions = setOf(BackfilaSetting)),
            object : KAbstractModule() {
                override fun configure() {
                    install(BackfillModule.create<TestHibernateBackfill>())
                    install(BackfillModule.create<TestHibernateBackfillWithParameters>())
                    install(S3DatasourceBackfillModule.create<TestS3Backfill>())
                    bind<Transactor>().toInstance(FakeTransactor)
                }
            },
        )
        .build()

    @Inject
    private lateinit var backfila: Backfila

    @Test
    fun `backfills are registered`() {
        val hibernateBackfill = backfila.configureServiceData!!.backfills.firstOrNull {
            it.name.endsWith("TestHibernateBackfill")
        }!!
        assertThat(hibernateBackfill.description).isEqualTo("a hibernate backfill")
        with(hibernateBackfill.parameters.single()) {
            assertThat(name).isEqualTo("howMuch")
            assertThat(description).isEqualTo("just how much")
        }

        val hibernateWithParametersBackfill = backfila.configureServiceData!!.backfills.firstOrNull {
            it.name.endsWith("TestHibernateBackfillWithParameters")
        }!!
        assertThat(hibernateWithParametersBackfill.description).isEqualTo("a hibernate backfill with parameters")
        with(hibernateWithParametersBackfill.parameters.single()) {
            assertThat(name).isEqualTo("whichWay")
            assertThat(description).isEqualTo("which way")
        }

        val s3Backfill = backfila.configureServiceData!!.backfills.firstOrNull {
            it.name.endsWith("TestS3Backfill")
        }!!
        assertThat(s3Backfill.description).isEqualTo("a s3 backfill")
        with(s3Backfill.parameters.single()) {
            assertThat(name).isEqualTo("howMany")
            assertThat(description).isEqualTo("just how many")
        }
    }

    @TagProductArea(ProductArea.JOBS)
    @Singleton
    @NeverNotify
    @Description("a hibernate backfill")
    private class TestHibernateBackfill @Inject constructor(
        private val transactor: Transactor,
    ) : Backfill<DbTestEntity, Any, NoParameters>() {
        @Deprecated("Use a data class generic argument")
        override fun parameters(): List<BackfillParameter> {
            return listOf(
                BackfillParameter(
                    name = "howMuch",
                    description = "just how much",
                    required = true,
                ),
            )
        }

        override fun partitionProvider(): PartitionProvider = UnshardedPartitionProvider(transactor)

        override fun backfillCriteria(
            session: ReadSession,
            config: BackfillConfig<NoParameters>,
        ): TypedCriteria<DbTestEntity> {
            return session.createCriteria()
        }

        override fun runBatch(keys: List<Any>, config: BackfillConfig<NoParameters>) {
        }
    }

    @TagProductArea(ProductArea.JOBS)
    @Singleton
    @NeverNotify
    @Description("a hibernate backfill with parameters")
    private class TestHibernateBackfillWithParameters @Inject constructor(
        private val transactor: Transactor,
    ) : Backfill<DbTestEntity, Any, TestHibernateParameters>() {
        // This should get ignored because a parameters data class is specified.
        @Deprecated("Use a data class generic argument")
        override fun parameters(): List<BackfillParameter> {
            return listOf(
                BackfillParameter(
                    name = "howMuch",
                    description = "just how much",
                    required = true,
                ),
            )
        }

        override fun partitionProvider(): PartitionProvider = UnshardedPartitionProvider(transactor)

        override fun backfillCriteria(
            session: ReadSession,
            config: BackfillConfig<TestHibernateParameters>,
        ): TypedCriteria<DbTestEntity> {
            return session.createCriteria()
        }

        override fun runBatch(keys: List<Any>, config: BackfillConfig<TestHibernateParameters>) {
        }
    }

    private data class TestHibernateParameters(
        @Description("which way")
        val whichWay: String,
    )

    @TagProductArea(ProductArea.JOBS)
    @Singleton
    @NeverNotify
    @Description("a s3 backfill")
    private class TestS3Backfill @Inject constructor() : S3DatasourceBackfill<String, TestS3Parameters>() {
        override val recordStrategy: RecordStrategy<String> = Utf8StringNewlineStrategy()
        override val staticPrefix: String = "test"

        override fun getBucket(config: PrepareBackfillConfig<TestS3Parameters>): String = "test"
    }

    private data class TestS3Parameters(
        @Description("just how many")
        val howMany: Int,
    )

    private class DbTestEntity : DbEntity {
        override val id: Id<DbTestEntity>
            get() = Id.of(0)
    }
}
