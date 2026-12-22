package com.faire.misk.logging

import com.faire.core.logging.Logger
import com.faire.core.logging.Redacted
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.requests.UrlCodec
import com.faire.core.session.RequestInformation
import com.faire.webserver.logging.QueryParamRedactor
import com.google.inject.Guice
import misk.web.QueryParam
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import kotlin.reflect.jvm.javaMethod

private val logger = Logger.getLogger(ProductArea.TEST)

@TagProductArea(ProductArea.WEBSERVER)
internal class MiskQueryParamNameExtractorTest {
    @Test
    fun `redacts redacted Misk QueryParam values`() {
        val rawQuery = "foo=1&bar=2&baz"
        val requestInformation = RequestInformation(
            method = "GET",
            headers = Headers.headersOf(),
            decodedQueryParams = UrlCodec.decodeQueryParameters(rawQuery),
            rawQueryString = rawQuery,
            ipAddress = null,
            currentUrl = "https://www.faire.com/api?$rawQuery".toHttpUrl(),
            userAgent = null,
            cookies = listOf(),
        )
        val redactor = Guice.createInjector(MiskQueryParamRedactorModule)
            .getInstance(QueryParamRedactor::class.java)

        assertThat(redactor.getRedactedUrl(requestInformation, ::doSomething.javaMethod))
            .isEqualTo("https://www.faire.com/api?foo=1&bar=[redacted]&baz")
    }

    private fun doSomething(
        @QueryParam("foo") foo: String?,
        @Redacted @QueryParam("bar") bar: String?,
    ) {
        logger.info("foo=$foo, bar=$bar")
    }
}
