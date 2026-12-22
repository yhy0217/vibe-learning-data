package com.faire.shop_integration.faire.brand.sync.content_sync

import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.toToken
import com.faire.core.env.EnvModule
import com.faire.core.gson.adapters.CommonGsonAdaptersModule
import com.faire.core.inject.EmptySeedDataTransformerSetBinderModule
import com.faire.core.jobqueue.TestJobPublisherModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.ActionScopedHttpServletRequestModule
import com.faire.core.session.ActionScopedRequestInformationModule
import com.faire.core.time.TestClockModule
import com.faire.images.ImageHasherModule
import com.faire.images.ImagesCdnHostProvider
import com.faire.images.TestCoreImageCdnHostProviderModule
import com.faire.persistence.FakeTransactor
import com.faire.persistence.Transactor
import com.faire.retailers.internal_service.InternalImage
import com.faire.retailers.internal_service.InternalProduct
import com.faire.retailers.internal_service.InternalProductOption
import com.faire.shop_integration.faire.brand.sync.content_sync.ShopifyToFaireImageMatcher.ImageMatchContext.Product
import com.faire.shop_integration.faire.brand.sync.content_sync.ShopifyToFaireImageMatcher.ImageMatchContext.ProductOption
import com.faire.tracer.NoopTracerModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import okhttp3.HttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest
@TagProductArea(ProductArea.BRAND_SHOPIFY_CONTENT_SYNC)
internal class ShopifyToFaireImageMatcherTest {
    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(BrandPosProductContentSyncModule)
            install(TestClockModule())
            install(EmptySeedDataTransformerSetBinderModule)
            install(TestJobPublisherModule())
            install(NoopTracerModule)
            install(ActionScopedRequestInformationModule)
            install(ActionScopedHttpServletRequestModule)
            install(CommonGsonAdaptersModule)
            install(EnvModule())
            install(TestCoreImageCdnHostProviderModule)
            install(ImageHasherModule)
            bind<Transactor>().toInstance(FakeTransactor)
        }
    }

    @Inject
    private lateinit var shopifyToFaireImageMatcherFactory: ShopifyToFaireImageMatcher.Factory

    @Inject
    private lateinit var imagesCdnHostProvider: ImagesCdnHostProvider

    private val cdnHost: HttpUrl by lazy {
        imagesCdnHostProvider.cdnHost
    }

    @Test
    fun `finds match by original URL for product-level image`() {
        val imageToken: Token<IMAGE> = Token.generate()
        val posImageExternalUrl = "https://shopify.example.com/image1.jpg"

        val product = createInternalProduct(
            productImages = listOf(
                createInternalImage(
                    token = imageToken.id,
                    originalUrl = posImageExternalUrl,
                    url = "${cdnHost}abcd1234.jpg",
                ),
            ),
        )

        val matcher = shopifyToFaireImageMatcherFactory.create(product)

        val posImage = ShopifyToFaireImageMatcher.PosImageData(
            externalUrl = posImageExternalUrl,
            imageHash = "xyz", // Hash which does not match the image
        )

        val matchedImage = matcher.findMatchForImage(
            posImageData = posImage,
            context = Product,
        )
        assertThat(matchedImage).isEqualTo(
            InternalImage(
                token = imageToken.id,
                originalUrl = posImageExternalUrl,
                url = "${cdnHost}abcd1234.jpg",
                sequence = 1,
            ),
        )
    }

    @Test
    fun `finds match by CDN image hash for product-level image`() {
        val imageToken: Token<IMAGE> = Token.generate()
        val imageHash = "abcd1234"

        val product = createInternalProduct(
            productImages = listOf(
                createInternalImage(
                    token = imageToken.id,
                    originalUrl = "https://shopify.example.com/image1.jpg",
                    url = "$cdnHost$imageHash.jpg",
                ),
            ),
        )

        val matcher = shopifyToFaireImageMatcherFactory.create(product)

        val posImage = ShopifyToFaireImageMatcher.PosImageData(
            externalUrl = "https://random-url.com/image.jpg", // Does not match original URL
            imageHash = imageHash,
        )
        val matchedImage = matcher.findMatchForImage(
            posImageData = posImage,
            context = Product,
        )
        assertThat(matchedImage).isEqualTo(
            InternalImage(
                token = imageToken.id,
                originalUrl = "https://shopify.example.com/image1.jpg",
                url = "$cdnHost$imageHash.jpg",
                sequence = 1,
            ),
        )
    }

    @Test
    fun `matching by URL is prioritized over matching by hash`() {
        val imageToken1: Token<IMAGE> = Token.generate()
        val imageToken2: Token<IMAGE> = Token.generate()
        val imageHash2 = "abcd1234"
        val posImageExternalUrl = "https://shopify.example.com/image1.jpg"

        val product = createInternalProduct(
            productImages = listOf(
                createInternalImage(
                    token = imageToken1.id,
                    originalUrl = posImageExternalUrl,
                    url = "${cdnHost}image1.jpg",
                ),
                createInternalImage(
                    token = imageToken2.id,
                    originalUrl = "https://shopify.example.com/image2.jpg",
                    url = "$cdnHost$imageHash2.jpg",
                ),
            ),
        )
        val matcher = shopifyToFaireImageMatcherFactory.create(product)

        // Use the URL from the first image and the hash from the second image
        val posImage = ShopifyToFaireImageMatcher.PosImageData(
            externalUrl = posImageExternalUrl,
            imageHash = imageHash2,
        )

        // Confirm that image was matched to the image which matched by URL
        val matchedImage = matcher.findMatchForImage(
            posImageData = posImage,
            context = Product,
        )
        assertThat(matchedImage).isEqualTo(
            InternalImage(
                token = imageToken1.id,
                originalUrl = posImageExternalUrl,
                url = "${cdnHost}image1.jpg",
                sequence = 1,
            ),
        )
    }

    @Test
    fun `returns null when no match is found`() {
        val imageToken: Token<IMAGE> = Token.generate()

        val product = createInternalProduct(
            productImages = listOf(
                createInternalImage(
                    token = imageToken.id,
                    originalUrl = "https://shopify.example.com/other-image.jpg",
                    url = "$cdnHost/other1234.jpg",
                ),
            ),
        )

        val matcher = shopifyToFaireImageMatcherFactory.create(product)
        val posImage = ShopifyToFaireImageMatcher.PosImageData(
            externalUrl = "https://shopify.example.com/no-match-image.jpg",
            imageHash = "no-match-hash",
        )
        assertThat(matcher.findMatchForImage(posImage, Product)).isNull()
    }

    @Test
    fun `can create and use a matcher for a product with no images`() {
        val product = createInternalProduct(
            productImages = listOf(),
            optionImages = listOf(),
        )

        val matcher = shopifyToFaireImageMatcherFactory.create(product)
        val posImage = ShopifyToFaireImageMatcher.PosImageData(
            externalUrl = "https://shopify.example.com/no-image.jpg",
            imageHash = "abcd1234",
        )

        assertThat(matcher.findMatchForImage(posImage, Product)).isNull()
    }

    @Test
    fun `product-level context only matches product-level images`() {
        val productImageToken: Token<IMAGE> = Token.generate()
        val optionImageToken: Token<IMAGE> = Token.generate()
        val sharedImageUrl = "https://shopify.example.com/shared-image.jpg"

        val product = createInternalProduct(
            productImages = listOf(
                createInternalImage(
                    token = productImageToken.id,
                    originalUrl = sharedImageUrl,
                    url = "${cdnHost}product1234.jpg",
                ),
            ),
            optionImages = listOf(
                createInternalImage(
                    token = optionImageToken.id,
                    originalUrl = sharedImageUrl,
                    url = "${cdnHost}option1234.jpg",
                ),
            ),
        )

        val matcher = shopifyToFaireImageMatcherFactory.create(product)
        val posImage = ShopifyToFaireImageMatcher.PosImageData(
            externalUrl = sharedImageUrl,
            imageHash = "xyz",
        )

        // When using PRODUCT_LEVEL context, should only match product-level image
        val matchedImage = matcher.findMatchForImage(posImage, Product)
        assertThat(matchedImage).isEqualTo(
            InternalImage(
                token = productImageToken.id,
                originalUrl = sharedImageUrl,
                url = "${cdnHost}product1234.jpg",
                sequence = 1,
            ),
        )
    }

    @Test
    fun `option-level context only matches within specific option`() {
        val option1ImageToken: Token<IMAGE> = Token.generate()
        val option2ImageToken: Token<IMAGE> = Token.generate()
        val sharedImageUrl = "https://shopify.example.com/shared-option-image.jpg"

        val product = createInternalProductWithMultipleOptions(
            option1Images = listOf(
                createInternalImage(
                    token = option1ImageToken.id,
                    originalUrl = sharedImageUrl,
                    url = "${cdnHost}option1_1234.jpg",
                ),
            ),
            option2Images = listOf(
                createInternalImage(
                    token = option2ImageToken.id,
                    originalUrl = sharedImageUrl,
                    url = "${cdnHost}option2_1234.jpg",
                ),
            ),
        )

        val matcher = shopifyToFaireImageMatcherFactory.create(product)
        val posImage = ShopifyToFaireImageMatcher.PosImageData(
            externalUrl = sharedImageUrl,
            imageHash = "xyz",
        )

        // When using OPTION_LEVEL context with option1 token, should only match option1 image
        val matchedImageOption1 = matcher.findMatchForImage(
            posImageData = posImage,
            context = ProductOption("po_test123".toToken()),
        )
        assertThat(matchedImageOption1).isEqualTo(
            InternalImage(
                token = option1ImageToken.id,
                originalUrl = sharedImageUrl,
                url = "${cdnHost}option1_1234.jpg",
                sequence = 1,
            ),
        )

        // When using OPTION_LEVEL context with option2 token, should only match option2 image
        val matchedImageOption2 = matcher.findMatchForImage(
            posImageData = posImage,
            context = ProductOption("po_test456".toToken()),
        )
        assertThat(matchedImageOption2).isEqualTo(
            InternalImage(
                token = option2ImageToken.id,
                originalUrl = sharedImageUrl,
                url = "${cdnHost}option2_1234.jpg",
                sequence = 1,
            ),
        )
    }

    @Test
    fun `option-level context matches by hash within specific option`() {
        val option1ImageToken: Token<IMAGE> = Token.generate()
        val option2ImageToken: Token<IMAGE> = Token.generate()
        val sharedImageHash = "shared1234"

        val product = createInternalProductWithMultipleOptions(
            option1Images = listOf(
                createInternalImage(
                    token = option1ImageToken.id,
                    originalUrl = "https://shopify.example.com/option1-image.jpg",
                    url = "$cdnHost$sharedImageHash.jpg",
                ),
            ),
            option2Images = listOf(
                createInternalImage(
                    token = option2ImageToken.id,
                    originalUrl = "https://shopify.example.com/option2-image.jpg",
                    url = "$cdnHost$sharedImageHash.jpg",
                ),
            ),
        )

        val matcher = shopifyToFaireImageMatcherFactory.create(product)
        val posImage = ShopifyToFaireImageMatcher.PosImageData(
            externalUrl = "https://unmatched.example.com/image.jpg",
            imageHash = sharedImageHash,
        )

        // When using OPTION_LEVEL context with option1 token, should match option1 image by hash
        val matchedImageOption1 = matcher.findMatchForImage(
            posImageData = posImage,
            context = ProductOption("po_test123".toToken()),
        )
        assertThat(matchedImageOption1).isEqualTo(
            InternalImage(
                token = option1ImageToken.id,
                originalUrl = "https://shopify.example.com/option1-image.jpg",
                url = "$cdnHost$sharedImageHash.jpg",
                sequence = 1,
            ),
        )
    }

    @Test
    fun `product-level context does not match option-level images`() {
        val optionImageToken: Token<IMAGE> = Token.generate()
        val imageUrl = "https://shopify.example.com/option-only-image.jpg"

        val product = createInternalProduct(
            productImages = listOf(), // No product-level images
            optionImages = listOf(
                createInternalImage(
                    token = optionImageToken.id,
                    originalUrl = imageUrl,
                    url = "${cdnHost}option1234.jpg",
                ),
            ),
        )

        val matcher = shopifyToFaireImageMatcherFactory.create(product)
        val posImage = ShopifyToFaireImageMatcher.PosImageData(
            externalUrl = imageUrl,
            imageHash = "xyz",
        )

        // When using PRODUCT_LEVEL context, should not find the option-level image
        val matchedImage = matcher.findMatchForImage(posImage, Product)
        assertThat(matchedImage).isNull()
    }

    @Test
    fun `option-level context returns null when option token not found`() {
        val optionImageToken: Token<IMAGE> = Token.generate()
        val imageUrl = "https://shopify.example.com/option-image.jpg"

        val product = createInternalProduct(
            optionImages = listOf(
                createInternalImage(
                    token = optionImageToken.id,
                    originalUrl = imageUrl,
                    url = "${cdnHost}option1234.jpg",
                ),
            ),
        )

        val matcher = shopifyToFaireImageMatcherFactory.create(product)
        val posImage = ShopifyToFaireImageMatcher.PosImageData(
            externalUrl = imageUrl,
            imageHash = "xyz",
        )

        // When using OPTION_LEVEL context with non-existent option token, should return null
        val matchedImage = matcher.findMatchForImage(
            posImageData = posImage,
            context = ProductOption("po_nonexistent".toToken()),
        )
        assertThat(matchedImage).isNull()
    }

    private fun createInternalProduct(
        productImages: List<InternalImage> = listOf(),
        optionImages: List<InternalImage> = listOf(),
    ): InternalProduct {
        val options = if (optionImages.isNotEmpty()) {
            listOf(
                InternalProductOption(
                    token = "po_test123",
                    name = "Test Option",
                    sku = "TEST-SKU-001",
                    internalImages = optionImages,
                ),
            )
        } else {
            listOf()
        }

        return InternalProduct(
            token = "p_test123",
            name = "Test Product",
            internalImages = productImages,
            options = options,
        )
    }

    private fun createInternalProductWithMultipleOptions(
        option1Images: List<InternalImage> = listOf(),
        option2Images: List<InternalImage> = listOf(),
    ): InternalProduct {
        val options = mutableListOf<InternalProductOption>()

        if (option1Images.isNotEmpty()) {
            options.add(
                InternalProductOption(
                    token = "po_test123",
                    name = "Test Option 1",
                    sku = "TEST-SKU-001",
                    internalImages = option1Images,
                ),
            )
        }

        if (option2Images.isNotEmpty()) {
            options.add(
                InternalProductOption(
                    token = "po_test456",
                    name = "Test Option 2",
                    sku = "TEST-SKU-002",
                    internalImages = option2Images,
                ),
            )
        }

        return InternalProduct(
            token = "p_test123",
            name = "Test Product",
            internalImages = listOf(),
            options = options,
        )
    }

    private fun createInternalImage(
        token: String,
        originalUrl: String?,
        url: String?,
    ): InternalImage {
        return InternalImage(
            token = token,
            originalUrl = originalUrl,
            url = url,
            sequence = 1,
        )
    }
}
