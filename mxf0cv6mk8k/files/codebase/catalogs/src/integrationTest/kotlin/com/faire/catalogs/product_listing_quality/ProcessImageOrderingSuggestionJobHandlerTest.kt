package com.faire.catalogs.product_listing_quality

import com.faire.brand.createBrand
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.ImageQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.product_listing_quality.jobs.ProcessImageOrderingSuggestionJob
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.images.ImageUpdater
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product_listing_quality.ImageOrderingModelVersion
import com.faire.product_listing_quality.ProductListingQualityImageOrderingTag.IMAGE_ORDERING_LIFESTYLE_V1_2ND
import com.faire.product_listing_quality.ProductListingQualityImageOrderingTag.IMAGE_ORDERING_LIFESTYLE_V1_3RD
import com.faire.product_listing_quality.ProductListingQualityImageOrderingTag.IMAGE_ORDERING_LIFESTYLE_V1_4TH
import com.faire.product_listing_quality.ProductListingQualityImageOrderingTag.IMAGE_ORDERING_V2_TAGS
import com.faire.proto.data.Image
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
@MiskTest(startService = true)
internal class ProcessImageOrderingSuggestionJobHandlerTest {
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

    @Inject
    private lateinit var imageUpdater: ImageUpdater

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setup() {
        brand = serviceEventFixture.createBrand()
    }

    @Test
    @RunJobs
    fun `applies one tag per suggested position`() {
        val productToken = buildProduct(imageCount = 5)
        val (second, third, fourth) = nonHeroTokens(productToken)

        publish(productToken, listOf(second, third, fourth))

        assertThat(tagsFor(second)).contains(IMAGE_ORDERING_LIFESTYLE_V1_2ND)
        assertThat(tagsFor(third)).contains(IMAGE_ORDERING_LIFESTYLE_V1_3RD)
        assertThat(tagsFor(fourth)).contains(IMAGE_ORDERING_LIFESTYLE_V1_4TH)
    }

    @Test
    @RunJobs
    fun `leaves the tags unchanged when the hero image is one of the suggested images`() {
        val productToken = buildProduct(imageCount = 5)
        val hero = heroToken(productToken)
        val nonHero = nonHeroTokens(productToken)
        val suggested = listOf(hero, nonHero[0], nonHero[1])
        addImageOrderingV2Tags(nonHero)

        publish(productToken, suggested)

        assertThat(suggested.flatMap { tagsFor(it) }).doesNotContain(
            IMAGE_ORDERING_LIFESTYLE_V1_2ND,
            IMAGE_ORDERING_LIFESTYLE_V1_3RD,
            IMAGE_ORDERING_LIFESTYLE_V1_4TH,
        )
        assertThat(nonHero.flatMap { tagsFor(it) }).containsAll(IMAGE_ORDERING_V2_TAGS)
    }

    @Test
    @RunJobs
    fun `moves the tags to the newly suggested images`() {
        val productToken = buildProduct(imageCount = 5)
        val images = nonHeroTokens(productToken)

        publish(productToken, images.take(3))
        publish(productToken, images.drop(1))

        assertThat(tagsFor(images[0])).doesNotContain(IMAGE_ORDERING_LIFESTYLE_V1_2ND)
        assertThat(tagsFor(images[1]))
            .contains(IMAGE_ORDERING_LIFESTYLE_V1_2ND)
            .doesNotContain(IMAGE_ORDERING_LIFESTYLE_V1_3RD)
        assertThat(tagsFor(images[2]))
            .contains(IMAGE_ORDERING_LIFESTYLE_V1_3RD)
            .doesNotContain(IMAGE_ORDERING_LIFESTYLE_V1_4TH)
        assertThat(tagsFor(images[3])).contains(IMAGE_ORDERING_LIFESTYLE_V1_4TH)
    }

    @Test
    @RunJobs
    fun `clears the IMAGE_ORDERING_V2 tags from the product's images`() {
        val productToken = buildProduct(imageCount = 5)
        val images = nonHeroTokens(productToken)
        addImageOrderingV2Tags(images)

        publish(productToken, listOf(images[3], images[0], images[1]))

        assertThat(images.flatMap { tagsFor(it) }).doesNotContainAnyElementsOf(IMAGE_ORDERING_V2_TAGS)
        assertThat(tagsFor(images[3])).contains(IMAGE_ORDERING_LIFESTYLE_V1_2ND)
        assertThat(tagsFor(images[0])).contains(IMAGE_ORDERING_LIFESTYLE_V1_3RD)
        assertThat(tagsFor(images[1])).contains(IMAGE_ORDERING_LIFESTYLE_V1_4TH)
    }

    private fun buildProduct(imageCount: Int): Token<PRODUCT> {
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
        return productBuilderProvider.get().setImages(listOf(hero) + rest).build(brand).token!!.toToken()
    }

    private fun publish(productToken: Token<PRODUCT>, imageTokens: List<Token<IMAGE>>) {
        val (second, third, fourth) = imageTokens
        jobPublisher.publish(
            ProcessImageOrderingSuggestionJob(
                productToken = productToken.id,
                secondImageToken = second.id,
                thirdImageToken = third.id,
                fourthImageToken = fourth.id,
                modelVersion = ImageOrderingModelVersion.IMAGE_ORDERING_LIFESTYLE_V1,
            ),
        )
    }

    private fun addImageOrderingV2Tags(imageTokens: List<Token<IMAGE>>) {
        transactor.callPrimary { session ->
            imageTokens.zip(IMAGE_ORDERING_V2_TAGS).forEach { (imageToken, tag) ->
                imageUpdater.addTag(session, ImageQueries.findByToken(session, imageToken), tag)
            }
        }
    }

    private fun heroToken(productToken: Token<PRODUCT>): Token<IMAGE> {
        return transactor.callPrimaryReadOnly { session ->
            ProductQueries.findByToken(session, productToken).getBestImage()!!.token
        }
    }

    /** Product images in PDP display order, excluding the hero. */
    private fun nonHeroTokens(productToken: Token<PRODUCT>): List<Token<IMAGE>> {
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
