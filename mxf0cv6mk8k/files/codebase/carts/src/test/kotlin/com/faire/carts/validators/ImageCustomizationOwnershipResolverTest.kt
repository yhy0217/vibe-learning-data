package com.faire.carts.validators

import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.images.InternalImageClient
import com.faire.proto.data.ItemCustomization
import com.faire.retailers.internal_service.InternalImage
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class ImageCustomizationOwnershipResolverTest {
    private val internalImageClient = mockk<InternalImageClient>()
    private val resolver = ImageCustomizationOwnershipResolver(
        internalImageClient = internalImageClient,
        transactor = mockk(),
    )

    @Test
    fun `does not read the cart or call the images service when no customization carries a file`() {
        val owners = resolver.prefetchUnsavedImageOwners(
            cartToken = Token.generate<CART>(),
            customizations = listOf(ItemCustomization(value_ = "Alice")),
        )

        assertThat(owners).isEmpty()
    }

    @Test
    fun `maps each file to its owner and drops files with no owner`() {
        val ownedFileToken = Token.generate<IMAGE>()
        val unownedFileToken = Token.generate<IMAGE>()
        val ownerUserToken = Token.generate<USER>()
        every { internalImageClient.getInternalImages(setOf(ownedFileToken, unownedFileToken)) } returns listOf(
            InternalImage(token = ownedFileToken.id, ownerUserToken = ownerUserToken.id),
            InternalImage(token = unownedFileToken.id),
        )

        assertThat(resolver.fetchImageOwners(setOf(ownedFileToken, unownedFileToken)))
            .containsExactlyEntriesOf(mapOf(ownedFileToken to ownerUserToken))
    }
}
