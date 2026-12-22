package com.faire.carts.producers

import com.faire.carts.validators.ImageCustomizationOwnershipResolver
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ItemCustomization
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class UnsavedImageOwnersProducerTest {
    private val imageCustomizationOwnershipResolver = mockk<ImageCustomizationOwnershipResolver>()
    private val producer = UnsavedImageOwnersProducer(imageCustomizationOwnershipResolver)

    @Test
    fun `returns the owners of unsaved images in the requested customizations`() {
        val cartToken = Token.generate<CART>()
        val imageToken = Token.generate<IMAGE>()
        val ownerToken = Token.generate<USER>()
        val customizations = listOf(ItemCustomization(fileToken = imageToken.id))
        every {
            imageCustomizationOwnershipResolver.prefetchUnsavedImageOwners(cartToken, customizations)
        } returns mapOf(imageToken to ownerToken)

        val result = producer.produces(cartToken, customizations)

        assertThat(result).isEqualTo(UnsavedImageOwners(ownerByImageToken = mapOf(imageToken to ownerToken)))
    }
}
