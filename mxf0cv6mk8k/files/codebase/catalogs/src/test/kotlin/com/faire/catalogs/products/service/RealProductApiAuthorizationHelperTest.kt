package com.faire.catalogs.products.service

import com.faire.api.isNotFound
import com.faire.catalogs.brand.api.ProductApiAuthorizationHelper
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.product.FakeOwningBrandCache
import com.faire.product.OwningBrandCache
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCTS_API)
internal class RealProductApiAuthorizationHelperTest {

    private val brandA = Token.generate<BRAND>()
    private val brandB = Token.generate<BRAND>()
    private val productA = Token.generate<PRODUCT>()
    private val productB = Token.generate<PRODUCT>()

    @Test
    fun `checkCallerAccessToProduct - succeeds when user owns the product's brand`() {
        val sessionData = createSessionData(brandToken = brandA)
        val owningBrandCache = FakeOwningBrandCache(
            productOwnership = mapOf(productA to brandA),
        )
        val authHelper = createAuthHelper(owningBrandCache)

        // Should not throw
        authHelper.checkCallerAccessToProduct(productA, sessionData)
    }

    @Test
    fun `checkCallerAccessToProduct - throws 404 when user does not own the product's brand`() {
        val sessionData = createSessionData(brandToken = brandA)
        val owningBrandCache = FakeOwningBrandCache(
            productOwnership = mapOf(productB to brandB),
        )
        val authHelper = createAuthHelper(owningBrandCache)

        assertThatThrownBy {
            authHelper.checkCallerAccessToProduct(productB, sessionData)
        }.isNotFound()
            .hasMessageContaining("Product not found")
    }

    @Test
    fun `checkCallerAccessToProduct - succeeds when user owns the brand that owns the product`() {
        val sessionData = createSessionData(brandToken = brandB)
        val owningBrandCache = FakeOwningBrandCache(
            productOwnership = mapOf(productB to brandB),
        )
        val authHelper = createAuthHelper(owningBrandCache)

        // Should not throw as brandB owns productB
        authHelper.checkCallerAccessToProduct(productB, sessionData)
    }

    @Test
    fun `strict batch access rejects an unknown token alongside an owned token`() {
        val authHelper = createAuthHelper(FakeOwningBrandCache(productOwnership = mapOf(productA to brandA)))

        assertThatThrownBy {
            authHelper.checkCallerAccessToAllProducts(brandA, listOf(productA, productB))
        }.isNotFound()
    }

    @Test
    fun `strict batch access rejects a foreign token alongside an owned token`() {
        val owningBrandCache = FakeOwningBrandCache(productOwnership = mapOf(productA to brandA, productB to brandB))
        val authHelper = createAuthHelper(owningBrandCache)

        assertThatThrownBy {
            authHelper.checkCallerAccessToAllProducts(brandA, listOf(productA, productB))
        }.isNotFound()
    }

    @Test
    fun `strict batch access accepts all tokens owned by the brand`() {
        val owningBrandCache = FakeOwningBrandCache(productOwnership = mapOf(productA to brandA, productB to brandA))
        val authHelper = createAuthHelper(owningBrandCache)

        assertThatCode {
            authHelper.checkCallerAccessToAllProducts(brandA, listOf(productA, productB))
        }.doesNotThrowAnyException()
    }

    @Test
    fun `strict batch access accepts an empty list`() {
        val authHelper = createAuthHelper(FakeOwningBrandCache())

        assertThatCode {
            authHelper.checkCallerAccessToAllProducts(brandA, listOf())
        }.doesNotThrowAnyException()
    }

    private fun createAuthHelper(
        owningBrandCache: OwningBrandCache,
    ): ProductApiAuthorizationHelper {
        return RealProductApiAuthorizationHelper(
            owningBrandCache = owningBrandCache,
        )
    }

    private fun createSessionData(
        brandToken: Token<BRAND>?,
    ): SessionData = mockk {
        every { this@mockk.brandToken } returns brandToken
        every { isEmployeeOrUserOf(any<Token<BRAND>>()) } answers { firstArg<Token<BRAND>>() == brandToken }
    }
}
