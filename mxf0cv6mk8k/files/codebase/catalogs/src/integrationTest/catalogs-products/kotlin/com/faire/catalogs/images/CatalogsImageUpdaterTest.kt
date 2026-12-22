package com.faire.catalogs.images

import com.faire.api.isBadRequest
import com.faire.api.isIllegalArgumentException
import com.faire.brand.createBrand
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.images.service.CatalogsImageUpdater
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.common.StatefulFakeTokenGenerator
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.env.BackendConfigKey
import com.faire.core.env.ConfigVars
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.images.FakeInternalImageServiceApi
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.Image
import com.faire.test.RunJobs
import com.faire.test.asserts.containsExactly
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * This is loosely based on BackendImageUpdaterTest.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsImageUpdaterTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var imageUpdater: CatalogsImageUpdater

    @Inject
    private lateinit var catalogsImageFactory: CatalogsImageFactory

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var internalImageServiceApi: FakeInternalImageServiceApi

    @Inject
    private lateinit var tokenGenerator: StatefulFakeTokenGenerator

    @Inject
    private lateinit var wireAdapter: WireAdapter

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var configVars: ConfigVars

    private lateinit var productToken: Token<PRODUCT>
    private lateinit var ownerUserToken: Token<USER>
    private val defaultBrandImage = Image(
        width = 1280,
        height = 380,
        url = "https://faire-cdn.example.com/1496702092.png",
        type = Image.Type.DEFAULT_BRAND,
    )

    @BeforeEach
    fun setup() {
        val brand = serviceEventFixture.createBrand()
        productToken = productBuilderProvider.get().build(brand).token!!.toToken()
        ownerUserToken = brand.ownerUserToken!!

        configVars.overrideConfigValue(BackendConfigKey.FASTLY_CDN_URL, "https://faire-cdn.example.com")
        jobPublisher.clearJobs<UpdateImagesJob>()
        internalImageServiceApi.images.clear()
    }

    @Test
    fun `cannot update images when images are not in database already`() {
        val images = listOf(
            defaultBrandImage.copy(
                token = tokenGenerator.generateToken<IMAGE>(IMAGE).id,
            ),
        )

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)

            assertThatThrownBy {
                imageUpdater.updateInSession(session, dbProduct, images, ownerUserToken)
            }.isIllegalArgumentException(
                "Images not created before calling CatalogsImageUpdater.update: ${images.map { it.token }}",
            )
        }

        assertThat(jobPublisher.publishedJobs<UpdateImagesJob>()).isEmpty()
    }

    @Test
    @RunJobs
    fun `updates images when images exist`() {
        val images = catalogsImageFactory.createImages(
            images = listOf(defaultBrandImage),
            ownerUserToken = ownerUserToken,
        )
        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)

            imageUpdater.updateInSession(session, dbProduct, images, ownerUserToken)

            with(dbProduct.images.single()) {
                assertThat(height).isEqualTo(380L)
                assertThat(width).isEqualTo(1280L)
                assertThat(url).isEqualTo("https://faire-cdn.example.com/1496702092.png")
                assertThat(type).isEqualTo(Image.Type.DEFAULT_BRAND)
            }

            imageUpdater.updateInSession(session, dbProduct, images.map { it.copy(type = Image.Type.PRODUCT) }, null)
            with(dbProduct.images.single()) {
                assertThat(height).isEqualTo(380L)
                assertThat(width).isEqualTo(1280L)
                assertThat(url).isEqualTo("https://faire-cdn.example.com/1496702092.png")
                assertThat(type).isEqualTo(Image.Type.PRODUCT)
            }
        }

        assertThat(jobPublisher.publishedJobs<UpdateImagesJob>().single().updates.map { it.imageToken.id })
            .containsExactlyInAnyOrderElementsOf(images.map { it.token })

        // Make sure UpdateImagesJobHandler updated the Images service.
        with(internalImageServiceApi.images.values.single { it.token == images.single().token }) {
            assertThat(url).isEqualTo("https://faire-cdn.example.com/1496702092.png")
            assertThat(height).isEqualTo(380L)
            assertThat(width).isEqualTo(1280L)
            assertThat(type).isEqualTo(Image.Type.PRODUCT)
        }
    }

    @Test
    @RunJobs
    fun `does not call images service if no change is made`() {
        val images = catalogsImageFactory.createImages(
            images = listOf(defaultBrandImage),
            ownerUserToken = ownerUserToken,
        )
        val updatedImages = transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            assertThat(dbProduct.images).isNotEmpty()

            imageUpdater.updateInSession(session, dbProduct, images, ownerUserToken)
            dbProduct.images.map { wireAdapter.toWire(it) }
        }

        assertThat(jobPublisher.takePublishedJobs<UpdateImagesJob>().flatMap { it.updates.map { it.imageToken.id } })
            .containsExactlyInAnyOrderElementsOf(images.map { it.token })

        // This will cause UpdateImagesJobHandler to fail if it tries to update the Images service (image not found).
        internalImageServiceApi.images.clear()

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)

            imageUpdater.updateInSession(session, dbProduct, updatedImages, ownerUserToken)
        }

        assertThat(jobPublisher.publishedJobs<UpdateImagesJob>()).isEmpty()
    }

    @Test
    @RunJobs
    fun `does call images service if no change is made but url is not on CDN`() {
        val images = catalogsImageFactory.createImages(
            images = listOf(defaultBrandImage.copy(url = "https://not-the-cdn.example.com/image.png")),
            ownerUserToken = ownerUserToken,
        )
        val updatedImages = transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            val originalImages = dbProduct.images.toList()
            assertThat(originalImages).isNotEmpty()

            imageUpdater.updateInSession(session, dbProduct, images, ownerUserToken)

            assertThat(dbProduct.images).doesNotContainAnyElementsOf(originalImages)

            dbProduct.images.map { wireAdapter.toWire(it) }
        }

        assertThat(jobPublisher.takePublishedJobs<UpdateImagesJob>().flatMap { it.updates.map { it.imageToken.id } })
            .containsExactlyInAnyOrderElementsOf(images.map { it.token })

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)

            imageUpdater.updateInSession(session, dbProduct, updatedImages, ownerUserToken)
        }

        assertThat(
            jobPublisher.takePublishedJobs<UpdateImagesJob>().flatMap { job -> job.updates.map { it.imageToken.id } },
        )
            .containsExactlyInAnyOrderElementsOf(images.map { it.token })
    }

    @Test
    fun `fails when multiple HERO images are added`() {
        val imageList = listOf(
            Image(
                width = 1,
                height = 1,
                url = "https://faire-cdn.example.com/hero1.png",
                type = Image.Type.HERO,
            ),
            Image(
                width = 640,
                height = 640,
                url = "https://faire-cdn.example.com/hero2.png",
                type = Image.Type.HERO,
            ),
        )
        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)

            assertThatThrownBy {
                imageUpdater.updateInSession(session, dbProduct, imageList, ownerUserToken)
            }.isBadRequest()
        }

        assertThat(jobPublisher.publishedJobs<UpdateImagesJob>()).isEmpty()
    }

    @Test
    @RunJobs
    fun `handles an empty image list`() {
        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            val originalImages = dbProduct.images.toList()

            imageUpdater.updateInSession(session, dbProduct, listOf(), ownerUserToken)
            assertThat(dbProduct.images).containsExactlyElementsOf(originalImages)
        }

        assertThat(internalImageServiceApi.images).isEmpty()
        assertThat(jobPublisher.publishedJobs<UpdateImagesJob>()).isEmpty()
    }

    @Test
    fun `sequence numbers are applied as expected`() {
        val images = catalogsImageFactory.createImages(
            images = listOf(
                Image(url = "https://example.com/0.jpg"),
                Image(url = "https://example.com/1.jpg", sequence = 1),
                Image(url = "https://example.com/2.jpg", sequence = 2),
                Image(url = "https://example.com/8.jpg", sequence = 8),
                Image(url = "https://example.com/3.jpg"),
                Image(url = "https://example.com/4.jpg", sequence = 4),
                Image(url = "https://example.com/5.jpg"),
                Image(url = "https://example.com/6.jpg", sequence = 6),
            ),
            ownerUserToken = ownerUserToken,
        )

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)

            imageUpdater.updateInSession(session, dbProduct, images, null)

            assertThat(dbProduct.images.associate { it.url to it.sequence }).containsExactly(
                "https://example.com/0.jpg" to 0,
                "https://example.com/1.jpg" to 1,
                "https://example.com/2.jpg" to 2,
                "https://example.com/3.jpg" to 4,
                "https://example.com/4.jpg" to 4,
                "https://example.com/5.jpg" to 6,
                "https://example.com/6.jpg" to 6,
                "https://example.com/8.jpg" to 8,
            )
        }
    }
}
