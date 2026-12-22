package com.faire.catalogs.images

import com.faire.brand.createBrand
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.images.service.CatalogsImageUpdater
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.infra.FaireCdns.FAIRE_CDN_BASE_URL
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.Image
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class UpdateImagesJobPreprocessorTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var imageUpdater: CatalogsImageUpdater

    @Inject
    private lateinit var catalogsImageFactory: CatalogsImageFactory

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    private lateinit var productToken: Token<PRODUCT>
    private lateinit var ownerUserToken: Token<USER>

    @BeforeEach
    fun setup() {
        val brand = serviceEventFixture.createBrand()
        productToken = productBuilderProvider.get().build(brand).token!!.toToken()
        ownerUserToken = brand.ownerUserToken!!
    }

    @Test
    fun `last job per image token is published`() {
        val images = catalogsImageFactory.createImages(
            images = listOf(
                Image(
                    width = 1280,
                    height = 380,
                    url = "$FAIRE_CDN_BASE_URL/brand.png",
                    type = Image.Type.DEFAULT_BRAND,
                ),
                Image(
                    width = 640,
                    height = 480,
                    url = "$FAIRE_CDN_BASE_URL/product.png",
                    type = Image.Type.PRODUCT,
                ),
            ),
            ownerUserToken = ownerUserToken,
        )
        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            imageUpdater.updateInSession(session, dbProduct, images.reversed(), ownerUserToken)
            imageUpdater.updateInSession(session, dbProduct, images.map { it.copy(tags = it.tags + "skipped") }, null)
            imageUpdater.updateInSession(session, dbProduct, images.map { it.copy(tags = it.tags + "another") }, null)
        }

        with(jobPublisher.takePublishedJobs<UpdateImagesJob>().single()) {
            assertThat(updates).containsExactlyInAnyOrder(
                UpdateImagesJob.Update(
                    imageToken = images.first().token!!.toToken(),
                    sequenceNumber = 0,
                    type = Image.Type.DEFAULT_BRAND,
                    tags = setOf("another", "Default Brand"),
                ),
                UpdateImagesJob.Update(
                    imageToken = images.last().token!!.toToken(),
                    sequenceNumber = 1,
                    type = Image.Type.PRODUCT,
                    tags = setOf("another", "Product"),
                ),
            )
        }
    }
}
