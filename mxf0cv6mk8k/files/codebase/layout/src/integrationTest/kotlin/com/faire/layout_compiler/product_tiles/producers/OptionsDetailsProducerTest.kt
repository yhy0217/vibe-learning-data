package com.faire.layout_compiler.product_tiles.producers

import com.faire.brands.BrandEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.common.TokenType
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestSessionDataProvider
import com.faire.enrichment.products.EnrichmentProduct
import com.faire.enrichment.products.SwatchImageUtils.AUTO_ASSIGNED_SWATCH_IMAGE_TAG
import com.faire.enrichment.products.producers.OptionsDetailsProducer
import com.faire.enrichment.products.producers.SwatchAndOptionComputer.ProductSwatchAndOptions
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.proto.data.Image
import com.faire.proto.data.LeanProductTile.OptionsDetails.SwatchAndOption
import com.faire.proto.data.ProductVariationType
import com.faire.proto.languages.Language
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_TILE)
internal class OptionsDetailsProducerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var optionsDetailsProducer: OptionsDetailsProducer

    @Inject
    private lateinit var stringTranslator: StringTranslator

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    private lateinit var brand: BrandEvent
    private lateinit var product: ProductEvent

    @BeforeEach
    fun beforeEach() {
        brand = testSetupHelper.createBrand(initialProductCount = 0)
        product = testSetupHelper.createProductForBrand(brand.token)
    }

    @Test
    fun `optionDetailsProducer populates color text`() {
        val enrichmentProduct = createEnrichmentProduct(
            product = product,
            optionCountByVariationType = mapOf(ProductVariationType.COLOR to 3),
            swatchPreviewImages = listOf(),
        )

        sessionDataProvider.setRetailerUser()
        val productOptionsDetails = optionsDetailsProducer.produces(
            products = listOf(enrichmentProduct),
            swatchesAndOptionsByProduct = mapOf(),
            isApparelOrFootwearByProductToken = mapOf(enrichmentProduct.token to false),
        ).values.single()
        assertThat(productOptionsDetails.optionsDetails.text).isEqualTo("3 colors")
        assertThat(productOptionsDetails.defaultOptionToken).isNull()
    }

    @Test
    fun `optionDetailsProducer populates size text`() {
        val enrichmentProduct = createEnrichmentProduct(
            product = product,
            optionCountByVariationType = mapOf(ProductVariationType.SIZE to 3),
            swatchPreviewImages = listOf(),
        )

        sessionDataProvider.setRetailerUser()
        val productOptionsDetails = optionsDetailsProducer.produces(
            products = listOf(enrichmentProduct),
            swatchesAndOptionsByProduct = mapOf(),
            isApparelOrFootwearByProductToken = mapOf(enrichmentProduct.token to false),
        ).values.single()
        assertThat(productOptionsDetails.optionsDetails.text).isEqualTo("3 sizes")
        assertThat(productOptionsDetails.defaultOptionToken).isNull()
    }

    @Test
    fun `optionDetailsProducer populates swatch text correctly when images exceed NUMBER_OF_SWATCH_IMAGES_TO_DISPLAY`() {
        val swatchPreviewImages = (1..6).map { Image(url = "http://example.com/$it") }
        val enrichmentProduct = createEnrichmentProduct(
            product = product,
            optionCountByVariationType = mapOf(ProductVariationType.COLOR to 6),
            swatchPreviewImages = swatchPreviewImages,
        )

        sessionDataProvider.setRetailerUser()
        val productOptionsDetails = optionsDetailsProducer.produces(
            products = listOf(enrichmentProduct),
            swatchesAndOptionsByProduct = mapOf(),
            isApparelOrFootwearByProductToken = mapOf(enrichmentProduct.token to false),
        ).values.single()
        // number of colors - NUMBER_OF_SWATCH_IMAGES_TO_DISPLAY = 6 - 5 = 1
        with(productOptionsDetails.optionsDetails.swatchDetails!!) {
            assertThat(formattedRemainingOptionCount).isEqualTo("+1")
            assertThat(this.swatchPreviewImages).isEqualTo(swatchPreviewImages)
        }
    }

    @Test
    fun `optionDetailsProducer populates swatch text correctly when images are less than NUMBER_OF_SWATCH_IMAGES_TO_DISPLAY`() {
        val swatchPreviewImages = (1..4).map { Image(url = "http://example.com/$it") }
        val enrichmentProduct = createEnrichmentProduct(
            product = product,
            optionCountByVariationType = mapOf(ProductVariationType.COLOR to 4),
            swatchPreviewImages = swatchPreviewImages,
        )

        sessionDataProvider.setRetailerUser()
        val productOptionsDetails = optionsDetailsProducer.produces(
            products = listOf(enrichmentProduct),
            swatchesAndOptionsByProduct = mapOf(),
            isApparelOrFootwearByProductToken = mapOf(enrichmentProduct.token to false),
        ).values.single()
        // number of colors - NUMBER_OF_SWATCH_IMAGES_TO_DISPLAY = 4 - 5 = -1
        with(productOptionsDetails.optionsDetails.swatchDetails!!) {
            assertThat(formattedRemainingOptionCount).isNull()
            assertThat(this.swatchPreviewImages).isEqualTo(swatchPreviewImages)
        }
    }

    @Test
    fun `adapter populates size text for non footwear non apparel product with only size variation - localized`() {
        val enrichmentProduct = createEnrichmentProduct(
            product = product,
            optionCountByVariationType = mapOf(ProductVariationType.COLOR to 3),
            swatchPreviewImages = listOf(),
        )

        val retailer = retailerUserTesterFactory.create(language = Language.FRA)

        retailer.inSession {
            sessionDataProvider.setRetailerUser()
            val productOptionsDetails = optionsDetailsProducer.produces(
                products = listOf(enrichmentProduct),
                swatchesAndOptionsByProduct = mapOf(),
                isApparelOrFootwearByProductToken = mapOf(enrichmentProduct.token to false),
            ).values.single()
            assertThat(productOptionsDetails.optionsDetails.text).isEqualTo(
                stringTranslator.get(LocaleKey.FRENCH, "product_tile.option_details_colors", 3),
            )
        }
    }

    @Test
    fun `populates swatchesAndOption and totalSwatchCount if provided`() {
        val swatchPreviewImages = List(4) { Image(url = "http://example.com/$it") }
        val enrichmentProduct = createEnrichmentProduct(
            product = product,
            optionCountByVariationType = mapOf(ProductVariationType.COLOR to 4),
            swatchPreviewImages = swatchPreviewImages,
        )

        val productSwatchAndOptions = ProductSwatchAndOptions(
            defaultOptionToken = null,
            swatchAndOptions = swatchPreviewImages.mapIndexed { index, swatchImage ->
                SwatchAndOption(swatchImage = swatchImage, optionImage = swatchImage, optionToken = "po_$index")
            },
        )
        sessionDataProvider.setRetailerUser()
        val productOptionsDetails = optionsDetailsProducer.produces(
            products = listOf(enrichmentProduct),
            swatchesAndOptionsByProduct = mapOf(enrichmentProduct.token to productSwatchAndOptions),
            isApparelOrFootwearByProductToken = mapOf(enrichmentProduct.token to false),
        ).values.single()

        with(productOptionsDetails.optionsDetails.swatchDetails!!) {
            assertThat(this.formattedRemainingOptionCount).isNull()
            assertThat(this.swatchPreviewImages).isEqualTo(swatchPreviewImages)
            assertThat(this.swatchesAndOptions).containsExactlyElementsOf(productSwatchAndOptions.swatchAndOptions)
            assertThat(this.totalSwatchCount).isEqualTo(4)
        }
        assertThat(productOptionsDetails.defaultOptionToken).isNull()
    }

    @Test
    fun `show smart swatches if any contains the auto-assignment tag`() {
        val swatchPreviewImages = List(4) { index ->
            Image(
                url = "http://example.com/$index",
                tags = if (index % 2 == 0) {
                    listOf(AUTO_ASSIGNED_SWATCH_IMAGE_TAG)
                } else {
                    listOf()
                },
            )
        }
        val enrichmentProduct = createEnrichmentProduct(
            product = product,
            optionCountByVariationType = mapOf(ProductVariationType.COLOR to 4),
            swatchPreviewImages = swatchPreviewImages,
        )

        val productSwatchAndOptions = ProductSwatchAndOptions(
            defaultOptionToken = null,
            swatchAndOptions = swatchPreviewImages.mapIndexed { index, swatchImage ->
                SwatchAndOption(swatchImage = swatchImage, optionImage = swatchImage, optionToken = "po_$index")
            },
        )
        sessionDataProvider.setRetailerUser()
        val productOptionsDetails = optionsDetailsProducer.produces(
            products = listOf(enrichmentProduct),
            swatchesAndOptionsByProduct = mapOf(enrichmentProduct.token to productSwatchAndOptions),
            isApparelOrFootwearByProductToken = mapOf(enrichmentProduct.token to true),
        ).values.single()

        with(productOptionsDetails.optionsDetails.swatchDetails!!) {
            assertThat(formattedRemainingOptionCount).isNull()
            assertThat(this.swatchPreviewImages).isEqualTo(swatchPreviewImages)
        }
        assertThat(productOptionsDetails.optionsDetails.text).isNull()
    }

    @Test
    fun `populates defaultOptionToken when swatches are used and defaultOptionToken is provided`() {
        val swatchPreviewImages = List(4) { Image(url = "http://example.com/$it") }
        val enrichmentProduct = createEnrichmentProduct(
            product = product,
            optionCountByVariationType = mapOf(ProductVariationType.COLOR to 4),
            swatchPreviewImages = swatchPreviewImages,
        )

        val defaultOptionToken = "po_2".toToken<TokenType.PRODUCT_OPTION>()
        val productSwatchAndOptions = ProductSwatchAndOptions(
            defaultOptionToken = defaultOptionToken,
            swatchAndOptions = swatchPreviewImages.mapIndexed { index, swatchImage ->
                SwatchAndOption(swatchImage = swatchImage, optionImage = swatchImage, optionToken = "po_$index")
            },
        )
        sessionDataProvider.setRetailerUser()
        val productOptionsDetails = optionsDetailsProducer.produces(
            products = listOf(enrichmentProduct),
            swatchesAndOptionsByProduct = mapOf(enrichmentProduct.token to productSwatchAndOptions),
            isApparelOrFootwearByProductToken = mapOf(enrichmentProduct.token to false),
        ).values.single()

        assertThat(productOptionsDetails.defaultOptionToken).isEqualTo(defaultOptionToken)
        assertThat(productOptionsDetails.optionsDetails.swatchDetails).isNotNull()
    }

    @Test
    fun `passes through defaultOptionToken when numColors greater than 1 and no swatches but fallback token set`() {
        val enrichmentProduct = createEnrichmentProduct(
            product = product,
            optionCountByVariationType = mapOf(ProductVariationType.COLOR to 2),
            swatchPreviewImages = listOf(),
        )
        val fallbackDefaultToken = "po_rose_red".toToken<TokenType.PRODUCT_OPTION>()
        val productSwatchAndOptions = ProductSwatchAndOptions(
            defaultOptionToken = fallbackDefaultToken,
            swatchAndOptions = listOf(),
        )
        sessionDataProvider.setRetailerUser()
        val productOptionsDetails = optionsDetailsProducer.produces(
            products = listOf(enrichmentProduct),
            swatchesAndOptionsByProduct = mapOf(enrichmentProduct.token to productSwatchAndOptions),
            isApparelOrFootwearByProductToken = mapOf(enrichmentProduct.token to false),
        ).values.single()

        assertThat(productOptionsDetails.defaultOptionToken).isEqualTo(fallbackDefaultToken)
        assertThat(productOptionsDetails.optionsDetails.text).isEqualTo("2 colors")
        assertThat(productOptionsDetails.optionsDetails.swatchDetails).isNull()
    }

    @Test
    fun `product without variations returns null`() {
        val enrichmentProduct = createEnrichmentProduct(
            product = product,
            optionCountByVariationType = mapOf(),
            swatchPreviewImages = listOf(),
        )

        sessionDataProvider.setRetailerUser()
        val result = optionsDetailsProducer.produces(
            products = listOf(enrichmentProduct),
            swatchesAndOptionsByProduct = mapOf(),
            isApparelOrFootwearByProductToken = mapOf(enrichmentProduct.token to false),
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `logged out user can see swatch details`() {
        val swatchPreviewImages = (1..3).map { Image(url = "http://example.com/$it") }
        val enrichmentProduct = createEnrichmentProduct(
            product = product,
            optionCountByVariationType = mapOf(ProductVariationType.COLOR to 3),
            swatchPreviewImages = swatchPreviewImages,
        )

        sessionDataProvider.setLoggedOutUser()
        val productOptionsDetails = optionsDetailsProducer.produces(
            products = listOf(enrichmentProduct),
            swatchesAndOptionsByProduct = mapOf(),
            isApparelOrFootwearByProductToken = mapOf(enrichmentProduct.token to false),
        ).values.single()

        with(productOptionsDetails.optionsDetails.swatchDetails!!) {
            assertThat(this.swatchPreviewImages).hasSize(3)
            assertThat(formattedRemainingOptionCount).isNull()
        }
    }

    @Test
    fun `apparel product with only sizes returns null`() {
        val enrichmentProduct = createEnrichmentProduct(
            product = product,
            optionCountByVariationType = mapOf(ProductVariationType.SIZE to 3),
            swatchPreviewImages = listOf(),
        )

        sessionDataProvider.setRetailerUser()
        val result = optionsDetailsProducer.produces(
            products = listOf(enrichmentProduct),
            swatchesAndOptionsByProduct = mapOf(),
            isApparelOrFootwearByProductToken = mapOf(enrichmentProduct.token to true),
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `product with single swatch image and sizes falls through to size text`() {
        val enrichmentProduct = createEnrichmentProduct(
            product = product,
            optionCountByVariationType = mapOf(ProductVariationType.COLOR to 1, ProductVariationType.SIZE to 3),
            swatchPreviewImages = listOf(Image(url = "http://example.com/1")),
        )

        sessionDataProvider.setRetailerUser()
        val productOptionsDetails = optionsDetailsProducer.produces(
            products = listOf(enrichmentProduct),
            swatchesAndOptionsByProduct = mapOf(),
            isApparelOrFootwearByProductToken = mapOf(enrichmentProduct.token to false),
        ).values.single()

        assertThat(productOptionsDetails.optionsDetails.text).isEqualTo("3 sizes")
        assertThat(productOptionsDetails.optionsDetails.swatchDetails).isNull()
    }

    @Test
    fun `product with single color and no swatches returns null`() {
        val enrichmentProduct = createEnrichmentProduct(
            product = product,
            optionCountByVariationType = mapOf(ProductVariationType.COLOR to 1, ProductVariationType.CUSTOM to 2),
            swatchPreviewImages = listOf(),
        )

        sessionDataProvider.setRetailerUser()
        val result = optionsDetailsProducer.produces(
            products = listOf(enrichmentProduct),
            swatchesAndOptionsByProduct = mapOf(),
            isApparelOrFootwearByProductToken = mapOf(enrichmentProduct.token to false),
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `product with single size returns null`() {
        val enrichmentProduct = createEnrichmentProduct(
            product = product,
            optionCountByVariationType = mapOf(ProductVariationType.SIZE to 1),
            swatchPreviewImages = listOf(),
        )

        sessionDataProvider.setRetailerUser()
        val result = optionsDetailsProducer.produces(
            products = listOf(enrichmentProduct),
            swatchesAndOptionsByProduct = mapOf(),
            isApparelOrFootwearByProductToken = mapOf(enrichmentProduct.token to false),
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `swatch remaining count is localized`() {
        val swatchPreviewImages = (1..6).map { Image(url = "http://example.com/$it") }
        val enrichmentProduct = createEnrichmentProduct(
            product = product,
            optionCountByVariationType = mapOf(ProductVariationType.COLOR to 6),
            swatchPreviewImages = swatchPreviewImages,
        )

        val retailer = retailerUserTesterFactory.create(language = Language.FRA)

        retailer.inSession {
            sessionDataProvider.setRetailerUser()
            val productOptionsDetails = optionsDetailsProducer.produces(
                products = listOf(enrichmentProduct),
                swatchesAndOptionsByProduct = mapOf(),
                isApparelOrFootwearByProductToken = mapOf(enrichmentProduct.token to false),
            ).values.single()
            // 6 colors - NUMBER_OF_SWATCH_IMAGES_TO_DISPLAY (5) = 1 remaining
            assertThat(productOptionsDetails.optionsDetails.swatchDetails!!.formattedRemainingOptionCount).isEqualTo(
                stringTranslator.get(LocaleKey.FRENCH, "product_tile.option_details_swatches_remaining", 1),
            )
        }
    }

    @Test
    fun `product with sizes and non-size-non-color variation returns null`() {
        val enrichmentProduct = createEnrichmentProduct(
            product = product,
            optionCountByVariationType = mapOf(ProductVariationType.SIZE to 3, ProductVariationType.CUSTOM to 2),
            swatchPreviewImages = listOf(),
        )

        sessionDataProvider.setRetailerUser()
        val result = optionsDetailsProducer.produces(
            products = listOf(enrichmentProduct),
            swatchesAndOptionsByProduct = mapOf(),
            isApparelOrFootwearByProductToken = mapOf(enrichmentProduct.token to false),
        )

        assertThat(result).isEmpty()
    }

    private fun createEnrichmentProduct(
        product: ProductEvent,
        optionCountByVariationType: Map<ProductVariationType, Long>,
        swatchPreviewImages: List<Image>,
    ): EnrichmentProduct {
        return EnrichmentProduct(
            impressionId = "impression_id_for_${product.token}",
            token = product.token,
            brandToken = product.brandToken,
            productState = product.state,
            images = product.images,
            bestImage = product.bestImage,
            suggestedHeroImage = null,
            expectedShipDate = null,
            expectedShipWindowDays = null,
            hasPrepacksAvailable = false,
            taxonomyTypeToken = null,
            isNew = false,
            makerBestSeller = product.makerBestSeller,
            perStyleMinOrderQuantity = product.perStyleMinOrderQuantity,
            unitMultiplier = null,
            isPromoted = null,
            promotedBy = listOf(),
            brandReviewCount = null,
            optionCountByVariationType = optionCountByVariationType,
            swatchPreviewImages = swatchPreviewImages,
        )
    }
}
