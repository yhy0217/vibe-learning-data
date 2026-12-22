package com.faire.backfila.client.internal

import app.cash.backfila.client.BackfilaApi
import app.cash.backfila.client.OnStartup
import app.cash.backfila.protos.service.CheckBackfillStatusRequest
import app.cash.backfila.protos.service.CheckBackfillStatusResponse
import app.cash.backfila.protos.service.ConfigureServiceRequest
import app.cash.backfila.protos.service.ConfigureServiceResponse
import app.cash.backfila.protos.service.CreateAndStartBackfillRequest
import app.cash.backfila.protos.service.CreateAndStartBackfillResponse
import app.cash.backfila.protos.service.CreateBackfillRequest
import com.faire.api.hasCauseInstanceOf
import com.faire.api.isInstanceOf
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import datadog.trace.api.DDTags
import io.opentracing.mock.MockSpan
import io.opentracing.mock.MockTracer
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Timeout
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import retrofit2.Call
import retrofit2.Callback
import retrofit2.Response
import java.io.IOException
import java.io.UncheckedIOException

private const val BACKFILL_NAME = "com.faire.backfila.TestBackfill"
private const val BACKFILL_RUN_ID = 42L

@TagProductArea(ProductArea.BACKFILA)
internal class FaireBackfilaClientTest {
    private val tracer = MockTracer()
    private val fakeApi = FakeBackfilaApi()
    private val client = FaireBackfilaClient(
        backfilaApi = fakeApi,
        onStartup = OnStartup.THROW_ON_STARTUP,
        tracer = tracer,
    )

    @BeforeEach
    fun setUp() {
        tracer.reset()
    }

    @Test
    fun `configureService returns response when call succeeds`() {
        val expectedResponse = ConfigureServiceResponse()
        fakeApi.configureServiceCall = FakeCall { Response.success(expectedResponse) }

        val response = client.configureService(
            ConfigureServiceRequest.Builder().build(),
        )

        assertThat(response).isEqualTo(expectedResponse)
    }

    @Test
    fun `configureService includes status code message and error body when call fails and tags active span`() {
        fakeApi.configureServiceCall = FakeCall {
            errorResponse(
                code = 500,
                message = "Server Error",
                body = "Internal server error: java.lang.IllegalStateException: schema mismatch",
            )
        }
        val span = tracer.buildSpan("configure-service").start() as MockSpan

        tracer.activateSpan(span).use {
            assertThatThrownBy {
                client.configureService(
                    ConfigureServiceRequest.Builder().build(),
                )
            }
                .isInstanceOf<UncheckedIOException>()
                .hasCauseInstanceOf<IOException>()
                .hasMessage(
                    "java.io.IOException: Call failed for configureService: 500 Server Error - " +
                        "Internal server error: java.lang.IllegalStateException: schema mismatch",
                )
        }

        with(span.tags()) {
            assertThat(get("error") as Boolean).isTrue()
            assertThat(get(DDTags.ERROR_MSG)).isEqualTo(
                "Call failed for configureService: 500 Server Error - " +
                    "Internal server error: java.lang.IllegalStateException: schema mismatch",
            )
            assertThat(get(DDTags.ERROR_TYPE)).isEqualTo("java.io.IOException")
        }
    }

    @Test
    fun `createAndStartBackfill includes operation context and error body when call fails`() {
        fakeApi.createAndStartBackfillCall = FakeCall {
            errorResponse(
                code = 500,
                message = "Internal Server Error",
                body = "Internal server error: java.lang.NoSuchMethodError: AuditClient.logEvent",
            )
        }

        assertThatThrownBy {
            client.createAndStartBackfill(
                createAndStartRequest(dryRun = false),
            )
        }
            .isInstanceOf<UncheckedIOException>()
            .hasCauseInstanceOf<IOException>()
            .hasMessage(
                "java.io.IOException: Call failed for " +
                    "createAndStartBackfill(backfillName=$BACKFILL_NAME, dryRun=false): " +
                    "500 Internal Server Error - " +
                    "Internal server error: java.lang.NoSuchMethodError: AuditClient.logEvent",
            )
    }

