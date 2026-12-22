package com.faire.catalogs.product_option_3d_models.service

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductOption3dGlbCdnUrlsTest {
    @Test
    fun `builds a CDN URL from the env host and s3 key`() {
        val cdnUrl = ProductOption3dGlbCdnUrls.url(
            cdnHost = "https://cdn.prerelease.faire.dev/".toHttpUrl(),
            s3Key = "product-3d/po3d_9ugfxaw65u.glb",
        )

        with(cdnUrl) {
            assertThat(this).isEqualTo("https://cdn.prerelease.faire.dev/product-3d/po3d_9ugfxaw65u.glb")
            assertThat(this).doesNotContain("fastly")
        }
    }
}
