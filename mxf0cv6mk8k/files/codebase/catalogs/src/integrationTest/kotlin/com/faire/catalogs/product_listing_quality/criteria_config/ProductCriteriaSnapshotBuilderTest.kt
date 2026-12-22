package com.faire.catalogs.product_listing_quality.criteria_config

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.product_listing_quality.service.criteria_config.ProductCriteriaSnapshotBuilder
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductBuilder
import com.faire.products.taxonomy.createTaxonomyAttribute
import com.faire.products.taxonomy.createTaxonomyAttributeValue
import com.faire.products.taxonomy.createTaxonomyTypeAttributeValue
import com.faire.proto.data.DetectIssuesForProductRequest
import com.faire.proto.data.Image
import com.faire.proto.data.ProductTaxonomyAttribute
import com.faire.proto.data.ProductTaxonomyAttributeValue
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.proto.data.TaxonomyAttributeType
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class ProductCriteriaSnapshotBuilderTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var snapshotBuilder: ProductCriteriaSnapshotBuilder

    private fun buildBrand(): BrandEvent = brandBuilderProvider.get().build()

    private fun productBuilder(): ProductBuilder = productBuilderProvider.get()

    @Test
    fun `generates correct description fields for non-blank description`() {
        // "Hello World" = 8 lowercase (e,l,l,o,o,r,l,d), 2 uppercase (H,W), 10 total case chars
        val product = productBuilder()
            .setDescription("Hello World")
            .setImages(listOf(Image(type = Image.Type.PRODUCT, url = "http://test.test/img.jpg")))
            .build(buildBrand())

        val snapshot = snapshotBuilder.generateSnapshot(product.token!!.toToken())

        assertThat(snapshot.descriptionPresent).isTrue()
        assertThat(snapshot.descriptionLength).isEqualTo(11)
        assertThat(snapshot.descriptionCaseRatio).isEqualTo(0.8)
    }

    @Test
    fun `generates correct description fields when description is absent`() {
        val product = productBuilder()
            .setDescription(null)
            .setImages(listOf(Image(type = Image.Type.PRODUCT, url = "http://test.test/img.jpg")))
            .build(buildBrand())

        val snapshot = snapshotBuilder.generateSnapshot(product.token!!.toToken())

        assertThat(snapshot.descriptionPresent).isFalse()
        assertThat(snapshot.descriptionLength).isEqualTo(0)
        assertThat(snapshot.descriptionCaseRatio).isEqualTo(0.0)
    }

    @Test
    fun `generates correct title fields`() {
        // "ALL CAPS" = 7 uppercase (A,L,L,C,A,P,S), 0 lowercase, ratio = 0.0
        val product = productBuilder()
            .setName("ALL CAPS")
            .setImages(listOf(Image(type = Image.Type.PRODUCT, url = "http://test.test/img.jpg")))
            .build(buildBrand())

        val snapshot = snapshotBuilder.generateSnapshot(product.token!!.toToken())

        assertThat(snapshot.titleLength).isEqualTo(8)
        assertThat(snapshot.titleCaseRatio).isEqualTo(0.0)
    }

    @Test
    fun `product image count reflects only product level images`() {
        val product = productBuilder()
            .setImages(
                listOf(
                    Image(type = Image.Type.PRODUCT, url = "http://test.test/img1.jpg", width = 100L, height = 100L),
                    Image(type = Image.Type.PRODUCT, url = "http://test.test/img2.jpg", width = 200L, height = 200L),
                    Image(type = Image.Type.PRODUCT, url = "http://test.test/img3.jpg", width = 300L, height = 300L),
                ),
            )
            .build(buildBrand())

        val snapshot = snapshotBuilder.generateSnapshot(product.token!!.toToken())

        assertThat(snapshot.productImageCount).isEqualTo(3)
        assertThat(snapshot.totalImageCount).isEqualTo(3)
    }

    @Test
    fun `total image count includes option images`() {
        val product = productBuilder()
            .setImages(
                listOf(
                    Image(type = Image.Type.PRODUCT, url = "http://test.test/img1.jpg", width = 200L, height = 200L),
                    Image(type = Image.Type.PRODUCT, url = "http://test.test/img2.jpg", width = 200L, height = 200L),
                ),
            )
            .addProductOptionVariant("Color", "Red") {
                images(listOf(Image(url = "http://test.test/option1.jpg", width = 100L, height = 100L)))
            }
            .build(buildBrand())

        val snapshot = snapshotBuilder.generateSnapshot(product.token!!.toToken())

        assertThat(snapshot.productImageCount).isEqualTo(2)
        assertThat(snapshot.totalImageCount).isEqualTo(3)
    }

    @Test
    fun `computes image resolutions with odd number of images`() {
        // 3 images total: resolutions [500, 200, 300], sorted [200, 300, 500]
        val product = productBuilder()
            .setImages(
                listOf(
                    Image(type = Image.Type.HERO, url = "http://test.test/hero.jpg", width = 500L, height = 500L),
                    Image(type = Image.Type.PRODUCT, url = "http://test.test/img1.jpg", width = 200L, height = 200L),
                    Image(type = Image.Type.PRODUCT, url = "http://test.test/img2.jpg", width = 300L, height = 300L),
                ),
            )
            .build(buildBrand())

        val snapshot = snapshotBuilder.generateSnapshot(product.token!!.toToken())

        assertThat(snapshot.minImageResolution).isEqualTo(200)
        assertThat(snapshot.medianImageResolution).isEqualTo(300)
        assertThat(snapshot.heroImageResolution).isEqualTo(500)
    }

    @Test
    fun `computes median resolution as average of middle pair when image count is even`() {
        // 2 images: resolutions [100, 200], median = (100 + 200) / 2 = 150
        val product = productBuilder()
            .setImages(
                listOf(
                    Image(type = Image.Type.PRODUCT, url = "http://test.test/img1.jpg", width = 100L, height = 100L),
                    Image(type = Image.Type.PRODUCT, url = "http://test.test/img2.jpg", width = 200L, height = 200L),
                ),
            )
            .build(buildBrand())

        val snapshot = snapshotBuilder.generateSnapshot(product.token!!.toToken())

        assertThat(snapshot.medianImageResolution).isEqualTo(150)
    }

    @Test
    fun `attribute count and tokens reflect product taxonomy attribute values`() {
        val brand = buildBrand()

        val taxonomyTypeToken = productBuilder()
            .setImages(listOf(Image(type = Image.Type.PRODUCT, url = "http://test.test/probe.jpg")))
            .build(brand)
            .taxonomyType!!.token!!.toToken<TokenType.TAXONOMY_TYPE>()

        val colorAttr = serviceEventFixture.createTaxonomyAttribute(
            "Color",
            type = TaxonomyAttributeType.SELECT_CONSTRAINED_STRING,
        )
        val colorValue = serviceEventFixture.createTaxonomyAttributeValue("Red", colorAttr.token)
        serviceEventFixture.createTaxonomyTypeAttributeValue(
            taxonomyTypeToken = taxonomyTypeToken,
            taxonomyAttributeToken = colorAttr.token,
            taxonomyAttributeValueToken = colorValue.token,
        )

        val scentAttr = serviceEventFixture.createTaxonomyAttribute(
            "Scent",
            type = TaxonomyAttributeType.SELECT_CONSTRAINED_STRING,
        )
        val scentValue = serviceEventFixture.createTaxonomyAttributeValue("Fruity", scentAttr.token)
        serviceEventFixture.createTaxonomyTypeAttributeValue(
            taxonomyTypeToken = taxonomyTypeToken,
            taxonomyAttributeToken = scentAttr.token,
            taxonomyAttributeValueToken = scentValue.token,
        )

        val product = productBuilder()
            .setImages(listOf(Image(type = Image.Type.PRODUCT, url = "http://test.test/img.jpg")))
            .setProductAttributeValues(
                listOf(
                    ProductTaxonomyAttributeValues(
                        attribute = ProductTaxonomyAttribute(
                            token = colorAttr.token.id,
                            slug = colorAttr.slug,
                        ),
                        values = listOf(
                            ProductTaxonomyAttributeValue(
                                token = colorValue.token.id,
                                value_ = colorValue.value,
                            ),
                        ),
                    ),
                    ProductTaxonomyAttributeValues(
                        attribute = ProductTaxonomyAttribute(
                            token = scentAttr.token.id,
                            slug = scentAttr.slug,
                        ),
                        values = listOf(
                            ProductTaxonomyAttributeValue(
                                token = scentValue.token.id,
                                value_ = scentValue.value,
                            ),
                        ),
                    ),
                ),
            )
            .build(brand)

        val snapshot = snapshotBuilder.generateSnapshot(product.token!!.toToken())

        assertThat(snapshot.attributeCount).isEqualTo(2)
        assertThat(snapshot.attributeTokens).containsExactlyInAnyOrder(
            colorAttr.token,
            scentAttr.token,
        )
    }

    @Test
    fun `taxonomy type token is populated from product taxonomy type`() {
        val product = productBuilder()
            .setImages(listOf(Image(type = Image.Type.PRODUCT, url = "http://test.test/img.jpg")))
            .build(buildBrand())

        val snapshot = snapshotBuilder.generateSnapshot(product.token!!.toToken())

        assertThat(snapshot.taxonomyTypeToken).isNotNull()
        assertThat(snapshot.taxonomyTypeToken!!.id).isEqualTo(product.taxonomyType!!.token!!)
    }

    @Test
    fun `ProductListingInfo - description present and length correct`() {
        // "Hello World" = 8 lowercase, 2 uppercase, 10 total cased chars
        val snapshot = snapshotBuilder.generateSnapshot(buildListingInfo(description = "Hello World"))
        assertThat(snapshot.descriptionPresent).isTrue()
        assertThat(snapshot.descriptionLength).isEqualTo(11)
        assertThat(snapshot.descriptionCaseRatio).isEqualTo(0.8)
    }

    @Test
    fun `ProductListingInfo - description absent when null`() {
        val snapshot = snapshotBuilder.generateSnapshot(buildListingInfo(description = null))
        assertThat(snapshot.descriptionPresent).isFalse()
        assertThat(snapshot.descriptionLength).isEqualTo(0)
        assertThat(snapshot.descriptionCaseRatio).isEqualTo(0.0)
    }

    @Test
    fun `ProductListingInfo - title length and case ratio`() {
        // "ALL CAPS" = 0 lowercase, 7 uppercase, ratio = 0.0
        val snapshot = snapshotBuilder.generateSnapshot(buildListingInfo(name = "ALL CAPS"))
        assertThat(snapshot.titleLength).isEqualTo(8)
        assertThat(snapshot.titleCaseRatio).isEqualTo(0.0)
    }

    @Test
    fun `ProductListingInfo - title defaults to empty string when null`() {
        val snapshot = snapshotBuilder.generateSnapshot(buildListingInfo(name = null))
        assertThat(snapshot.titleLength).isEqualTo(0)
    }

    @Test
    fun `ProductListingInfo - image counts equal images list size`() {
        val images = listOf(
            Image(width = 200L, height = 200L),
            Image(width = 300L, height = 300L),
            Image(width = 400L, height = 400L),
        )
        val snapshot = snapshotBuilder.generateSnapshot(buildListingInfo(images = images))
        assertThat(snapshot.productImageCount).isEqualTo(3)
        assertThat(snapshot.totalImageCount).isEqualTo(3)
    }

    @Test
    fun `ProductListingInfo - zero resolutions when no images`() {
        val snapshot = snapshotBuilder.generateSnapshot(buildListingInfo(images = listOf()))
        assertThat(snapshot.minImageResolution).isEqualTo(0)
        assertThat(snapshot.medianImageResolution).isEqualTo(0)
    }

    @Test
    fun `ProductListingInfo - resolution uses shortest side of each image`() {
        // img1: min(500,200)=200, img2: min(300,400)=300 → min=200
        val images = listOf(Image(width = 500L, height = 200L), Image(width = 300L, height = 400L))
        val snapshot = snapshotBuilder.generateSnapshot(buildListingInfo(images = images))
        assertThat(snapshot.minImageResolution).isEqualTo(200)
    }

    @Test
    fun `ProductListingInfo - median resolution with odd image count`() {
        // resolutions [500, 200, 300] → sorted [200, 300, 500] → median = 300
        val images = listOf(
            Image(width = 500L, height = 500L),
            Image(width = 200L, height = 200L),
            Image(width = 300L, height = 300L),
        )
        val snapshot = snapshotBuilder.generateSnapshot(buildListingInfo(images = images))
        assertThat(snapshot.medianImageResolution).isEqualTo(300)
    }

    @Test
    fun `ProductListingInfo - median resolution with even image count averages middle pair`() {
        // resolutions [100, 200] → median = (100 + 200) / 2 = 150
        val images = listOf(Image(width = 100L, height = 100L), Image(width = 200L, height = 200L))
        val snapshot = snapshotBuilder.generateSnapshot(buildListingInfo(images = images))
        assertThat(snapshot.medianImageResolution).isEqualTo(150)
    }

    @Test
    fun `ProductListingInfo - hero image resolution uses shortest side`() {
        val snapshot = snapshotBuilder.generateSnapshot(
            buildListingInfo(heroImage = listOf(Image(width = 1600L, height = 2000L))),
        )
        assertThat(snapshot.heroImageResolution).isEqualTo(1600)
    }

    @Test
    fun `ProductListingInfo - hero image resolution is 0 when heroImage is empty`() {
        val snapshot = snapshotBuilder.generateSnapshot(buildListingInfo(heroImage = listOf()))
        assertThat(snapshot.heroImageResolution).isEqualTo(0)
    }

    @Test
    fun `ProductListingInfo - attribute tokens extracted and count is correct`() {
        val attrValues = listOf(
            ProductTaxonomyAttributeValues(attribute = ProductTaxonomyAttribute(token = "ta_cvbwp5ebjk")),
            ProductTaxonomyAttributeValues(attribute = ProductTaxonomyAttribute(token = "ta_gd93rcf3fc")),
        )
        val snapshot = snapshotBuilder.generateSnapshot(buildListingInfo(attributeValues = attrValues))
        assertThat(snapshot.attributeCount).isEqualTo(2)
        assertThat(snapshot.attributeTokens).containsExactlyInAnyOrder(
            "ta_cvbwp5ebjk".toToken<TokenType.TAXONOMY_ATTRIBUTE>(),
            "ta_gd93rcf3fc".toToken<TokenType.TAXONOMY_ATTRIBUTE>(),
        )
    }

    @Test
    fun `ProductListingInfo - duplicate attribute tokens are deduped`() {
        val attrValues = listOf(
            ProductTaxonomyAttributeValues(attribute = ProductTaxonomyAttribute(token = "ta_cvbwp5ebjk")),
            ProductTaxonomyAttributeValues(attribute = ProductTaxonomyAttribute(token = "ta_cvbwp5ebjk")),
        )
        val snapshot = snapshotBuilder.generateSnapshot(buildListingInfo(attributeValues = attrValues))
        assertThat(snapshot.attributeCount).isEqualTo(1)
    }

    @Test
    fun `ProductListingInfo - attribute values with null attribute are skipped`() {
        val attrValues = listOf(
            ProductTaxonomyAttributeValues(attribute = ProductTaxonomyAttribute(token = "ta_cvbwp5ebjk")),
            ProductTaxonomyAttributeValues(attribute = null),
        )
        val snapshot = snapshotBuilder.generateSnapshot(buildListingInfo(attributeValues = attrValues))
        assertThat(snapshot.attributeCount).isEqualTo(1)
    }

    @Test
    fun `ProductListingInfo - taxonomy type token passed through`() {
        val taxonomyToken = "tt_4net6j99de".toToken<TokenType.TAXONOMY_TYPE>()
        val snapshot = snapshotBuilder.generateSnapshot(buildListingInfo(taxonomyTypeToken = taxonomyToken))
        assertThat(snapshot.taxonomyTypeToken).isEqualTo(taxonomyToken)
    }

    private fun buildListingInfo(
        name: String? = "Test Product",
        description: String? = "Test description",
        images: List<Image> = listOf(Image(width = 500L, height = 500L)),
        heroImage: List<Image> = listOf(Image(width = 1600L, height = 1600L)),
        taxonomyTypeToken: Token<TokenType.TAXONOMY_TYPE>? = "tt_4net6j99de".toToken(),
        attributeValues: List<ProductTaxonomyAttributeValues> = listOf(),
    ): DetectIssuesForProductRequest.ProductListingInfo = DetectIssuesForProductRequest.ProductListingInfo(
        name = name,
        description = description,
        images = images,
        heroImage = heroImage,
        taxonomyTypeToken = taxonomyTypeToken?.toString(),
        attributeValues = attributeValues,
    )
}
