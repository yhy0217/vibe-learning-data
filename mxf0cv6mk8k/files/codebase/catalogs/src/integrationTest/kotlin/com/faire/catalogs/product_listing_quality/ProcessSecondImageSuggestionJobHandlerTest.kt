package com.faire.catalogs.product_listing_quality

import com.faire.brand.createBrand
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.ImageQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.product_listing_quality.jobs.ProcessSecondImageSuggestionJob
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product_listing_quality.ProductListingQualityImageOrderingTag.IMAGE_ORDERING_SIP_V1
import com.faire.proto.data.Image
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductOption.Price
import com.faire.proto.data.ProductVariation
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
@MiskTest(startService = true)
internal class ProcessSecondImageSuggestionJobHandlerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var wireAdapter: WireAdapter

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setup() {
        brand = serviceEventFixture.createBrand()
    }

    @Test
    @RunJobs
    fun `applies the tag to a later image when the product has more than four images`() {
        val productToken = buildProduct(imageCount = 5)
        val laterImage = orderedNonHeroTokens(productToken)[1] // shown third

        publish(productToken, laterImage)

        assertThat(tagsFor(laterImage)).contains(IMAGE_ORDERING_SIP_V1)
    }

    @Test
    @RunJobs
    fun `applies the tag to a later image when the product has exactly three images`() {
        val productToken = buildProduct(imageCount = 3)
        val laterImage = orderedNonHeroTokens(productToken).last() // shown third

        publish(productToken, laterImage)

        assertThat(tagsFor(laterImage)).contains(IMAGE_ORDERING_SIP_V1)
    }

    @Test
    @RunJobs
    fun `does not apply the tag when the product has fewer than three images`() {
        val productToken = buildProduct(imageCount = 2)
        val laterImage = orderedNonHeroTokens(productToken).last()

        publish(productToken, laterImage)

        assertThat(tagsFor(laterImage)).doesNotContain(IMAGE_ORDERING_SIP_V1)
    }

    @Test
    @RunJobs
    fun `does not apply the tag when the selected image is the hero image`() {
        val productToken = buildProduct(imageCount = 5)
        val hero = heroToken(productToken)

        publish(productToken, hero)

        assertThat(tagsFor(hero)).doesNotContain(IMAGE_ORDERING_SIP_V1)
    }

    @Test
    @RunJobs
    fun `does not apply the tag when the selected image is the first non-hero image`() {
        val productToken = buildProduct(imageCount = 5)
        val firstNonHero = orderedNonHeroTokens(productToken).first()

        publish(productToken, firstNonHero)

        assertThat(tagsFor(firstNonHero)).doesNotContain(IMAGE_ORDERING_SIP_V1)
    }

    @Test
    @RunJobs
    fun `moves the tag from a previously tagged image to the newly selected image`() {
        val productToken = buildProduct(imageCount = 5)
        val nonHeroImages = orderedNonHeroTokens(productToken)
        val firstTarget = nonHeroImages[1]
        val secondTarget = nonHeroImages[2]

        publish(productToken, firstTarget)
        assertThat(tagsFor(firstTarget)).contains(IMAGE_ORDERING_SIP_V1)

        publish(productToken, secondTarget)
        assertThat(tagsFor(secondTarget)).contains(IMAGE_ORDERING_SIP_V1)
        assertThat(tagsFor(firstTarget)).doesNotContain(IMAGE_ORDERING_SIP_V1)
    }

    @Test
    @RunJobs
    fun `applies the tag for products whose options have images even when the image is shown first`() {
        val productToken = buildProductWithOptionImages()
        val hero = heroToken(productToken)

        publish(productToken, hero)

        assertThat(tagsFor(hero)).contains(IMAGE_ORDERING_SIP_V1)
    }

    private fun buildProduct(imageCount: Int): Token<PRODUCT> {
        return productBuilderProvider.get().setImages(productImages(imageCount)).build(brand).token!!.toToken()
    }

    private fun buildProductWithOptionImages(): Token<PRODUCT> {
        val images = productImages(imageCount = 5)
        return productBuilderProvider.get()
            .setImages(images)
            .addProductOptions(
                ProductOption(
                    variations = listOf(ProductVariation("Size", "Large")),
                    prices = listOf(
                        Price(
                            geoConstraint = GeoConstraint(country = ISO3166Alpha3.USA),
                            wholesalePrice = moneyOf(20_00L, CurrencyUnit.USD),
                            retailPrice = moneyOf(29_99L, CurrencyUnit.USD),
                        ),
                    ),
                    images = images,
                ),
            )
            .build(brand)
            .token!!.toToken()
    }

    private fun productImages(imageCount: Int): List<Image> {
        val hero = Image(url = "http://test.test/hero.jpg", height = 100, width = 100, type = Image.Type.HERO, sequence = 0)
        val rest = (1 until imageCount).map { sequence ->
            Image(
                url = "http://test.test/product$sequence.jpg",
                height = 100,
                width = 100,
                type = Image.Type.PRODUCT,
                sequence = sequence.toLong(),
            )
        }
        return listOf(hero) + rest
    }

    private fun publish(productToken: Token<PRODUCT>, imageToken: Token<IMAGE>) {
        jobPublisher.publish(
            ProcessSecondImageSuggestionJob(
                productToken = productToken.id,
                imageToken = imageToken.id,
            ),
        )
    }

    private fun heroToken(productToken: Token<PRODUCT>): Token<IMAGE> {
        return transactor.callPrimaryReadOnly { session ->
            ProductQueries.findByToken(session, productToken).getBestImage()!!.token
        }
    }

    /** Product images in PDP display order, excluding the hero, mirroring how the handler picks the first non-hero. */
    private fun orderedNonHeroTokens(productToken: Token<PRODUCT>): List<Token<IMAGE>> {
        return transactor.callPrimaryReadOnly { session ->
            val product = ProductQueries.findByToken(session, productToken)
            val hero = product.getBestImage()!!.token
            product.getWiredSortedImages(wireAdapter).map { it.token!!.toToken<IMAGE>() }.filter { it != hero }
        }
    }

    private fun tagsFor(imageToken: Token<IMAGE>): Set<String> {
        return transactor.callPrimaryReadOnly { session -> ImageQueries.findByToken(session, imageToken).tags }
    }
}
