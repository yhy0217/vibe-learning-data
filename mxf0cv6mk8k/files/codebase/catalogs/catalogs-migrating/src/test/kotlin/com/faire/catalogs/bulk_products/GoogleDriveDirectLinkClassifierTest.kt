package com.faire.catalogs.bulk_products

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class GoogleDriveDirectLinkClassifierTest {
    @ParameterizedTest
    @ValueSource(
        strings = [
            "https://docs.google.com/uc?export=download&id=abc123",
            "https://docs.google.com/uc?id=abc123",
            "https://drive.usercontent.google.com/download?id=abc123&export=download",
            "https://drive.google.com/thumbnail?id=abc123",
            "https://drive.google.com/thumbnail?id=abc123&sz=w1000",
            "http://drive.google.com/thumbnail?id=abc123",
            "https://DOCS.GOOGLE.COM/uc?id=abc123",
        ],
    )
    fun `isDirectFileLink should recognize the drive links that point at the file`(url: String) {
        assertThat(GoogleDriveDirectLinkClassifier.isDirectFileLink(url)).isTrue()
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "https://drive.google.com/uc?id=abc123",
            "https://drive.google.com/file/d/abc123/view",
            "https://docs.google.com/download?id=abc123",
            "https://docs.google.com/uc/extra?id=abc123",
            "https://docs.google.com/document/d/abc123/edit",
            "https://drive.usercontent.google.com/uc?id=abc123",
            "https://drive.usercontent.google.com/download/abc123",
            "https://drive.google.com/thumbnails?id=abc123",
            "https://evildocs.google.com/uc?id=abc123",
            "https://docs.google.com.evil.example/uc?id=abc123",
            "https://cdn.example.com/thumbnail?id=abc123",
            "docs.google.com/uc?id=abc123",
            "not a url",
            "",
        ],
    )
    fun `isDirectFileLink should not recognize other urls`(url: String) {
        assertThat(GoogleDriveDirectLinkClassifier.isDirectFileLink(url)).isFalse()
    }
}
