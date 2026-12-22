package com.faire.misk.web.marshall

import com.faire.api.isInstanceOf
import com.faire.core.gson.BaseGsonTypeAdapterModule
import com.faire.core.gson.adapters.EnableFaireEnumValueCheck
import com.faire.core.gson.adapters.ThrowOnInvalidEnumValue
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.TestMiskCoreModule
import com.faire.proto.data.DismissAlertBannerRequest
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
import com.google.inject.AbstractModule
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.exceptions.BadRequestException
import misk.scope.ActionScope
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.marshal.Unmarshaller
import okhttp3.Headers
import okhttp3.MediaType.Companion.toMediaType
import okio.Buffer
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import kotlin.reflect.KType
import kotlin.reflect.full.createType

@MiskTest(startService = false)
@TagProductArea(ProductArea.WEBSERVER)
internal class GsonUnmarshallerModuleTest {
    @MiskTestModule
    private val module = Modules.override(
        GsonUnmarshallerModule, // must be installed first so that GsonUnmarshaller is the first in unmarshallers
        BaseGsonTypeAdapterModule(),
        TestMiskCoreModule(),
    ).with(
        object : AbstractModule() {
            override fun configure() {
                bind(Boolean::class.javaObjectType)
                    .annotatedWith(EnableFaireEnumValueCheck::class.java)
                    .toInstance(true)
                bind(Boolean::class.javaObjectType)
                    .annotatedWith(ThrowOnInvalidEnumValue::class.java)
                    .toInstance(false)
            }
        },
    )

    @Inject
    private lateinit var actionScope: ActionScope

    private val headers = Headers.Builder().build()

    private val jsonMediaType = "application/json".toMediaType()

    @Inject
    private lateinit var unmarshallers: Set<Unmarshaller.Factory>

    @Test
    fun `happy path`() {
        assertThatCode {
            unmarshalJson("""{"test":"A"}""")
        }.doesNotThrowAnyException()
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `invalid string`() {
        assertThatThrownBy {
            unmarshalJson("{{{{um9-2tcum-umj")
        }.isInstanceOf<BadRequestException>()

        assertThat(TestWarningAppender.takeLastMessage()).startsWith("Unable to unmarshall JSON")
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `invalid enum value`() {
        assertThatThrownBy {
            unmarshalJson("""{"test":"INVALID"}""")
        }.isInstanceOf<BadRequestException>()

        assertThat(TestWarningAppender.takeLastMessage()).startsWith("Unable to unmarshall JSON")
        assertThat(TestErrorAppender.takeLastMessage()).startsWith("Invalid enum value 'INVALID'")
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `oneOf violation`() {
        assertThatThrownBy {
            unmarshalJson(
                """{"retailer_token":"r_123123123123","brand_token":"b_123123123123"}""",
                DismissAlertBannerRequest::class.createType(),
            )
        }
            .isInstanceOf<BadRequestException>()
            .hasRootCauseInstanceOf(IllegalArgumentException::class.java)
            .hasRootCauseMessage("At most one of retailerToken, brandToken may be non-null")

        assertThat(TestWarningAppender.takeLastMessage()).startsWith("Unable to unmarshall JSON")
    }

    private fun unmarshalJson(
        json: String,
        type: KType = TestClass::class.createType(),
    ) {
        val buffer = Buffer()
        buffer.outputStream().use {
            it.write(json.toByteArray())
        }

        actionScope.create(mapOf()).inScope {
            val gsonUnmarshaller = unmarshallers.firstNotNullOf { it.create(jsonMediaType, type) }
            gsonUnmarshaller.unmarshal(headers, buffer)
        }
    }

    private enum class TestEnum { A, B }

    private data class TestClass(val test: TestEnum)
}
