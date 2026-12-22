package com.faire.carts.producers

import com.faire.carts.BrandCartCollaboratorFixture
import com.faire.carts.PaginatedBrandCartsDataFixture
import com.faire.carts.ValidatedGetCartRequestFixture
import com.faire.carts.client.BrandCartCollaboratorLoader
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.containsExactly
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.CART_COLLABORATION)
internal class CartCollaboratorsProducerTest {
    private val brandCartCollaboratorLoaderStub = mockk<BrandCartCollaboratorLoader>()

    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            bind<BrandCartCollaboratorLoader>().toInstance(brandCartCollaboratorLoaderStub)
        }
    }

    @Inject
    private lateinit var producer: CartCollaboratorsProducer

    @Test
    fun `producer returns empty map when shouldReturnCollaboratorsInfo is false`() {
        val cartToken = Token.generate<CART>()
        val validatedGetCartRequest = ValidatedGetCartRequestFixture.create(cartToken = cartToken)
        val brandTokens = (1..2).map { Token.generate<BRAND>() }
        val paginatedBrandCartsData = PaginatedBrandCartsDataFixture.create(brandTokens)

        val result = producer.produces(
            validatedGetCartRequest = validatedGetCartRequest,
            paginatedBrandCartsData = paginatedBrandCartsData,
            shouldReturnCollaboratorsInfo = false,
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `producer returns empty map when no brand carts exist`() {
        val cartToken = Token.generate<CART>()
        val validatedGetCartRequest = ValidatedGetCartRequestFixture.create(cartToken = cartToken)
        val paginatedBrandCartsData = PaginatedBrandCartsDataFixture.create(listOf())

        every {
            brandCartCollaboratorLoaderStub.loadCartCollaboratorsByBrandCartToken(cartToken, listOf())
        } returns mapOf()

        val result = producer.produces(
            validatedGetCartRequest = validatedGetCartRequest,
            paginatedBrandCartsData = paginatedBrandCartsData,
            shouldReturnCollaboratorsInfo = true,
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `producer returns single collaborator when one brand cart exists`() {
        val cartToken = Token.generate<CART>()
        val validatedGetCartRequest = ValidatedGetCartRequestFixture.create(cartToken = cartToken)
        val brandToken = Token.generate<BRAND>()
        val paginatedBrandCartsData = PaginatedBrandCartsDataFixture.create(listOf(brandToken))
        val collaborator = BrandCartCollaboratorFixture.create(
            brandCartToken = paginatedBrandCartsData.brandCarts.single().brandCart!!.token!!.toToken(),
        )
        val brandCartToken = paginatedBrandCartsData.brandCarts.single().brandCart!!.token!!.toToken<BRAND_CART>()

        every {
            brandCartCollaboratorLoaderStub.loadCartCollaboratorsByBrandCartToken(
                cartToken = cartToken,
                brandCartTokens = listOf(brandCartToken),
            )
        } returns mapOf(brandCartToken to listOf(collaborator))

        val result = producer.produces(
            validatedGetCartRequest = validatedGetCartRequest,
            paginatedBrandCartsData = paginatedBrandCartsData,
            shouldReturnCollaboratorsInfo = true,
        )

        assertThat(result).containsExactly(brandCartToken to listOf(collaborator))
    }

    @Test
    fun `producer returns multiple collaborators when multiple brand carts exist`() {
        val cartToken = Token.generate<CART>()
        val validatedGetCartRequest = ValidatedGetCartRequestFixture.create(cartToken = cartToken)
        val brandTokens = (1..2).map { Token.generate<BRAND>() }
        val paginatedBrandCartsData = PaginatedBrandCartsDataFixture.create(brandTokens)
        val collaborators = paginatedBrandCartsData.brandCarts.map { brandCart ->
            BrandCartCollaboratorFixture.create(brandCartToken = brandCart.brandCart!!.token!!.toToken())
        }
        val collaborator1 = collaborators[0]
        val collaborator2 = collaborators[1]
        val brandCartToken1 = paginatedBrandCartsData.brandCarts[0].brandCart!!.token!!.toToken<BRAND_CART>()
        val brandCartToken2 = paginatedBrandCartsData.brandCarts[1].brandCart!!.token!!.toToken<BRAND_CART>()

        every {
            brandCartCollaboratorLoaderStub.loadCartCollaboratorsByBrandCartToken(
                cartToken = cartToken,
                brandCartTokens = listOf(brandCartToken1, brandCartToken2),
            )
        } returns mapOf(
            brandCartToken1 to listOf(collaborator1),
            brandCartToken2 to listOf(collaborator2),
        )

        val result = producer.produces(
            validatedGetCartRequest = validatedGetCartRequest,
            paginatedBrandCartsData = paginatedBrandCartsData,
            shouldReturnCollaboratorsInfo = true,
        )

        assertThat(result).containsExactly(
            brandCartToken1 to listOf(collaborator1),
            brandCartToken2 to listOf(collaborator2),
        )
    }
}
