package com.faire.backfila.client.internal

import app.cash.backfila.client.NoParameters
import app.cash.backfila.protos.clientservice.PrepareBackfillRequest
import app.cash.backfila.protos.clientservice.PrepareBackfillResponse
import com.faire.api.isBadRequest
import com.faire.api.isIllegalArgumentException
import com.faire.backfila.BackfilaSetting
import com.faire.backfila.client.BackfilaApiModule
import com.faire.backfila.client.BackfilaConfigKey
import com.faire.backfila.client.BackfilaModule
import com.faire.backfila.client.Backfill
import com.faire.backfila.client.BackfillConfig
import com.faire.backfila.client.BackfillConstants.SETTINGS_MEMENTO_BACKFILL_PARAMETER_KEY
import com.faire.backfila.client.BackfillConstants.SETTINGS_MEMENTO_BACKFILL_PARAMETER_VALUE
import com.faire.backfila.client.BackfillModule
import com.faire.backfila.client.BackfillParameter
import com.faire.backfila.client.BaseBackfillConfig
import com.faire.backfila.client.PartitionProvider
import com.faire.backfila.client.PrimaryKeyCursorAdapter
import com.faire.core.common.NeverNotify
import com.faire.core.env.ConfigVars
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
import com.faire.settings.FakeSettings
import com.faire.test.FaireTestRule
import com.faire.vendor.amazon.dynamodb.FakeAmazonDynamoDbModule
import com.faire.vendor.datadog.FakeDatadogApiModule
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import okio.ByteString.Companion.encodeUtf8
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.Rule
import org.junit.Test

private const val EXPECTED_MESSAGE = "EXPECTED_NOT_IMPLEMENTED"

@TagProductArea(ProductArea.BACKFILA)
internal class BackfillOperatorTest {
    @get:Rule
    val rule = FaireTestRule.Builder()
        .extraModules(
            BackfilaModule(installLifecycle = false),
            BackfilaApiModule(),
            TestAmazonS3Module,
            FakeAmazonDynamoDbModule(),
            FakeDatadogApiModule,
            FakeSettings.createModule(definitions = setOf(BackfilaSetting)),
            object : KAbstractModule() {
                override fun configure() {
                    install(BackfillModule.create<BackfillWithNewParameters>())
                    install(BackfillModule.create<BackfillWithOldParameters>())
                    bind<Transactor>().toInstance(FakeTransactor)
                }
            },
        )
        .build()

    @Inject
    private lateinit var hibernateBackfilaBackend: HibernateBackfilaBackend

    @Inject
    private lateinit var backfillWithNewParametersProvider: Provider<BackfillWithNewParameters>

    @Inject
    private lateinit var backfillWithOldParametersProvider: Provider<BackfillWithOldParameters>

    @Inject
    private lateinit var configVars: ConfigVars

    private fun prepareRequest(vararg parameters: String): PrepareBackfillRequest {
        return PrepareBackfillRequest.Builder()
            .dry_run(false)
            .parameters(
                parameters.associateWith { "deadbeef".encodeUtf8() },
            )
            .build()
    }

    @Test
    fun `passing incorrect parameters to backfill throws`() {
        val backfillOperator = hibernateBackfilaBackend.create(backfillWithOldParametersProvider.get())

        // Pass with no issue
        backfillOperator.prepareBackfill(
            prepareRequest(
                BackfillWithOldParameters.REQUIRED_PARAMETER_NAME,
                BackfillWithOldParameters.OPTIONAL_PARAMETER_NAME,
            ),
        )

        // missing required parameter - no optional
        assertThatThrownBy {
            backfillOperator.prepareBackfill(
                prepareRequest(
                    "other_parameter",
                ),
            )
        }.isBadRequest("Missing required parameters: [required]")

        // missing required parameter - with optional
        assertThatThrownBy {
            backfillOperator.prepareBackfill(
                prepareRequest(
                    "other_parameter",
                    BackfillWithOldParameters.OPTIONAL_PARAMETER_NAME,
                ),
            )
        }.isBadRequest("Missing required parameters: [required]")
    }

    @Test
    fun `new style parameters`() {
        val backfillOperator = hibernateBackfilaBackend.create(backfillWithNewParametersProvider.get())

        // Pass with no issue
        backfillOperator.prepareBackfill(
            prepareRequest("size"),
        )

        // missing required parameter - no optional
        assertThatThrownBy {
            backfillOperator.prepareBackfill(
                prepareRequest(
                    "other_parameter",
                ),
            )
        }.isIllegalArgumentException(
            "No argument provided for a required parameter: parameter #0 size of fun `<init>`(kotlin.String, " +
                "kotlin.String?): com.faire.backfila.client.internal.BackfillOperatorTest.BackfillWithNewParameters.Params",
        )

        // missing required parameter - with optional
        assertThatThrownBy {
            backfillOperator.prepareBackfill(
                prepareRequest(
                    "other_parameter",
                    "length",
                ),
            )
        }.isIllegalArgumentException(
            "No argument provided for a required parameter: parameter #0 size of fun `<init>`(kotlin.String, " +
                "kotlin.String?): com.faire.backfila.client.internal.BackfillOperatorTest.BackfillWithNewParameters.Params",
        )
    }

