package com.faire.carts.actions

import com.faire.brands.BrandEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.DbImage
import com.faire.carts.retailers.RetailerUserTester
import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.images.to1x1Image
import com.faire.persistence.Transactor
import com.faire.product_listing_quality.FastlyImageParams
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionType
import com.faire.product_listing_quality.TestProductExperimentation
import com.faire.product_listing_quality.decision.ListingQualityProductContentDecisionsDynamoBackedDataProvider
import com.faire.product_listing_quality.decision.ProductContentDecision
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion
import com.faire.product_listing_quality.suggestion.ProductContentSuggestionDynamoSeeder
import com.faire.proto.data.Image
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.HeroImageRecommendation.ModelVersion
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.TitleRecommendation
import com.faire.settings.CoreProductListingQualitySettings.LISTING_QUALITY_PRODUCT_CONTENT_SUGGESTIONS_DYNAMODB_READ_260430
import com.faire.settings.CoreProductListingQualitySettings.PRODUCT_IMAGE_DECISION_CACHE_ENABLED
import com.faire.settings.SettingsMutator
import com.faire.vendor.amazon.dynamodb.FakeFaireDynamoDBClient
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val PRODUCT_NAME = "Original Name"
private const val SUGGESTED_TITLE = "Suggested Title"

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class CartProductExperimentationTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var productExperimentation: TestProductExperimentation

    @Inject
    private lateinit var productContentSuggestionDynamoSeeder: ProductContentSuggestionDynamoSeeder

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var productContentDecisions: ListingQualityProductContentDecisionsDynamoBackedDataProvider

    @Inject
    private lateinit var faireDynamoDBClient: FakeFaireDynamoDBClient

    private lateinit var retailerUserTester: RetailerUserTester
    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        faireDynamoDBClient.createTableForProvider(productContentDecisions)
        brand = testSetupHelper.createBrand()
        retailerUserTester = retailerUserTesterFactory.create()
        // Title suggestions are sourced from DynamoDB; reads are gated by this toggle.
        settingsMutator.writeSingleValue(LISTING_QUALITY_PRODUCT_CONTENT_SUGGESTIONS_DYNAMODB_READ_260430, true)
        settingsMutator.writeSingleValue(PRODUCT_IMAGE_DECISION_CACHE_ENABLED, false)
    }

    // Image experimentation scenarios

    @Test
    fun `image is swapped when HIS bandit experiment is enabled`() {
        productExperimentation.setupExperimentation(
            enableHisModelVersions = listOf(ModelVersion.HIS_BANDIT_V3),
        )
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(
            productToken = product.token,
            skipOptionImage = true,
        )
        val chosenImage = seedBanditOverrideImage(product)

        retailerUserTester.addToCart(product, productOption, 30L)

        val image = retailerUserTester.getCart(retailerUserTester.cartToken, listOf(brand.token))
            .brandCarts.single()
            .cartItems.values.single()
            .image
        assertThat(image?.token).isEqualTo(chosenImage.token)
    }

    @Test
    fun `image does not change when HIS bandit experiment is enabled but nothing is suggested`() {
        productExperimentation.setupExperimentation(
            enableHisModelVersions = listOf(ModelVersion.HIS_BANDIT_V3),
        )
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(productToken = product.token)
        val unusedOverrideImage = Image(
            token = Token.generate<IMAGE>().id,
            url = "https://cdn.faire.com/products/images/bandit",
        )
        testSetupHelper.updateProduct(product.token) {
            it.copy(images = listOf(it.bestImage!!, unusedOverrideImage))
        }

        retailerUserTester.addToCart(product, productOption, 30L)

        with(retailerUserTester.getCart(retailerUserTester.cartToken, listOf(brand.token)).brandCarts.single()) {
            assertThat(cartItems.values.single().image).isEqualTo(productOption.bestImage?.to1x1Image())
        }
    }

    @Test
    fun `image does not change when HIS bandit experiment is disabled`() {
        productExperimentation.setupExperimentation(
            controlHisModelVersions = listOf(ModelVersion.HIS_BANDIT_V3),
        )
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(productToken = product.token)
        seedBanditOverrideImage(product)

        retailerUserTester.addToCart(product, productOption, 30L)

        with(retailerUserTester.getCart(retailerUserTester.cartToken, listOf(brand.token)).brandCarts.single()) {
            assertThat(cartItems.values.single().image).isEqualTo(productOption.bestImage?.to1x1Image())
        }
    }

    @Test
    fun `image does not change when experimentation is not enabled`() {
        // Arrange
        // Map HIS_V5_FINE in control (setting false) so the negative case exercises disabled treatment for the same model as the suggestion.
        productExperimentation.setupExperimentation(
            controlHisModelVersions = listOf(ModelVersion.HIS_V5_FINE),
        )
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(productToken = product.token)
        createSwapSuggestion(product = product, modelVersion = ModelVersion.HIS_V5_FINE)

        // Act
        retailerUserTester.addToCart(product, productOption, 30L)

        // Assert
        with(retailerUserTester.getCart(retailerUserTester.cartToken, listOf(brand.token)).brandCarts.single()) {
            val cartItem = cartItems.values.single()
            assertThat(cartItem.image).isEqualTo(productOption.bestImage?.to1x1Image())
        }
    }

    @Test
    fun `image is swapped when HIS experiment is enabled`() {
        // Arrange
        val hisModelVersion = ModelVersion.HIS_V5_FINE
        productExperimentation.setupExperimentation(
            enableHisModelVersions = listOf(hisModelVersion),
        )
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(
            productToken = product.token,
            skipOptionImage = true,
        )
        val suggestedImage = createSwapSuggestion(product = product, modelVersion = hisModelVersion)

        // Act
        retailerUserTester.addToCart(product, productOption, 30L)

        // Assert
        with(retailerUserTester.getCart(retailerUserTester.cartToken, listOf(brand.token)).brandCarts.single()) {
            val image = cartItems.values.single().image!!
            assertThat(image.token).isEqualTo(suggestedImage.token)
        }
    }

    @Test
    fun `image has fastly crop applied when Focus experiment is enabled`() {
        // Arrange
        val focusModelVersion = ModelVersion.FOCUS_V2
        productExperimentation.setupExperimentation(
            enableFocusModelVersions = listOf(focusModelVersion),
        )
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val fastlyTag = FastlyImageParams(
            preCrop = "776,776,x0,y0,safe",
            canvas = "1:1",
            bgColor = "FFFFFF",
        ).withModelVersion(focusModelVersion)
            .toTag(FastlyImageParams.Type.XP_FASTLY_1X1)
        val heroImage = Image(
            Token.generate<IMAGE>().id,
            width = 1024,
            height = 768,
            tags = listOf(fastlyTag),
            type = Image.Type.PRODUCT,
            sequence = 1,
            url = "http://test.test/test1",
        )
        testSetupHelper.updateProduct(token = product.token) { it.copy(bestImage = heroImage) }
        val productOption = testSetupHelper.createProductOption(
            productToken = product.token,
            skipOptionImage = true,
        )
        testSetupHelper.createHeroImageSuggestion(
            productToken = product.token,
            currentImageToken = product.bestImage!!.token!!.toToken(),
            suggestedImage = heroImage,
            modelVersion = focusModelVersion,
            brandToken = product.brandToken,
            eventType = ListingQualityHeroImageSuggestionType.CROP,
        )

        // Act
        retailerUserTester.addToCart(product, productOption, 30L)

        // Assert
        with(retailerUserTester.getCart(retailerUserTester.cartToken, listOf(brand.token)).brandCarts.single()) {
            val image = cartItems.values.single().image!!
            assertThat(image.token).isEqualTo(heroImage.token)
            assertThat(image.optimizedUrl)
                .contains("bg-color=FFFFFF")
                .contains("precrop=776,776,x0,y0,safe")
                .contains("canvas=1:1")
        }
    }

    @Test
    fun `images are correctly swapped and cropped with multiple experiments`() {
        // Arrange
        val hisModelVersion1 = ModelVersion.HIS_V5_FINE
        val hisModelVersion2 = ModelVersion.HIS_V5_BAD
        val focusModelVersion1 = ModelVersion.FOCUS_V2_ZOOM_OUT
        val focusModelVersion2 = ModelVersion.FOCUS_V2
        productExperimentation.setupExperimentation(
            enableHisModelVersions = listOf(hisModelVersion1, hisModelVersion2),
            enableFocusModelVersions = listOf(focusModelVersion1, focusModelVersion2),
        )
        val product1 = testSetupHelper.publishProduct(brandToken = brand.token)
        val product2 = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption1 = testSetupHelper.createProductOption(
            productToken = product1.token,
            skipOptionImage = true,
        )
        val productOption2 = testSetupHelper.createProductOption(
            productToken = product2.token,
            skipOptionImage = true,
        )
        val suggestedImage1 = createSwapAndCropSuggestion(
            product = product1,
            hisModelVersion = hisModelVersion1,
            focusModelVersion = focusModelVersion1,
            preCrop = "120,120,10p,10p",
        )
        val suggestedImage2 = createSwapAndCropSuggestion(
            product = product2,
            hisModelVersion = hisModelVersion2,
            focusModelVersion = focusModelVersion2,
            preCrop = "150,150,10p,10p",
        )

        // Act
        retailerUserTester.addToCart(product1, productOption1, 30L)
        retailerUserTester.addToCart(product2, productOption2, 10L)

        // Assert
        with(retailerUserTester.getCart(retailerUserTester.cartToken, listOf(brand.token)).brandCarts.single()) {
            val items = cartItems.values
            val productOption1CartItem = items.single { it.productOptionToken == productOption1.token.id }
            assertThat(productOption1CartItem.image?.token).isEqualTo(suggestedImage1.token)
            assertThat(productOption1CartItem.image?.optimizedUrl)
                .contains("bg-color=FFFFFF")
                .contains("canvas=1:1")
                .contains("precrop=120,120,10p,10p")
            val productOption2CartItem = items.single { it.productOptionToken == productOption2.token.id }
            assertThat(productOption2CartItem.image?.token).isEqualTo(suggestedImage2.token)
            assertThat(productOption2CartItem.image?.optimizedUrl)
                .contains("bg-color=FFFFFF")
                .contains("canvas=1:1")
                .contains("precrop=150,150,10p,10p")
        }
    }

    // Cart-specific: hero image swap applies only when the product has a single option

    @Test
    fun `image is not swapped when product has multiple product options`() {
        // Arrange
        val hisModelVersion = ModelVersion.HIS_V5_FINE
        productExperimentation.setupExperimentation(
            enableHisModelVersions = listOf(hisModelVersion),
        )
        val product1 = testSetupHelper.publishProduct(brandToken = brand.token)
        val product2 = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption1 = testSetupHelper.createProductOption(productToken = product1.token)
        val productOption2 = testSetupHelper.createProductOption(productToken = product1.token)
        val productOption3 = testSetupHelper.createProductOption(productToken = product2.token)
        createSwapSuggestion(product = product1, modelVersion = hisModelVersion)

        // Act
        retailerUserTester.addToCart(product1, productOption1, 30L)
        retailerUserTester.addToCart(product1, productOption2, 10L)
        retailerUserTester.addToCart(product2, productOption3, 10L)

        // Assert
        with(retailerUserTester.getCart(retailerUserTester.cartToken, listOf(brand.token)).brandCarts.single()) {
            val items = cartItems.values
            assertThat(items.single { it.productOptionToken == productOption1.token.id }.image)
                .isEqualTo(productOption1.bestImage?.to1x1Image())
            assertThat(items.single { it.productOptionToken == productOption2.token.id }.image)
                .isEqualTo(productOption2.bestImage?.to1x1Image())
            assertThat(items.single { it.productOptionToken == productOption3.token.id }.image)
                .isEqualTo(productOption3.bestImage?.to1x1Image())
        }
    }

    @Test
    fun `bandit image is not swapped when product has multiple product options`() {
        // Arrange
        productExperimentation.setupExperimentation(
            enableHisModelVersions = listOf(ModelVersion.HIS_BANDIT_V3),
        )
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption1 = testSetupHelper.createProductOption(productToken = product.token)
        val productOption2 = testSetupHelper.createProductOption(productToken = product.token)
        seedBanditOverrideImage(product)

        // Act
        retailerUserTester.addToCart(product, productOption1, 30L)
        retailerUserTester.addToCart(product, productOption2, 10L)

        // Assert
        with(retailerUserTester.getCart(retailerUserTester.cartToken, listOf(brand.token)).brandCarts.single()) {
            val items = cartItems.values
            assertThat(items.single { it.productOptionToken == productOption1.token.id }.image)
                .isEqualTo(productOption1.bestImage?.to1x1Image())
            assertThat(items.single { it.productOptionToken == productOption2.token.id }.image)
                .isEqualTo(productOption2.bestImage?.to1x1Image())
        }
    }

    @Test
    fun `bandit image is swapped only for single-option product in mixed cart`() {
        // Arrange
        productExperimentation.setupExperimentation(
            enableHisModelVersions = listOf(ModelVersion.HIS_BANDIT_V3),
        )
        val multiOptionProduct = testSetupHelper.publishProduct(brandToken = brand.token)
        val singleOptionProduct = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption1 = testSetupHelper.createProductOption(productToken = multiOptionProduct.token)
        val productOption2 = testSetupHelper.createProductOption(productToken = multiOptionProduct.token)
        val productOption3 = testSetupHelper.createProductOption(
            productToken = singleOptionProduct.token,
            skipOptionImage = true,
        )
        seedBanditOverrideImage(multiOptionProduct)
        val chosenImage = seedBanditOverrideImage(singleOptionProduct)

        // Act
        retailerUserTester.addToCart(multiOptionProduct, productOption1, 30L)
        retailerUserTester.addToCart(multiOptionProduct, productOption2, 10L)
        retailerUserTester.addToCart(singleOptionProduct, productOption3, 10L)

        // Assert
        with(retailerUserTester.getCart(retailerUserTester.cartToken, listOf(brand.token)).brandCarts.single()) {
            val items = cartItems.values
            assertThat(items.single { it.productOptionToken == productOption1.token.id }.image)
                .isEqualTo(productOption1.bestImage?.to1x1Image())
            assertThat(items.single { it.productOptionToken == productOption2.token.id }.image)
                .isEqualTo(productOption2.bestImage?.to1x1Image())
            assertThat(items.single { it.productOptionToken == productOption3.token.id }.image?.token)
                .isEqualTo(chosenImage.token)
        }
    }

    @Test
    fun `image is swapped only for single-option product in mixed cart`() {
        // Arrange
        val hisModelVersion = ModelVersion.HIS_V5_FINE
        productExperimentation.setupExperimentation(
            enableHisModelVersions = listOf(hisModelVersion),
        )
        val product1 = testSetupHelper.publishProduct(brandToken = brand.token)
        val product2 = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption1 = testSetupHelper.createProductOption(productToken = product1.token)
        val productOption2 = testSetupHelper.createProductOption(productToken = product1.token)
        val productOption3 = testSetupHelper.createProductOption(
            productToken = product2.token,
            skipOptionImage = true,
        )
        val suggestedImage = createSwapSuggestion(product = product2, modelVersion = hisModelVersion)

        // Act
        retailerUserTester.addToCart(product1, productOption1, 30L)
        retailerUserTester.addToCart(product1, productOption2, 10L)
        retailerUserTester.addToCart(product2, productOption3, 10L)

        // Assert
        with(retailerUserTester.getCart(retailerUserTester.cartToken, listOf(brand.token)).brandCarts.single()) {
            val items = cartItems.values
            assertThat(items.single { it.productOptionToken == productOption1.token.id }.image)
                .isEqualTo(productOption1.bestImage?.to1x1Image())
            assertThat(items.single { it.productOptionToken == productOption2.token.id }.image)
                .isEqualTo(productOption2.bestImage?.to1x1Image())
            assertThat(items.single { it.productOptionToken == productOption3.token.id }.image?.token)
                .isEqualTo(suggestedImage.token)
        }
    }

    // Title experiment scenarios

    @Test
    fun `title is replaced only when title experiment is enabled`() {
        val titleModelVersion = TitleRecommendation.ModelVersion.V3
        val product = testSetupHelper.publishProduct(brandToken = brand.token, name = PRODUCT_NAME)
        val productOption = testSetupHelper.createProductOption(productToken = product.token)
        seedDynamoTitleSuggestion(
            productToken = product.token,
            modelVersion = titleModelVersion,
            title = SUGGESTED_TITLE,
        )

        // Control bucket: title is NOT replaced
        productExperimentation.setupExperimentation(
            controlTitleModelVersions = listOf(titleModelVersion),
        )
        retailerUserTester.addToCart(product, productOption, 30L)
        val controlCartItem = retailerUserTester.getCart(retailerUserTester.cartToken, listOf(brand.token))
            .brandCarts.single().cartItems.values.single()
        assertThat(controlCartItem.name).isEqualTo(PRODUCT_NAME)

        // Treatment bucket: title IS replaced
        productExperimentation.setupExperimentation(
            enableTitleModelVersions = listOf(titleModelVersion),
        )
        val treatmentCartItem = retailerUserTester.getCart(retailerUserTester.cartToken, listOf(brand.token))
            .brandCarts.single().cartItems.values.single()
        assertThat(treatmentCartItem.name).isEqualTo(SUGGESTED_TITLE)
    }

    private fun seedBanditOverrideImage(product: ProductEvent): Image {
        val chosenImage = Image(
            token = Token.generate<IMAGE>().id,
            url = "https://cdn.faire.com/products/images/bandit",
        )
        testSetupHelper.updateProduct(product.token) {
            it.copy(images = listOf(it.bestImage!!, chosenImage))
        }
        productContentDecisions.putItem(
            product.token,
            ProductContentDecision(
                productToken = product.token,
                heroImageBandit = ProductContentDecision.HeroImageBandit(
                    modelVersion = ModelVersion.HIS_BANDIT_V3,
                    arms = listOf(
                        ProductContentDecision.HeroImageBandit.Arm(
                            imageToken = chosenImage.token!!.toToken(),
                            weight = 1.0,
                        ),
                    ),
                ),
            ),
        )
        return chosenImage
    }

    private fun seedDynamoTitleSuggestion(
        productToken: Token<PRODUCT>,
        modelVersion: TitleRecommendation.ModelVersion,
        title: String,
    ) {
        productContentSuggestionDynamoSeeder.seed(
            ProductContentSuggestion(
                productToken = productToken,
                title = ProductContentSuggestion.TitleSuggestion(
                    byModelVersion = mapOf(modelVersion to title),
                ),
            ),
        )
    }

    private fun createSwapSuggestion(
        product: ProductEvent,
        modelVersion: ModelVersion,
    ): Image {
        val suggestedImage = Image(
            Token.generate<IMAGE>().id,
            width = 1024,
            height = 768,
            tags = listOf("big", "warm"),
            type = Image.Type.PRODUCT,
            sequence = 1,
            url = "http://test.test/test1",
        )
        transactor.callPrimary { session ->
            DbImage.Factory.maybeCreate(session = session, image = suggestedImage)
        }
        testSetupHelper.createHeroImageSuggestion(
            productToken = product.token,
            currentImageToken = product.bestImage!!.token!!.toToken(),
            suggestedImage = suggestedImage,
            modelVersion = modelVersion,
            brandToken = product.brandToken,
            eventType = ListingQualityHeroImageSuggestionType.SWAP,
        )
        return suggestedImage
    }

    private fun createSwapAndCropSuggestion(
        product: ProductEvent,
        hisModelVersion: ModelVersion,
        focusModelVersion: ModelVersion,
        preCrop: String,
    ): Image {
        val fastlyTag = FastlyImageParams(preCrop, "1:1", "FFFFFF")
            .withModelVersion(focusModelVersion)
            .toTag(FastlyImageParams.Type.XP_FASTLY_1X1)

        val suggestedImage = Image(
            Token.generate<IMAGE>().id,
            width = 1024,
            height = 768,
            tags = listOf(fastlyTag),
            type = Image.Type.PRODUCT,
            sequence = 1,
            url = "http://test.test/test1",
        )

        transactor.callPrimary { session ->
            DbImage.Factory.maybeCreate(session = session, image = suggestedImage)
        }
        testSetupHelper.createHeroImageSuggestion(
            productToken = product.token,
            currentImageToken = product.bestImage!!.token!!.toToken(),
            suggestedImage = suggestedImage,
            modelVersion = hisModelVersion,
            brandToken = product.brandToken,
            eventType = ListingQualityHeroImageSuggestionType.SWAP,
        )
        testSetupHelper.createHeroImageSuggestion(
            productToken = product.token,
            currentImageToken = product.bestImage!!.token!!.toToken(),
            suggestedImage = suggestedImage,
            modelVersion = focusModelVersion,
            brandToken = product.brandToken,
            eventType = ListingQualityHeroImageSuggestionType.CROP,
        )

        return suggestedImage
    }
}
