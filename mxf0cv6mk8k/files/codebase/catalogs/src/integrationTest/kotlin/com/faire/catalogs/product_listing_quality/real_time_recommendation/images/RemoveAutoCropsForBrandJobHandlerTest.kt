package com.faire.catalogs.product_listing_quality.real_time_recommendation.images

import com.faire.brand.createBrand
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.images.CatalogsImageFactory
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.images.ImageUpdater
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

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
@MiskTest(startService = true)
internal class RemoveAutoCropsForBrandJobHandlerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var catalogsImageFactory: CatalogsImageFactory

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var imageUpdater: ImageUpdater

    @Inject
    private lateinit var handler: RemoveAutoCropsForBrandJobHandler

    private lateinit var brand: BrandEvent
    private lateinit var brandToken: Token<BRAND>
    private lateinit var productToken: Token<PRODUCT>
    private lateinit var heroImageToken: Token<IMAGE>

    @BeforeEach
    fun setup() {
        brand = serviceEventFixture.createBrand()
        brandToken = brand.token

        val brandUser = brandUserTesterFactory.signUp(brand)

        val images = catalogsImageFactory.createImages(
            images = listOf(
                Image(
                    width = 1024,
                    height = 1024,
                    tags = listOf("hero"),
                    type = Image.Type.HERO,
                    sequence = 1,
                    url = "http://test.test/hero.jpg",
                ),
            ),
            ownerUserToken = brandUser.getOwnerToken(),
        )

        val product = productBuilderProvider.get().build(brand)
        productToken = product.token!!.toToken()

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            imageUpdater.updateInSession(session, dbProduct, images, brandUser.getOwnerToken())
        }

        heroImageToken = images[0].token!!.toToken()
    }

    @Test
    fun `job completes without error`() {
        val result = handler.handle(RemoveAutoCropsForBrandJob(brandToken))

        assertThat(result.state).isEqualTo(RunState.DONE)
    }
}
