package com.faire.product_detail_page.producers

import com.faire.badges.BadgesService
import com.faire.badges.toBadgeServiceProduct
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.cache.WireCache
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbProduct
import com.faire.layout.persistence.DbProduct.Companion.getProductsByTokens
import com.faire.proto.badges.Badge
import com.faire.proto.badges.BadgeList
import com.faire.proto.data.LayoutProduct
import com.faire.scope.LegacyRenderingConfig.PRODUCT_DETAILS_PAGE_PRODUCT
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductBadgesProducerTest {
    private val badgesService = mockk<BadgesService>()
    private val wireCache = mockk<WireCache>()

    private val producer = ProductBadgesProducer(badgesService = badgesService, wireCache = wireCache)

    private val productToken: Token<PRODUCT> = "p_test_product".toToken()

    @BeforeEach
    fun setUp() {
        mockkObject(DbProduct.Companion)
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(DbProduct.Companion)
    }

    @Test
    fun `produces returns the badge list for the wire-cached product`() {
        val badgeList = BadgeList(badges = listOf(Badge(priority = 1, type = Badge.BadgeType.NEW_BADGE)))
        stubWireCachedProductBadges(returns = mapOf(productToken.id to badgeList))

        assertThat(producer.produces(productToken)).isEqualTo(badgeList)
    }

    @Test
    fun `produces returns null when the product is not in the wire cache`() {
        every { wireCache.getProductsByTokens(listOf(productToken)) } returns mapOf()
        every {
            badgesService.getBadgesForProducts(products = listOf(), renderingConfig = PRODUCT_DETAILS_PAGE_PRODUCT)
        } returns mapOf()

        assertThat(producer.produces(productToken)).isNull()
    }

    @Test
    fun `produces returns an empty badge list when the badges service has no badges for the product`() {
        stubWireCachedProductBadges(returns = mapOf(productToken.id to BadgeList()))

        assertThat(producer.produces(productToken)).isEqualTo(BadgeList())
    }

    @Test
    fun `produces returns null when the badges service omits the product entirely`() {
        stubWireCachedProductBadges(returns = mapOf())

        assertThat(producer.produces(productToken)).isNull()
    }

    private fun stubWireCachedProductBadges(returns: Map<String, BadgeList>) {
        val layoutProduct = LayoutProduct(token = productToken.id, brandToken = "b_test_brand")

        every { wireCache.getProductsByTokens(listOf(productToken)) } returns mapOf(productToken to layoutProduct)
        every {
            badgesService.getBadgesForProducts(
                products = listOf(layoutProduct.toBadgeServiceProduct()),
                renderingConfig = PRODUCT_DETAILS_PAGE_PRODUCT,
            )
        } returns returns
    }
}
