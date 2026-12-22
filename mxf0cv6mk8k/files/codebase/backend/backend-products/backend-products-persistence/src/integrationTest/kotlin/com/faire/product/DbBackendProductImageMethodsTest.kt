package com.faire.product

import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.createProductOption
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.images.createImages
import com.faire.images.toImage
import com.faire.internal_service.InternalServiceModule
import com.faire.persistence.Transactor
import com.faire.proto.data.Brand
import com.faire.proto.data.Image
import com.faire.retailers.internal_service.CreateImagesRequest
import com.faire.test.BrandBuilder
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.ShareInjectorByModule
import com.faire.users.BrandUserTester
import com.faire.users.InternalServiceTester
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

private const val PRODUCT_IMAGE_URL = "https://example.com/product.bmp"
private const val PRODUCT_FIRST_IMAGE_URL = "https://example.com/product-first.bmp"
private const val PRODUCT_LATER_IMAGE_URL = "https://example.com/product-later.bmp"
private const val PRODUCT_LAST_IMAGE_URL = "https://example.com/product-last.bmp"
private const val OPTION_HERO_IMAGE_URL = "https://example.com/option-hero.bmp"
private const val PARENT_PRODUCT_IMAGE_URL = "https://example.com/parent-product.bmp"

@TagProductArea(ProductArea.PRODUCTS_API)
@ShareInjectorByModule(moduleName = "BackendProductsPersistenceTestModule", InternalServiceModule::class)
internal class DbBackendProductImageMethodsTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .addOverrideModules(BackendProductsPersistenceTestModule)
        .build()

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var internalServiceTesterFactory: InternalServiceTester.Factory

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var wireAdapter: WireAdapter

    private lateinit var brand: Brand
    private lateinit var brandUser: BrandUserTester
    private lateinit var internalServiceTester: InternalServiceTester

    @Before
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand.token!!)
        internalServiceTester = internalServiceTesterFactory.create("catalogs")
    }

    @Test
    fun `product primary image preserves legacy combined ranking across product and option images`() {
        val productImage = createImage(
            url = PRODUCT_IMAGE_URL,
            type = Image.Type.PRODUCT,
            sequence = 1,
            idempotenceToken = "product-primary",
        )
        val optionHeroImage = createImage(
            url = OPTION_HERO_IMAGE_URL,
            type = Image.Type.HERO,
            sequence = 0,
            idempotenceToken = "option-hero",
        )
        val product = serviceEventFixture.createProduct(
            brandToken = brand.token!!.toToken(),
            images = listOf(productImage),
        )
        serviceEventFixture.createProductOption(
            optionToken = Token.generate<PRODUCT_OPTION>(),
            productToken = product.token,
            name = "Test option",
            images = listOf(optionHeroImage),
        )

        transactor.callReplicaReadOnly { session ->
            with(ProductQueries.findByToken(session, product.token)) {
                assertThat(getBestImage()!!.token.id).isEqualTo(optionHeroImage.token)
                assertThat(getWiredBestImage(wireAdapter)!!.token).isEqualTo(optionHeroImage.token)
            }
        }
    }

    @Test
    fun `product option display image falls back to parent product image`() {
        val parentProductImage = createImage(
            url = PARENT_PRODUCT_IMAGE_URL,
            type = Image.Type.PRODUCT,
            sequence = 0,
            idempotenceToken = "parent-product",
        )
        val product = serviceEventFixture.createProduct(
            brandToken = brand.token!!.toToken(),
            images = listOf(parentProductImage),
        )
        val optionToken = Token.generate<PRODUCT_OPTION>()
        serviceEventFixture.createProductOption(
            optionToken = optionToken,
            productToken = product.token,
            name = "Test option",
            images = listOf(),
        )

        transactor.callReplicaReadOnly { session ->
            with(ProductOptionQueries.findByToken(session, optionToken)) {
                assertThat(getBestImageToDisplay()!!.token.id).isEqualTo(parentProductImage.token)
                assertThat(getWiredBestImage(wireAdapter)!!.token).isEqualTo(parentProductImage.token)
                assertThat(getWiredProductOptionBestImage(wireAdapter)).isNull()
            }
        }
    }

    @Test
    fun `wired product images use product proto image list order`() {
        val laterImage = createImage(
            url = PRODUCT_LATER_IMAGE_URL,
            type = Image.Type.PRODUCT,
            sequence = 2,
            idempotenceToken = "product-later",
        )
        val firstImage = createImage(
            url = PRODUCT_FIRST_IMAGE_URL,
            type = Image.Type.PRODUCT,
            sequence = 1,
            idempotenceToken = "product-first",
        )
        val lastImage = createImage(
            url = PRODUCT_LAST_IMAGE_URL,
            type = Image.Type.PRODUCT,
            sequence = 3,
            idempotenceToken = "product-last",
        )
        val product = serviceEventFixture.createProduct(
            brandToken = brand.token!!.toToken(),
            images = listOf(laterImage, lastImage, firstImage),
        )

        transactor.callReplicaReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token)

            assertThat(dbProduct.getWiredSortedImages(wireAdapter).map { it.token })
                .containsExactly(firstImage.token, laterImage.token, lastImage.token)
        }
    }

    private fun createImage(
        url: String,
        type: Image.Type,
        sequence: Long?,
        idempotenceToken: String,
    ): Image {
        return internalServiceTester.createImages(
            CreateImagesRequest(
                imageCreates = listOf(
                    CreateImagesRequest.ImageCreate(
                        width = 640,
                        height = 480,
                        tags = listOf("Product"),
                        type = type,
                        sequence = sequence,
                        url = url,
                        ownerUserToken = brandUser.userToken,
                        idempotenceToken = idempotenceToken,
                    ),
                ),
            ),
        ).images.single().toImage()
    }
}