    @Test
    fun `checkBackfillStatus omits body suffix when error body is blank`() {
        fakeApi.checkBackfillStatusCall = FakeCall {
            errorResponse(
                code = 404,
                message = "Not Found",
                body = "   ",
            )
        }

        assertThatThrownBy {
            client.checkBackfillStatus(
                CheckBackfillStatusRequest(BACKFILL_RUN_ID),
            )
        }
            .isInstanceOf<UncheckedIOException>()
            .hasCauseInstanceOf<IOException>()
            .hasMessage(
                "java.io.IOException: Call failed for " +
                    "checkBackfillStatus(backfillRunId=$BACKFILL_RUN_ID): 404 Not Found",
            )
    }

    @Test
    fun `createAndStartBackfill wraps network IOException in UncheckedIOException and tags span`() {
        fakeApi.createAndStartBackfillCall = FakeCall {
            throw IOException("Connection reset by peer")
        }
        val span = tracer.buildSpan("create-and-start").start() as MockSpan

        tracer.activateSpan(span).use {
            assertThatThrownBy {
                client.createAndStartBackfill(
                    createAndStartRequest(dryRun = true),
                )
            }
                .isInstanceOf<UncheckedIOException>()
                .hasCauseInstanceOf<IOException>()
                .hasMessage("java.io.IOException: Connection reset by peer")
        }

        with(span.tags()) {
            assertThat(get("error") as Boolean).isTrue()
            assertThat(get(DDTags.ERROR_MSG)).isEqualTo("Connection reset by peer")
        }
    }

    private fun createAndStartRequest(dryRun: Boolean): CreateAndStartBackfillRequest {
        return CreateAndStartBackfillRequest.Builder()
            .create_request(
                CreateBackfillRequest.Builder()
                    .backfill_name(BACKFILL_NAME)
                    .dry_run(dryRun)
                    .build(),
            )
            .build()
    }

    private fun <T> errorResponse(
        code: Int,
        message: String,
        body: String,
    ): Response<T> {
        val rawResponse = okhttp3.Response.Builder()
            .code(code)
            .message(message)
            .protocol(Protocol.HTTP_1_1)
            .request(Request.Builder().url("http://localhost/").build())
            .build()
        return Response.error(body.toResponseBody("text/plain".toMediaType()), rawResponse)
    }
}

private class FakeBackfilaApi : BackfilaApi {
    var configureServiceCall: Call<ConfigureServiceResponse> = FakeCall {
        error("configureServiceCall not configured")
    }
    var createAndStartBackfillCall: Call<CreateAndStartBackfillResponse> = FakeCall {
        error("createAndStartBackfillCall not configured")
    }
    var checkBackfillStatusCall: Call<CheckBackfillStatusResponse> = FakeCall {
        error("checkBackfillStatusCall not configured")
    }

    override fun configureService(request: ConfigureServiceRequest): Call<ConfigureServiceResponse> {
        return configureServiceCall
    }

    override fun createAndStartbackfill(
        request: CreateAndStartBackfillRequest,
    ): Call<CreateAndStartBackfillResponse> {
        return createAndStartBackfillCall
    }

    override fun checkBackfillStatus(request: CheckBackfillStatusRequest): Call<CheckBackfillStatusResponse> {
        return checkBackfillStatusCall
    }
}

private class FakeCall<T>(
    private val onExecute: () -> Response<T>,
) : Call<T> {
    override fun execute(): Response<T> = onExecute()

    override fun enqueue(callback: Callback<T>) = throw UnsupportedOperationException()

    override fun isExecuted(): Boolean = false

    override fun cancel() {}

    override fun isCanceled(): Boolean = false

    override fun clone(): Call<T> = FakeCall(onExecute)

    override fun request(): Request = Request.Builder().url("http://localhost/").build()

    override fun timeout(): Timeout = Timeout.NONE
}
