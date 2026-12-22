package com.faire.misk.event

import app.cash.backfila.client.BackfilaManagementClient
import app.cash.backfila.client.Backfill
import app.cash.backfila.protos.service.CheckBackfillStatusResponse
import com.faire.api.BadRequestException
import com.faire.api.ForbiddenException
import com.faire.core.event.FakeEventBackfillClient
import com.faire.core.event.NamedEventBackfillFilter
import com.faire.core.event.NamedEventBackfillFilterModule
import com.faire.core.event.PostEventsRequest
import com.faire.core.event.StartNamedEntityBackfillRequest
import com.faire.core.event.TokenNamedPublishableEntityBackfill
import com.faire.core.event.TokenNamedPublishableEntityBackfillParameters
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.localization.NoopStringTranslatorModule
import com.faire.misk.TestMiskCoreModule
import com.faire.misk.validation.ValidationModule
import com.faire.owned_tokens.SimpleFakeOwnedTokenHandlerServiceModule
import com.faire.persistence.DbEntity
import com.faire.persistence.ReadSession
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import com.google.inject.Key
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.MiskCaller
import misk.scope.ActionScope
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import okio.ByteString
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlin.reflect.KClass

private const val CUSTOM_TUNED_FILTER = "CUSTOM_TUNED_FILTER"
private const val DEFAULT_TUNED_FILTER = "DEFAULT_TUNED_FILTER"

