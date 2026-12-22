package com.faire.catalogs.product_listing_quality.real_time_recommendation.images

import com.faire.brand.createBrand
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.product_listing_quality.entities.DbCatalogProductListingQualityRecommendationTable
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.image_crop.FakeInternalImageCropServiceApi
import com.faire.images.createImage
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.product.ProductBuilder
import com.faire.product_listing_quality.ProductListingQualityRecommendationState.APPLIED
import com.faire.proto.data.Image
import com.faire.proto.data.Image.Type.HERO
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.Type.HERO_IMAGE_AUTO_CROP
import com.faire.retailers.internal_service.InternalGenerateAutoCropImageResponse
import com.faire.settings.CoreProductListingQualitySettings.ENABLE_PRODUCT_BULK_UPLOAD_IMAGE_AUTO_CROP
import com.faire.settings.SettingsMutator
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val BAD_CROPPING_IMAGE = Image(
    token = "bad_cropping_image",
    width = 1000,
    height = 750,
    type = HERO,
    url = "https://example.com/bad_cropping_image.jpg",
    tags = listOf("cloudinary_crop_pad"),
)

private val GOOD_CROPPING_IMAGE = Image(
    token = "good_cropping_image",
    width = 1000,
    height = 1000,
    type = HERO,
    url = "https://example.com/good_cropping_image.jpg",
    tags = listOf("cloudinary_crop_pad"),
)

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
@MiskTest(startService = true)
internal class CatalogsAutoCropRecommendationJobHandlerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var internalImageCropServiceApi: FakeInternalImageCropServiceApi

    @Inject
    private lateinit var jobHandler: AutoCropRecommendationJobHandler

    private lateinit var brand: BrandEvent
    private lateinit var brandToken: Token<BRAND>
    private lateinit var brandUser: BrandUserTester

    @BeforeEach
    fun setup() {
        brand = serviceEventFixture.createBrand()
        brandToken = brand.token
        brandUser = brandUserTesterFactory.signUp(brand)
    }

    @Test
    fun `generates auto crop for PUBLISHED products with BAD crop hero image`() {
        // When - creating a (PUBLISHED) product
        val productToken = productBuilderProvider.get()
            .setImages(listOf(BAD_CROPPING_IMAGE))
            .build(brand)
            .token!!.toToken<PRODUCT>()

        val croppedImage = Image(
            url = "https://example.com/cropped.jpg",
            height = 800,
            width = 800,
            token = Token.generate<TokenType.IMAGE>().id,
        )
        serviceEventFixture.createImage(
            croppedImage,
        )
        internalImageCropServiceApi.generateAutoCropResponse = InternalGenerateAutoCropImageResponse(
            croppedImage = croppedImage,
        )

        // When - handling the job
        jobHandler.handle(AutoCropRecommendationJob(productToken))

        // Then - recommendation was created
        val recommendedImageToken = getHeroImageRecommendedImageToken(productToken)
        assertThat(recommendedImageToken?.id).isEqualTo(croppedImage.token)
    }

    @Test
    fun `does not generate auto crop for published products with GOOD crop hero image`() {
        // When - creating a (PUBLISHED) product
        val productToken = productBuilderProvider.get()
            .setImages(listOf(GOOD_CROPPING_IMAGE))
            .build(brand)
            .token!!.toToken<PRODUCT>()

        // When - handling the job
        jobHandler.handle(AutoCropRecommendationJob(productToken))

        // Then - recommendation was NOT created
        assertThat(getHeroImageRecommendedImageToken(productToken)).isNull()
    }

    @Test
    fun `does not generate auto crop if the setting is false`() {
        // Given
        settingsMutator.writeSingleValue(
            setting = ENABLE_PRODUCT_BULK_UPLOAD_IMAGE_AUTO_CROP,
            value = false,
        )

        // When - creating a (PUBLISHED) product
        val productToken = productBuilderProvider.get()
            .setImages(listOf(BAD_CROPPING_IMAGE))
            .build(brand)
            .token!!.toToken<PRODUCT>()

        // When - handling the job
        jobHandler.handle(AutoCropRecommendationJob(productToken))

        // Then - recommendation was NOT created
        assertThat(getHeroImageRecommendedImageToken(productToken)).isNull()
    }

    private fun getHeroImageRecommendedImageToken(productToken: Token<PRODUCT>): Token<IMAGE>? {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnProjectedCriteria(DbCatalogProductListingQualityRecommendationTable) { recommendations ->
                val heroImages = join(recommendations.heroImageRecommendations)
                addEq(recommendations.productToken, productToken)
                addEq(recommendations.recommendationType, HERO_IMAGE_AUTO_CROP)
                addEq(recommendations.state, APPLIED)
                project(heroImages.recommendedImageToken)
            }.uniqueResult()
        }
    }
}