    @Test
    fun `prepareBackfill will insert settings-memento to parameters`() {
        configVars.overrideConfigValue(BackfilaConfigKey.PUT_SETTINGS_MEMENTO_IN_BACKFILL_PARAMETERS, "true")

        val backfillOperator = hibernateBackfilaBackend.create(backfillWithOldParametersProvider.get())

        // Pass with no issue
        val response = backfillOperator.prepareBackfill(
            prepareRequest(
                BackfillWithOldParameters.REQUIRED_PARAMETER_NAME,
                BackfillWithOldParameters.OPTIONAL_PARAMETER_NAME,
            ),
        )

        // Verify setting memento parameter is set
        assertThat(response.parameters.getValue(SETTINGS_MEMENTO_BACKFILL_PARAMETER_KEY).utf8()).isEqualTo(
            SETTINGS_MEMENTO_BACKFILL_PARAMETER_VALUE,
        )
    }

    @Test
    fun `primaryKeyHibernateName with config defaults to primaryKeyHibernateName`() {
        val backfill = object : Backfill<DbTestEntity, Id<DbTestEntity>, NoParameters>() {
            override fun partitionProvider(): PartitionProvider = error(EXPECTED_MESSAGE)

            override fun primaryKeyHibernateName(): String = "customToken"

            override fun runBatch(keys: List<Id<DbTestEntity>>, config: BackfillConfig<NoParameters>) {
                error(EXPECTED_MESSAGE)
            }

            override fun backfillCriteria(
                session: ReadSession,
                config: BackfillConfig<NoParameters>,
            ): TypedCriteria<DbTestEntity> = error(EXPECTED_MESSAGE)
        }
        val config = BaseBackfillConfig(
            parameters = NoParameters(),
            parametersMap = mapOf(),
        )

        assertThat(backfill.primaryKeyHibernateName(config)).isEqualTo("customToken")
    }

    @TagProductArea(ProductArea.JOBS)
    @Singleton
    @NeverNotify
    private class BackfillWithNewParameters @Inject constructor() : BaseBackfill<BackfillWithNewParameters.Params>() {
        override val parameterList: List<BackfillParameter> = listOf()

        class Params(
            val size: String,
            val length: String? = null,
        )
    }

    @TagProductArea(ProductArea.JOBS)
    @Singleton
    @NeverNotify
    private class BackfillWithOldParameters @Inject constructor() : BaseBackfill<NoParameters>() {
        override val parameterList: List<BackfillParameter> = listOf(
            BackfillParameter(REQUIRED_PARAMETER_NAME, required = true),
            BackfillParameter(OPTIONAL_PARAMETER_NAME, required = false),
        )

        companion object {
            const val REQUIRED_PARAMETER_NAME = "required"
            const val OPTIONAL_PARAMETER_NAME = "optional"
        }
    }

    class DbTestEntity : DbEntity {
        override val id: Id<DbTestEntity>
            get() = error(EXPECTED_MESSAGE)
    }

    abstract class BaseBackfill<Param : Any> : Backfill<DbTestEntity, Id<DbTestEntity>, Param>() {
        protected abstract val parameterList: List<BackfillParameter>

        private val partitionColumn: String = "id"

        final override fun partitionProvider(): PartitionProvider = object : PartitionProvider {
            override fun <T> transaction(partitionName: String, task: (ReadSession) -> T): T {
                error("Not yet implemented")
            }

            override fun <E : DbEntity, Pkey : Any, Param : Any> boundingRangeStrategy():
                BoundingRangeStrategy<E, Pkey, Param> {
                return UnshardedHibernateBoundingRangeStrategy(this)
            }

            override fun <Pkey : Any, Param : Any> createForBackfill(
                backfill: Backfill<*, Pkey, Param>,
                primaryKeyCursorAdapter: PrimaryKeyCursorAdapter<Pkey>,
                request: PrepareBackfillRequest,
                config: BaseBackfillConfig<Param>,
            ): List<PrepareBackfillResponse.Partition> = listOf()
        }

        final override fun primaryKeyName(): String = partitionColumn

        final override fun primaryKeyHibernateName(): String = partitionColumn

        @Deprecated("Use a data class generic argument")
        override fun parameters(): List<BackfillParameter> = parameterList

        override fun runBatch(keys: List<Id<DbTestEntity>>, config: BackfillConfig<Param>) {
            error("Not implemented")
        }

        override fun backfillCriteria(
            session: ReadSession,
            config: BackfillConfig<Param>,
        ): TypedCriteria<DbTestEntity> {
            error("Not implemented")
        }
    }
}
