package com.faire.misk.authentication

import com.faire.core.env.Env
import com.faire.core.http.httpHeadersOf
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.secret_config_vars.FakeSecretConfigVars
import com.faire.misk.TestEndpointInvoker
import com.faire.misk.TestMiskCoreModule
import com.faire.misk.authentication.CrossEnvRequestSigner.Companion.HEADER_NAME
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.Get
import misk.web.Post
import misk.web.RequestBody
import misk.web.WebActionModule
import misk.web.actions.WebAction
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.WEBSERVER)
internal class CrossEnvSignedRequestsAuthenticatorTest {
    @MiskTestModule
    private val module = TestModule()

    @Inject
    private lateinit var secretConfigVars: FakeSecretConfigVars

    @Inject
    private lateinit var crossEnvRequestSigner: CrossEnvRequestSigner

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Test
    fun `permission denied if header is missing`() {
        assertThat(
            endpointInvoker.invoke(
                path = CROSS_ENV_PATH,
                headers = Headers.headersOf(),
            ).code,
        ).isEqualTo(403)
    }

    @Test
    fun `permission denied if secret is empty`() {
        secretConfigVars.overrideSecret(CrossEnvSecretConfigKey.CROSS_ENV_SIGNATURE_SECRET, "")

        assertThat(
            endpointInvoker.invoke(
                path = CROSS_ENV_PATH,
                headers = httpHeadersOf(HEADER_NAME to "foo"),
            ).code,
        ).isEqualTo(403)

        // Ignore these errors that get logged during this test. We're expecting things to fail so these errors are fine.
        TestErrorAppender.takeLastEntriesContaining { log ->
            log.message.contains("Encountered exception validating cross env request signature")
        }
    }

    @Test
    fun `permission denied if signature is invalid`() {
        secretConfigVars.overrideSecret(CrossEnvSecretConfigKey.CROSS_ENV_SIGNATURE_SECRET, "secretValue")

        assertThat(
            endpointInvoker.invoke(
                path = CROSS_ENV_PATH,
                headers = httpHeadersOf(HEADER_NAME to "definitely-invalid-signature"),
            ).code,
        ).isEqualTo(403)
    }

    @Test
    fun `permission granted if signature is valid on GET request with query params`() {
        val secretKey = secretConfigVars.getSecretOrThrow(CrossEnvSecretConfigKey.CROSS_ENV_SIGNATURE_SECRET).unsafelyDecode()
        assertThat(secretKey).isNotEmpty()

        secretConfigVars.overrideSecret(
            CrossEnvSecretConfigKey.OTHER_ENV_SIGNATURE_SECRETS,
            "{\"${Env.TEST.lowercase()}\":\"$secretKey\"}",
        )

        val signature = crossEnvRequestSigner.getRequestSignature(
            Env.TEST.lowercase(),
            Request.Builder()
                .url(
                    "http://example.com".toHttpUrl()
                        .newBuilder()
                        .encodedPath(CROSS_ENV_PATH)
                        .addEncodedQueryParameter("foo", "bar")
                        .build(),
                )
                .build(),
        )

        val response = endpointInvoker.invoke(
            path = CROSS_ENV_PATH,
            method = "GET",
            headers = httpHeadersOf(HEADER_NAME to signature),
            queries = mapOf("foo" to "bar"),
        )

        assertThat(response.code).isEqualTo(200)
        assertThat(response.body.string()).isEqualTo("bar")
    }

    @Test
    fun `permission granted if signature is valid on POST request with query params`() {
        val secretKey = secretConfigVars.getSecretOrThrow(CrossEnvSecretConfigKey.CROSS_ENV_SIGNATURE_SECRET).unsafelyDecode()
        assertThat(secretKey).isNotEmpty()

        secretConfigVars.overrideSecret(
            CrossEnvSecretConfigKey.OTHER_ENV_SIGNATURE_SECRETS,
            "{\"${Env.TEST.lowercase()}\":\"$secretKey\"}",
        )

        val requestBody = "foo".toRequestBody("text/plain".toMediaType())

        val signature = crossEnvRequestSigner.getRequestSignature(
            Env.TEST.lowercase(),
            Request.Builder()
                .url(
                    "http://example.com".toHttpUrl()
                        .newBuilder()
                        .encodedPath(CROSS_ENV_PATH)
                        .addEncodedQueryParameter("foo", "bar")
                        .build(),
                )
                .post(requestBody)
                .build(),
        )

        val response = endpointInvoker.invoke(
            path = CROSS_ENV_PATH,
            method = "POST",
            headers = httpHeadersOf(HEADER_NAME to signature),
            queries = mapOf("foo" to "bar"),
            requestBody = requestBody,
        )

        assertThat(response.code).isEqualTo(200)
        assertThat(response.body.string()).isEqualTo("foo")
    }

    @Test
    fun `permission denied if signature is valid on request without the correct annotation`() {
        val secretKey = secretConfigVars.getSecretOrThrow(CrossEnvSecretConfigKey.CROSS_ENV_SIGNATURE_SECRET).unsafelyDecode()
        assertThat(secretKey).isNotEmpty()

        secretConfigVars.overrideSecret(
            CrossEnvSecretConfigKey.OTHER_ENV_SIGNATURE_SECRETS,
            "{\"${Env.TEST.lowercase()}\":\"$secretKey\"}",
        )

        val requestBody = "sample".toRequestBody("text/plain".toMediaType())

        val signature = crossEnvRequestSigner.getRequestSignature(
            Env.TEST.lowercase(),
            Request.Builder()
                .url(
                    "http://example.com".toHttpUrl()
                        .newBuilder()
                        .encodedPath(OTHER_PATH)
                        .addEncodedQueryParameter("foo", "bar")
                        .build(),
                )
                .post(requestBody)
                .build(),
        )

        val response = endpointInvoker.invoke(
            path = OTHER_PATH,
            method = "POST",
            headers = httpHeadersOf(HEADER_NAME to signature),
            queries = mapOf("foo" to "bar"),
            requestBody = requestBody,
        )

        assertThat(response.code).isEqualTo(403)
    }

    private class TestModule : KAbstractModule() {
        override fun configure() {
            install(TestMiskCoreModule())
            install(WebActionModule.create<TestAction>())
        }

        @Singleton
        @TagProductArea(ProductArea.TEST)
        class TestAction @Inject constructor() : WebAction {
            @Post(CROSS_ENV_PATH)
            @CrossEnvAccess
            fun crossEnvPost(@RequestBody request: String): String {
                // This endpoint is specifically doing something with the request body to confirm that the authenticator didn't
                // delete it somehow.
                return request
            }

            @Get(CROSS_ENV_PATH)
            @CrossEnvAccess
            fun crossEnvGet(): String = "bar"

            @Post(OTHER_PATH)
            @AnyServiceAccess
            fun other(): String = "baz"
        }
    }
}

private const val CROSS_ENV_PATH = "/auth/cross-env"
private const val OTHER_PATH = "/auth/other"