@MiskTest(startService = true)
@TagProductArea(ProductArea.EVENTS)
internal class StartNamedEntityBackfillActionTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(TestMiskCoreModule())
            install(NoopStringTranslatorModule)
            install(SimpleFakeOwnedTokenHandlerServiceModule())
            install(ValidationModule())
            install(NamedEventBackfillFilterModule)
            NamedEventBackfillFilterModule.bindFilter<CustomTunedNamedFilter>(binder(), CUSTOM_TUNED_FILTER)
            NamedEventBackfillFilterModule.bindFilter<DefaultTunedNamedFilter>(binder(), DEFAULT_TUNED_FILTER)
            bind<BackfilaManagementClient>().to<RecordingBackfilaManagementClient>()
        }
    }

    @Inject
    private lateinit var actionScope: ActionScope

    @Inject
    private lateinit var startNamedEntityBackfillAction: StartNamedEntityBackfillAction

    @Inject
    private lateinit var backfilaManagementClient: RecordingBackfilaManagementClient

    @BeforeEach
    fun setUp() {
        backfilaManagementClient.reset()
    }

    @Test
    fun `starts backfill with caller service, filter tuning, and excluded consumers`() {
        val response = inCallerScope(MiskCaller(service = "shipping")) {
            startNamedEntityBackfillAction.StartNamedEntityBackfill(
                StartNamedEntityBackfillRequest(
                    filterName = CUSTOM_TUNED_FILTER,
                    filterParamsJson = """{"eventStreamName":"catalogs-products"}""",
                    excludedConsumerNames = listOf("ShipBobPushConsumer", "SecondaryConsumer"),
                ),
            )
        }

        assertThat(response.backfillRunId).isEqualTo(1L)
        assertThat(backfilaManagementClient.calls).containsExactly(
            RecordedCreateAndStartCall(
                backfillClass = TokenNamedPublishableEntityBackfill::class.java,
                dryRun = false,
                batchSize = 25L,
                numThreads = 3,
                extraSleepMs = 150L,
                parameters = TokenNamedPublishableEntityBackfillParameters(
                    filterName = CUSTOM_TUNED_FILTER,
                    filterParamsJson = """{"eventStreamName":"catalogs-products"}""",
                    targetServiceName = "shipping",
                    excludedConsumerNames = "ShipBobPushConsumer,SecondaryConsumer",
                ),
            ),
        )
    }

    @Test
    fun `starts backfill with default tuning, strips worker suffix, and handles empty excluded consumers`() {
        val response = inCallerScope(MiskCaller(service = "shipping-worker")) {
            startNamedEntityBackfillAction.StartNamedEntityBackfill(
                StartNamedEntityBackfillRequest(
                    filterName = DEFAULT_TUNED_FILTER,
                    filterParamsJson = """{"eventStreamName":"catalogs-products"}""",
                    excludedConsumerNames = listOf(),
                ),
            )
        }

        assertThat(response.backfillRunId).isEqualTo(1L)
        assertThat(backfilaManagementClient.calls).containsExactly(
            RecordedCreateAndStartCall(
                backfillClass = TokenNamedPublishableEntityBackfill::class.java,
                dryRun = false,
                batchSize = 50L,
                numThreads = 5,
                extraSleepMs = null,
                parameters = TokenNamedPublishableEntityBackfillParameters(
                    filterName = DEFAULT_TUNED_FILTER,
                    filterParamsJson = """{"eventStreamName":"catalogs-products"}""",
                    targetServiceName = "shipping",
                    excludedConsumerNames = null,
                ),
            ),
        )
    }

    @Test
    fun `strips web container suffix from caller service`() {
        val response = inCallerScope(MiskCaller(service = "shipping-web")) {
            startNamedEntityBackfillAction.StartNamedEntityBackfill(
                StartNamedEntityBackfillRequest(
                    filterName = DEFAULT_TUNED_FILTER,
                    filterParamsJson = """{"eventStreamName":"catalogs-products"}""",
                ),
            )
        }

        assertThat(response.backfillRunId).isEqualTo(1L)
        assertThat(backfilaManagementClient.calls.single().parameters).isEqualTo(
            TokenNamedPublishableEntityBackfillParameters(
                filterName = DEFAULT_TUNED_FILTER,
                filterParamsJson = """{"eventStreamName":"catalogs-products"}""",
                targetServiceName = "shipping",
                excludedConsumerNames = null,
            ),
        )
    }

    @Test
    fun `rejects missing or blank caller service without calling backfila`() {
        val request = StartNamedEntityBackfillRequest(
            filterName = CUSTOM_TUNED_FILTER,
            filterParamsJson = """{"eventStreamName":"catalogs-products"}""",
        )

        assertThatThrownBy {
            inCallerScope(null) {
                startNamedEntityBackfillAction.StartNamedEntityBackfill(request)
            }
        }.isInstanceOf(ForbiddenException::class.java)

        assertThatThrownBy {
            inCallerScope(MiskCaller(user = "jane.doe@faire.com")) {
                startNamedEntityBackfillAction.StartNamedEntityBackfill(request)
            }
        }.isInstanceOf(ForbiddenException::class.java)

        assertThatThrownBy {
            inCallerScope(MiskCaller(service = "   ")) {
                startNamedEntityBackfillAction.StartNamedEntityBackfill(request)
            }
        }.isInstanceOf(ForbiddenException::class.java)

        assertThatThrownBy {
            inCallerScope(MiskCaller(service = "-web")) {
                startNamedEntityBackfillAction.StartNamedEntityBackfill(request)
            }
        }.isInstanceOf(ForbiddenException::class.java)

        assertThatThrownBy {
            inCallerScope(MiskCaller(service = "-worker")) {
                startNamedEntityBackfillAction.StartNamedEntityBackfill(request)
            }
        }.isInstanceOf(ForbiddenException::class.java)

        assertThat(backfilaManagementClient.calls).isEmpty()
    }

    @Test
    fun `rejects unknown or blank filterName with 400 without calling backfila`() {
        assertThatThrownBy {
            inCallerScope(MiskCaller(service = "shipping")) {
                startNamedEntityBackfillAction.StartNamedEntityBackfill(
                    StartNamedEntityBackfillRequest(
                        filterName = "UNKNOWN_FILTER",
                        filterParamsJson = """{"eventStreamName":"catalogs-products"}""",
                    ),
                )
            }
        }
            .isInstanceOf(BadRequestException::class.java)
            .hasMessageContaining("Unknown named event backfill filter: UNKNOWN_FILTER")

        assertThatThrownBy {
            inCallerScope(MiskCaller(service = "shipping")) {
                startNamedEntityBackfillAction.StartNamedEntityBackfill(
                    StartNamedEntityBackfillRequest(
                        filterName = "   ",
                        filterParamsJson = """{"eventStreamName":"catalogs-products"}""",
                    ),
                )
            }
        }
            .isInstanceOf(BadRequestException::class.java)
            .hasMessageContaining("filterName is required")

        assertThat(backfilaManagementClient.calls).isEmpty()
    }

    @Test
    fun `rejects invalid filterParamsJson and proto validation violations with 400 without calling backfila`() {
        assertThatThrownBy {
            inCallerScope(MiskCaller(service = "shipping")) {
                startNamedEntityBackfillAction.StartNamedEntityBackfill(
                    StartNamedEntityBackfillRequest(
                        filterName = CUSTOM_TUNED_FILTER,
                        filterParamsJson = "   ",
                    ),
                )
            }
        }
            .isInstanceOf(BadRequestException::class.java)
            .hasMessageContaining("filterParamsJson must not be blank")

        assertThatThrownBy {
            inCallerScope(MiskCaller(service = "shipping")) {
                startNamedEntityBackfillAction.StartNamedEntityBackfill(
                    StartNamedEntityBackfillRequest(
                        filterName = CUSTOM_TUNED_FILTER,
                        filterParamsJson = "{not-json",
                    ),
                )
            }
        }
            .isInstanceOf(BadRequestException::class.java)
            .hasMessageContaining("Invalid filterParamsJson for PostEventsRequest")

        val tooManyConsumers = (1..51).joinToString(",") { "\"Consumer$it\"" }
        assertThatThrownBy {
            inCallerScope(MiskCaller(service = "shipping")) {
                startNamedEntityBackfillAction.StartNamedEntityBackfill(
                    StartNamedEntityBackfillRequest(
                        filterName = CUSTOM_TUNED_FILTER,
                        filterParamsJson = """{"eventStreamName":"catalogs-products","excludedConsumerNames":[$tooManyConsumers]}""",
                    ),
                )
            }
        }
            .isInstanceOf(BadRequestException::class.java)
            .hasMessageContaining("excludedConsumerNames: must be at most 50")

        assertThat(backfilaManagementClient.calls).isEmpty()
    }

    @Test
    fun `fake event backfill client records startNamedEntityBackfill requests and resets`() {
        val fakeClient = FakeEventBackfillClient()
        val request = StartNamedEntityBackfillRequest(
            filterName = CUSTOM_TUNED_FILTER,
            filterParamsJson = """{"eventStreamName":"catalogs-products"}""",
            excludedConsumerNames = listOf("ConsumerA"),
        )

        val firstResponse = fakeClient.StartNamedEntityBackfill().executeBlocking(request)
        val secondResponse = fakeClient.StartNamedEntityBackfill().executeBlocking(request)

        assertThat(firstResponse.backfillRunId).isEqualTo(1L)
        assertThat(secondResponse.backfillRunId).isEqualTo(2L)
        assertThat(fakeClient.startNamedEntityBackfillRequests).containsExactly(request, request)

        fakeClient.reset()

        assertThat(fakeClient.startNamedEntityBackfillRequests).isEmpty()
        assertThat(fakeClient.StartNamedEntityBackfill().executeBlocking(request).backfillRunId).isEqualTo(1L)
    }

    private fun <T> inCallerScope(
        caller: MiskCaller?,
        block: () -> T,
    ): T {
        return actionScope.create(mapOf(Key.get(MiskCaller::class.java) to caller)).inScope(block)
    }
}

