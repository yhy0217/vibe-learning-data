package com.faire.product_detail_page.producers

import com.faire.badges.GuidepostSetting.DEBUG_BADGES_ENABLED
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.images.to3x4Image
import com.faire.pdp.PdpSetting.DISABLE_PDP_VERTICAL_IMAGE_261014
import com.faire.product_detail_page.producers.BaseProductProducer.BaseProductData
import com.faire.proto.badges.Badge
import com.faire.proto.badges.BadgeList
import com.faire.proto.data.Image
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.ProductPageResponse.PdpProduct.Visuals
import com.faire.proto.data.Video
import com.faire.proto.video.ProductVideo
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val HERO_IMAGE = Image(
    token = "i_hero",
    url = "hero.jpg",
    type = Image.Type.HERO,
    height = 100L,
    width = 50L,
)
private val PRODUCT_IMAGE = Image(
    token = "i_2",
    url = "other.jpg",
    type = Image.Type.PRODUCT,
    height = 100L,
    width = 50L,
)

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductVisualsProducerTest {
    private val settings = mockk<Settings>()
    private val producer = ProductVisualsProducer(settings)
    private val testRetailerToken = "123".toToken<RETAILER>()

    @BeforeEach
    fun setUp() {
        every { settings.get(testRetailerToken, DEBUG_BADGES_ENABLED) } returns true
        every { settings.get(any<SessionData>(), DISABLE_PDP_VERTICAL_IMAGE_261014) } returns false
    }

    @Test
    fun `does not filter out badges with displayToUser false when debugging is enabled`() {
        val result = produceProductVisuals(
            isImpersonating = true,
            badgeList = BadgeList(listOf(Badge(displayToUser = false))),
        )

        assertThat(result.badges).hasSize(1)
    }

    @Test
    fun `produces no badges when the badge list is null`() {
        assertThat(produceProductVisuals(badgeList = null).badges).isEmpty()
    }

    @Test
    fun `produces no badges when the badge list is empty`() {
        assertThat(produceProductVisuals().badges).isEmpty()
    }

    @Test
    fun `a non-impersonating user only receives badges with displayToUser true despite the setting being on`() {
        val badgeList = BadgeList(listOf(Badge(displayToUser = false), Badge(displayToUser = true)))

        assertThat(produceProductVisuals(badgeList = badgeList).badges.single().displayToUser).isTrue()
    }

    // The setting is read per retailer, so a session without one must fall back to filtering rather than
    // treating the absent token as a debugging session.
    @Test
    fun `filters on displayToUser when the session has no retailer token`() {
        assertThat(produceProductVisuals(retailerTokenParam = null).badges).isEmpty()
    }

    @Test
    fun `only sees badges with displayToUser true when debugging is disabled`() {
        every { settings.get(testRetailerToken, DEBUG_BADGES_ENABLED) } returns false
        val badgeList = BadgeList(listOf(Badge(displayToUser = false), Badge(displayToUser = true)))

        val result = produceProductVisuals(isImpersonating = true, badgeList = badgeList)

        assertThat(result.badges.single().displayToUser).isTrue()
    }

    @Test
    fun `produces product images including an empty list`() {
        assertThat(produceProductVisuals().images).isEmpty()

        val image = Image(altText = "Finding Nemo")
        assertThat(produceProductVisuals(images = listOf(image)).images.single()).isEqualTo(image)
    }

    @Test
    fun `produces product videos including an empty list`() {
        assertThat(produceProductVisuals().videos).isEmpty()

        val productVideo = ProductVideo(video = Video(url = "http://example.com"))
        assertThat(produceProductVisuals(videos = listOf(productVideo)).videos.single()).isEqualTo(productVideo)
    }

    @Test
    fun `shows vertical images when the majority are vertical`() {
        val images = listOf(verticalImage("1"), verticalImage("2"))

        assertThat(
            produceProductVisuals(images = images, isProductEligibleForVerticalImagery = true).showVerticalImage,
        ).isTrue()
    }

    @Test
    fun `does not show vertical images or convert them when the kill switch is on`() {
        every { settings.get(any<SessionData>(), DISABLE_PDP_VERTICAL_IMAGE_261014) } returns true

        val result = produceProductVisuals(
            images = listOf(HERO_IMAGE, PRODUCT_IMAGE),
            isProductEligibleForVerticalImagery = true,
        )

        assertThat(result.showVerticalImage).isFalse()
        assertThat(result.images).containsExactly(HERO_IMAGE, PRODUCT_IMAGE)
    }

    @Test
    fun `does not show vertical images when the product is ineligible`() {
        val images = listOf(verticalImage("1"), verticalImage("2"))

        assertThat(
            produceProductVisuals(images = images, isProductEligibleForVerticalImagery = false).showVerticalImage,
        ).isFalse()
    }

    @Test
    fun `does not show vertical images when there are no images`() {
        assertThat(
            produceProductVisuals(images = listOf(), isProductEligibleForVerticalImagery = true).showVerticalImage,
        ).isFalse()
    }

    @Test
    fun `shows vertical images when the primary image is vertical`() {
        val images = listOf(verticalImage("1"), horizontalImage("2"), horizontalImage("3"))

        assertThat(
            produceProductVisuals(images = images, isProductEligibleForVerticalImagery = true).showVerticalImage,
        ).isTrue()
    }

    @Test
    fun `does not show vertical images when neither the primary nor the majority are vertical`() {
        val images = listOf(horizontalImage("1"), horizontalImage("2"), verticalImage("3"))

        assertThat(
            produceProductVisuals(images = images, isProductEligibleForVerticalImagery = true).showVerticalImage,
        ).isFalse()
    }

    @Test
    fun `shows vertical images when the majority are vertical even if the primary is horizontal`() {
        val images = listOf(horizontalImage("1"), verticalImage("2"), verticalImage("3"))

        assertThat(
            produceProductVisuals(images = images, isProductEligibleForVerticalImagery = true).showVerticalImage,
        ).isTrue()
    }

    @Test
    fun `converts every image to 3x4 when showing vertical images`() {
        val result = produceProductVisuals(
            images = listOf(HERO_IMAGE, PRODUCT_IMAGE),
            isProductEligibleForVerticalImagery = true,
        )

        assertThat(result.images[0]).isEqualTo(HERO_IMAGE.to3x4Image())
        assertThat(result.images[1]).isEqualTo(PRODUCT_IMAGE.to3x4Image())
        assertThat(result.clientRendersVerticalImage).isTrue()
    }

    @Test
    fun `flags vertical images but leaves them unconverted when the client does not render vertical imagery`() {
        val result = produceProductVisuals(
            images = listOf(HERO_IMAGE, PRODUCT_IMAGE),
            isProductEligibleForVerticalImagery = true,
            clientRendersVerticalImagery = false,
        )

        assertThat(result.showVerticalImage).isTrue()
        assertThat(result.images).containsExactly(HERO_IMAGE, PRODUCT_IMAGE)
        assertThat(result.clientRendersVerticalImage).isFalse()
    }

    @Test
    fun `leaves images unconverted when not showing vertical images`() {
        val result = produceProductVisuals(
            images = listOf(HERO_IMAGE, PRODUCT_IMAGE),
            isProductEligibleForVerticalImagery = false,
        )

        assertThat(result.images[0]).isEqualTo(HERO_IMAGE)
        assertThat(result.images[1]).isEqualTo(PRODUCT_IMAGE)
    }

    // The replica's declared image order is what gets sorted, so the hero moving to the front must not disturb
    // the relative order of the rest.
    @Test
    fun `sorts the hero image first while preserving the order of the others`() {
        val images = listOf(
            productImage("image_1"),
            Image(token = "image_2", type = Image.Type.HERO),
            productImage("image_3"),
            productImage("image_4"),
        )

        val result = produceProductVisuals(images = images)

        assertThat(result.images.map { it.token })
            .containsExactly("image_2", "image_1", "image_3", "image_4")
    }

    private fun verticalImage(token: String): Image = Image(token = token, height = 100L, width = 50L)
    private fun horizontalImage(token: String): Image = Image(token = token, width = 100L, height = 50L)
    private fun productImage(token: String): Image = Image(token = token, type = Image.Type.PRODUCT)

    private fun produceProductVisuals(
        isImpersonating: Boolean = false,
        retailerTokenParam: Token<RETAILER>? = testRetailerToken,
        images: List<Image> = listOf(),
        videos: List<ProductVideo> = listOf(),
        badgeList: BadgeList? = BadgeList(),
        isProductEligibleForVerticalImagery: Boolean = false,
        clientRendersVerticalImagery: Boolean = true,
    ): Visuals {
        val sessionData = mockk<SessionData> {
            every { isEmployeeImpersonating } returns isImpersonating
            every { retailerToken } returns retailerTokenParam
        }
        val productData = mockk<BaseProductData> {
            every { product } returns LayoutProduct(images = images)
        }

        return producer.produces(
            sessionData = sessionData,
            baseProductData = productData,
            badgeList = badgeList,
            videos = videos,
            isProductEligibleForVerticalImagery = isProductEligibleForVerticalImagery,
            clientRendersVerticalImagery = clientRendersVerticalImagery,
        )
    }
}
