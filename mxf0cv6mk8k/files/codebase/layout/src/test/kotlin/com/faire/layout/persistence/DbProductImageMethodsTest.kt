package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.core.cache.FakeWireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Image
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.lang.reflect.Field

private const val PRODUCT_FIRST_IMAGE_URL = "https://example.com/layout-product-first.bmp"
private const val PRODUCT_LATER_IMAGE_URL = "https://example.com/layout-product-later.bmp"
private const val PRODUCT_UNSEQUENCED_IMAGE_URL = "https://example.com/layout-product-unsequenced.bmp"

@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class DbProductImageMethodsTest {
    @Test
    fun `wired product images use product proto image list order`() {
        val laterImage = dbImage(
            url = PRODUCT_LATER_IMAGE_URL,
            type = Image.Type.PRODUCT,
            sequence = 2,
        )
        val firstImage = dbImage(
            url = PRODUCT_FIRST_IMAGE_URL,
            type = Image.Type.PRODUCT,
            sequence = 1,
        )
        val unsequencedImage = dbImage(
            url = PRODUCT_UNSEQUENCED_IMAGE_URL,
            type = Image.Type.PRODUCT,
            sequence = null,
        )
        val dbProduct = DbProduct()
        dbProduct.images.addAll(listOf(laterImage, unsequencedImage, firstImage))

        assertThat(dbProduct.getWiredSortedImages(FakeWireAdapter).map { it.token })
            .containsExactly(firstImage.token.id, laterImage.token.id, unsequencedImage.token.id)
    }

    private fun dbImage(
        url: String,
        type: Image.Type,
        sequence: Long?,
    ): DbLayoutImage {
        val dbImage = DbLayoutImage()
        dbImage.setField("token", Token.generate<IMAGE>())
        dbImage.setField("type", type)
        dbImage.url = url
        dbImage.sequence = sequence
        return dbImage
    }

    private fun Any.setField(name: String, value: Any?) {
        getDeclaredField(name).set(this, value)
    }

    private fun Any.getDeclaredField(name: String): Field {
        val field = javaClass.findDeclaredField(name)
        field.isAccessible = true
        return field
    }

    private fun Class<*>.findDeclaredField(name: String): Field {
        return try {
            getDeclaredField(name)
        } catch (exception: NoSuchFieldException) {
            superclass?.findDeclaredField(name) ?: throw exception
        }
    }
}
