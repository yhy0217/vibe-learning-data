package com.faire.misk.common

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.squareup.wire.MessageSink
import com.squareup.wire.WireRpc
import misk.web.Get
import misk.web.PathPattern
import misk.web.Post
import misk.web.actions.WebAction
import misk.web.actions.WebActionEntry
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.WEBSERVER)
internal class WebActionPathConflictDetectorTest {
    @Test
    fun `camelCase and snake_case path params collapse to the same regex`() {
        assertThat(PathPattern.parse("/api/brands/{brandToken}/categories").regex.pattern())
            .isEqualTo(PathPattern.parse("/api/brands/{supplier_token}/categories").regex.pattern())
    }

    @Test
    fun `constrained path param regex compiles differently from a plain param`() {
        assertThat(PathPattern.parse("/api/items/{token:.+}").regex.pattern())
            .isNotEqualTo(PathPattern.parse("/api/items/{id}").regex.pattern())
    }

    @Test
    fun `overlapping constrained and plain path params are ambiguous`() {
        val failures = WebActionPathConflictDetector.detectConflicts(
            listOf(
                WebActionEntry(ConstrainedTokenAction::class, "/"),
                WebActionEntry(PlainIdAction::class, "/"),
            ),
        )

        assertThat(failures.filter { it.startsWith("Ambiguous GET path templates") }).singleElement().satisfies({ failure ->
            assertThat(failure).contains("ConstrainedTokenAction")
            assertThat(failure).contains("PlainIdAction")
        })
        assertThat(failures).anyMatch { it.startsWith("Ambiguous HEAD path templates") }
    }

    @Test
    fun `detects duplicate HTTP paths that differ only by path param name`() {
        val failures = WebActionPathConflictDetector.detectConflicts(
            listOf(
                WebActionEntry(BrandTokenAction::class, "/"),
                WebActionEntry(SupplierTokenAction::class, "/"),
            ),
        )

        assertThat(failures.filter { it.startsWith("Duplicate GET") }).singleElement().satisfies({ failure ->
            assertThat(failure).contains("BrandTokenAction")
            assertThat(failure).contains("SupplierTokenAction")
        })
        assertThat(failures).anyMatch { it.startsWith("Duplicate HEAD") }
    }

    @Test
    fun `different HTTP methods on the same path are allowed`() {
        val failures = WebActionPathConflictDetector.detectConflicts(
            listOf(
                WebActionEntry(GetBrandAction::class, "/"),
                WebActionEntry(PostBrandAction::class, "/"),
            ),
        )

        assertThat(failures).isEmpty()
    }

    @Test
    fun `url path prefix is applied before comparing routes`() {
        val failures = WebActionPathConflictDetector.detectConflicts(
            listOf(
                WebActionEntry(RelativeBrandAction::class, "/internal/"),
                WebActionEntry(AbsoluteBrandAction::class, "/"),
            ),
        )

        assertThat(failures.filter { it.startsWith("Duplicate GET") }).singleElement().satisfies({ failure ->
            assertThat(failure).contains("RelativeBrandAction")
            assertThat(failure).contains("AbsoluteBrandAction")
        })
    }

    @Test
    fun `non conflicting paths pass`() {
        val failures = WebActionPathConflictDetector.detectConflicts(
            listOf(
                WebActionEntry(BrandTokenAction::class, "/"),
                WebActionEntry(ProductsAction::class, "/"),
            ),
        )

        assertThat(failures).isEmpty()
    }

    @Test
    fun `nested paths across WebActions are allowed under Misk routing`() {
        val failures = WebActionPathConflictDetector.detectConflicts(
            listOf(
                WebActionEntry(BrandRootAction::class, "/"),
                WebActionEntry(BrandProductsAction::class, "/"),
            ),
        )

        assertThat(failures).isEmpty()
    }

    @Test
    fun `nested paths on the same WebAction are allowed`() {
        val failures = WebActionPathConflictDetector.detectConflicts(
            listOf(WebActionEntry(BrandNestedAction::class, "/")),
        )

        assertThat(failures).isEmpty()
    }

    @Test
    fun `unary WireRpc synthetic JSON POST collides with an explicit Post on the same path`() {
        val failures = WebActionPathConflictDetector.detectConflicts(
            listOf(
                WebActionEntry(UnaryGrpcBrandAction::class, "/"),
                WebActionEntry(JsonPostBrandAction::class, "/"),
            ),
        )

        assertThat(failures.filter { it.startsWith("Duplicate POST") }).singleElement().satisfies({ failure ->
            assertThat(failure).contains("UnaryGrpcBrandAction")
            assertThat(failure).contains("JsonPostBrandAction")
        })
    }

    @Test
    fun `streaming WireRpc does not synthesize a JSON POST route`() {
        val failures = WebActionPathConflictDetector.detectConflicts(
            listOf(
                WebActionEntry(StreamingGrpcBrandAction::class, "/"),
                WebActionEntry(JsonPostBrandAction::class, "/"),
            ),
        )

        assertThat(failures).isEmpty()
    }

    private class BrandTokenAction : WebAction {
        @Get("/api/brands/{brandToken}")
        fun get() = Unit
    }

    private class ConstrainedTokenAction : WebAction {
        @Get("/api/items/{token:.+}")
        fun get() = Unit
    }

    private class PlainIdAction : WebAction {
        @Get("/api/items/{id}")
        fun get() = Unit
    }

    private class SupplierTokenAction : WebAction {
        @Get("/api/brands/{supplier_token}")
        fun get() = Unit
    }

    private class GetBrandAction : WebAction {
        @Get("/api/brands/{brandToken}")
        fun get() = Unit
    }

    private class PostBrandAction : WebAction {
        @Post("/api/brands/{brandToken}")
        fun post() = Unit
    }

    private class RelativeBrandAction : WebAction {
        @Get("/brands/{brandToken}")
        fun get() = Unit
    }

    private class AbsoluteBrandAction : WebAction {
        @Get("/internal/brands/{brandToken}")
        fun get() = Unit
    }

    private class ProductsAction : WebAction {
        @Get("/api/products/{productToken}")
        fun get() = Unit
    }

    private class BrandRootAction : WebAction {
        @Get("/api/brands/{brandToken}")
        fun get() = Unit
    }

    private class BrandProductsAction : WebAction {
        @Get("/api/brands/{supplier_token}/products")
        fun get() = Unit
    }

    private class BrandNestedAction : WebAction {
        @Get("/api/brands/{brandToken}")
        fun get() = Unit

        @Get("/api/brands/{brandToken}/products")
        fun products() = Unit
    }

    private class UnaryGrpcBrandAction : WebAction {
        @WireRpc(
            path = "/api/brands/{brandToken}",
            requestAdapter = "com.faire.test.Request#ADAPTER",
            responseAdapter = "com.faire.test.Response#ADAPTER",
        )
        fun get(request: String): String = request
    }

    private class StreamingGrpcBrandAction : WebAction {
        @WireRpc(
            path = "/api/brands/{brandToken}",
            requestAdapter = "com.faire.test.Request#ADAPTER",
            responseAdapter = "com.faire.test.Response#ADAPTER",
        )
        fun get(request: String, sink: MessageSink<String>) {
            sink.write(request)
        }
    }

    private class JsonPostBrandAction : WebAction {
        @Post("/api/brands/{brandToken}")
        fun post() = Unit
    }
}
