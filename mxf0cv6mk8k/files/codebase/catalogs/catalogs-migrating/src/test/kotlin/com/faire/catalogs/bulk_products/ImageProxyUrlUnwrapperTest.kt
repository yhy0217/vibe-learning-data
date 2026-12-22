package com.faire.catalogs.bulk_products

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class ImageProxyUrlUnwrapperTest {
    @Test
    fun `unwraps a plain HTTP URL from wsrv`() {
        val result = ImageProxyUrlUnwrapper.unwrap("https://wsrv.nl/?url=http://cdn.example.com/photo.jpg&w=200")

        assertThat(result.toString()).isEqualTo("http://cdn.example.com/photo.jpg")
    }

    @Test
    fun `decodes a weserv URL exactly once without changing inner query escapes`() {
        val result = ImageProxyUrlUnwrapper.unwrap(
            "https://images.weserv.nl/?url=https%3A%2F%2Fcdn.example.com%2Fphoto.jpg%3Fx%3Da%252Fb%26y%3Dc%2Bd&output=png",
        )

        assertThat(result.toString()).isEqualTo("https://cdn.example.com/photo.jpg?x=a%2Fb&y=c+d")
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "https://wsrv.nl.example.com/?url=https://cdn.example.com/photo.jpg",
            "https://example.com/?url=https://cdn.example.com/photo.jpg",
            "https://wsrv.nl/?w=200",
            "https://wsrv.nl/?url=",
            "https://wsrv.nl/?url=cdn.example.com/photo.jpg",
            "https://wsrv.nl/?url=ftp://cdn.example.com/photo.jpg",
            "https://wsrv.nl/?url=https://",
        ],
    )
    fun `rejects URLs without a valid target on a recognized proxy`(url: String) {
        assertThat(ImageProxyUrlUnwrapper.unwrap(url)).isNull()
    }
}