private data class RecordedCreateAndStartCall(
    val backfillClass: Class<out Backfill>,
    val dryRun: Boolean,
    val batchSize: Long?,
    val numThreads: Int?,
    val extraSleepMs: Long?,
    val parameters: Any?,
)

@Singleton
private class RecordingBackfilaManagementClient @Inject constructor() : BackfilaManagementClient {
    val calls = mutableListOf<RecordedCreateAndStartCall>()
    private var nextRunId = 1L

    fun reset() {
        calls.clear()
        nextRunId = 1L
    }

    override fun checkBackfillStatus(backfill_run_id: Long): CheckBackfillStatusResponse.Status {
        throw UnsupportedOperationException("checkBackfillStatus not expected in test")
    }

    override fun <B : Backfill> createAndStart(
        backfillClass: Class<B>,
        dry_run: Boolean,
        num_threads: Int?,
        parameters: Any?,
        extra_sleep_ms: Long?,
        backoff_schedule: String?,
        batch_size: Long?,
        scan_size: Long?,
        pkey_range_start: ByteString?,
        pkey_range_end: ByteString?,
    ): Long {
        calls.add(
            RecordedCreateAndStartCall(
                backfillClass = backfillClass,
                dryRun = dry_run,
                batchSize = batch_size,
                numThreads = num_threads,
                extraSleepMs = extra_sleep_ms,
                parameters = parameters,
            ),
        )
        return nextRunId++
    }
}

private class CustomTunedNamedFilter @Inject constructor() :
    NamedEventBackfillFilter<DbEntity, String, PostEventsRequest> {
    override val name: String = CUSTOM_TUNED_FILTER
    override val entityClass: KClass<DbEntity> = DbEntity::class
    override val parametersClass: KClass<PostEventsRequest> = PostEventsRequest::class
    override val batchSize: Long = 25L
    override val numThreads: Int = 3
    override val extraSleepMs: Long = 150L

    override fun buildCriteria(
        session: ReadSession,
        params: PostEventsRequest,
    ): EntityYawnQueryBuilder<DbEntity, *> {
        throw UnsupportedOperationException("buildCriteria not expected in RPC action test")
    }
}

private class DefaultTunedNamedFilter @Inject constructor() :
    NamedEventBackfillFilter<DbEntity, String, PostEventsRequest> {
    override val name: String = DEFAULT_TUNED_FILTER
    override val entityClass: KClass<DbEntity> = DbEntity::class
    override val parametersClass: KClass<PostEventsRequest> = PostEventsRequest::class

    override fun buildCriteria(
        session: ReadSession,
        params: PostEventsRequest,
    ): EntityYawnQueryBuilder<DbEntity, *> {
        throw UnsupportedOperationException("buildCriteria not expected in RPC action test")
    }
}
