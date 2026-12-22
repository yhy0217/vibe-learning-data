package com.faire.catalogs.product_listing_quality

import com.faire.brand.createBrand
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.product_listing_quality.queries.ListingQualityProductReferenceQueries
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val LISTING_QUALITY_PRODUCT_IMAGE_URL = "https://example.com/listing-quality-product.jpg"
private const val LISTING_QUALITY_OPTION_IMAGE_URL = "https://example.com/listing-quality-option.jpg"
private const val LISTING_QUALITY_SIZE_VARIATION_NAME = "Size"
private const val LISTING_QUALITY_LARGE_VARIATION_VALUE = "Large"

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class DbCatalogsListingQualityProductReferenceTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setup() {
        brand = serviceEventFixture.createBrand()
    }

    @Test
    fun `getBestImage uses product images before option images`() {
        val directProductImage = productImage(
            url = LISTING_QUALITY_PRODUCT_IMAGE_URL,
            type = Image.Type.PRODUCT,
            sequence = 2,
        )
        val optionHeroImage = productImage(
            url = LISTING_QUALITY_OPTION_IMAGE_URL,
            type = Image.Type.HERO,
            sequence = 0,
        )
        val product = productBuilderProvider.get()
            .setImages(listOf(directProductImage))
            .addProductOptions(productOptionWithImages(listOf(optionHeroImage)))
            .build(brand)

        transactor.callPrimaryReadOnly { session ->
            val productReference = ListingQualityProductReferenceQueries.referenceByToken(
                session,
                product.token!!.toToken<PRODUCT>(),
            )
            val directProductImageToken = productReference.images.single().token.id

            assertThat(productReference.getBestImage()!!.token.id).isEqualTo(directProductImageToken)
        }
    }

    @Test
    fun `getBestImage falls back to option images when product has no images`() {
        val optionHeroImage = productImage(
            url = LISTING_QUALITY_OPTION_IMAGE_URL,
            type = Image.Type.HERO,
            sequence = 0,
        )
        val product = productBuilderProvider.get()
            .setLifecycleState(Product.LifecycleState.DRAFT)
            .setImages(listOf())
            .addProductOptions(productOptionWithImages(listOf(optionHeroImage)))
            .build(brand)

        transactor.callPrimaryReadOnly { session ->
            val productReference = ListingQualityProductReferenceQueries.referenceByToken(
                session,
                product.token!!.toToken<PRODUCT>(),
            )
            val optionHeroImageToken = productReference.options.single().images.single().token.id

            assertThat(productReference.getBestImage()!!.token.id).isEqualTo(optionHeroImageToken)
        }
    }

    private fun productImage(
        url: String,
        type: Image.Type,
        sequence: Long,
    ): Image {
        return Image(
            url = url,
            width = 100,
            height = 100,
            type = type,
            sequence = sequence,
        )
    }

    private fun productOptionWithImages(images: List<Image>): ProductOption {
        return ProductOption(
            variations = listOf(
                ProductVariation(
                    name = LISTING_QUALITY_SIZE_VARIATION_NAME,
                    value_ = LISTING_QUALITY_LARGE_VARIATION_VALUE,
                ),
            ),
            images = images,
        )
    }
}
