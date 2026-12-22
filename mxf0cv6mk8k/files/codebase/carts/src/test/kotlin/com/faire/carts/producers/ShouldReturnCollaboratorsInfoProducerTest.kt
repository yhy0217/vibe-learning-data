package com.faire.carts.producers

import com.faire.carts.CartRetailerFixture
import com.faire.carts.v2.BrandCartCollaboratorUtils
import com.faire.common.Token
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART_COLLABORATION)
internal class ShouldReturnCollaboratorsInfoProducerTest {
    private val mockBrandCartCollaboratorUtils = mockk<BrandCartCollaboratorUtils>()

    private val producer = ShouldReturnCollaboratorsInfoProducer(mockBrandCartCollaboratorUtils)

    @Test
    fun `producer returns correct value`() {
        val cartRetailerThatShouldReturn = CartRetailerFixture.create(token = Token.generate())
        every {
            mockBrandCartCollaboratorUtils.shouldReturnCollaboratorsInfo(cartRetailerThatShouldReturn.token)
        } returns true
        val cartRetailerThatShouldNotReturn = CartRetailerFixture.create(token = Token.generate())
        every {
            mockBrandCartCollaboratorUtils.shouldReturnCollaboratorsInfo(cartRetailerThatShouldNotReturn.token)
        } returns false

        assertThat(producer.produces(cartRetailerThatShouldReturn)).isTrue()
        assertThat(producer.produces(cartRetailerThatShouldNotReturn)).isFalse()
    }
}
