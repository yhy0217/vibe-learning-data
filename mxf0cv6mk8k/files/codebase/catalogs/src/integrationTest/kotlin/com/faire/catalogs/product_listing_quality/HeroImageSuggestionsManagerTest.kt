package com.faire.catalogs.product_listing_quality

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.images.CatalogsImageFactory
import com.faire.catalogs.persistence.product_listing_quality.queries.ListingQualityHeroImageSuggestionQueries
import com.faire.catalogs.persistence.queries.ImageQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.product_listing_quality.service.HeroImageSuggestionsManager
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.images.ImageUpdater
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product_listing_quality.FastlyImageParams
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionState
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionType
import com.faire.product_listing_quality.ProductListingQualitySuggestedHeroImageTag
import com.faire.product_listing_quality.TestProductExperimentation
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.product_listing_quality.BrandFeatureExclusionType
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.HeroImageRecommendation.ModelVersion
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class HeroImageSuggestionsManagerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var catalogsImageFactory: CatalogsImageFactory

    @Inject
    private lateinit var imageUpdater: ImageUpdater

    @Inject
    private lateinit var heroImageSuggestionsManager: HeroImageSuggestionsManager

    @Inject
    private lateinit var productExperimentation: TestProductExperimentation

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    private lateinit var brand: BrandEvent
    private lateinit var product: Product
    private lateinit var productToken: Token<PRODUCT>
    private lateinit var heroImage: Image
    private lateinit var productImage1: Image
    private lateinit var productImage2: Image
    private lateinit var adminUser: AdminUserTester
    private lateinit var brandUser: BrandUserTester

    @BeforeEach
    fun setup() {
        brand = brandBuilderProvider.get().build()
        product = productBuilderProvider.get().build(brand)
        productToken = product.token!!.toToken()
        adminUser = adminUserTesterFactory.create()
        brandUser = brandUserTesterFactory.signUp(
            brand,
        )

        val imagesToCreate = listOf(
            Image(
                width = 1024,
                height = 768,
                tags = listOf(
                    "hero",
                ),
                type = Image.Type.HERO,
                sequence = 1,
                url = "http://test.test/hero.jpg",
            ),
            Image(
                width = 1024,
                height = 768,
                tags = listOf(
                    "product",
                ),
                type = Image.Type.PRODUCT,
                sequence = 1,
                url = "http://test.test/product1.jpg",
            ),
            Image(
                width = 1024,
                height = 768,
                tags = listOf(
                    "product",
                ),
                type = Image.Type.PRODUCT,
                sequence = 2,
                url = "http://test.test/product2.jpg",
            ),
        )

        val images = catalogsImageFactory.createImages(
            images = imagesToCreate,
            ownerUserToken = brandUser.getOwnerToken(),
        )

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(
                session,
                productToken,
            )
            imageUpdater.updateInSession(
                session,
                dbProduct,
                images,
                brandUser.getOwnerToken(),
            )
        }

        heroImage = images.first()
        productImage1 = images[1]
        productImage2 = images[2]
    }

    @Test
    fun `createFastlySuggestion should create suggestion and add fastly tags to PRODUCT image`() {
        // Given
        val productToken = product.token!!.toToken<PRODUCT>()
        val productImageToken = productImage1.token!!.toToken<IMAGE>()
        val fastlyParams = mapOf(
            FastlyImageParams.Type.XP_FASTLY_1X1 to FastlyImageParams(
                preCrop = "776,776,x0,y0",
                canvas = "100.0p,100.0p,offset-x0.0p,offset-y0.0p",
                bgColor = "FFFFFF",
            ).withModelVersion(
                ModelVersion.FOCUS_V2,
            ),
        )

        // When
        val result = heroImageSuggestionsManager.createFastlySuggestion(
            productToken = productToken,
            heroImageToken = productImageToken,
            modelVersion = ModelVersion.FOCUS_V2,
            params = fastlyParams,
            shouldAutoApplySuggestion = false,
        )

        // Then
        assertThat(result).isInstanceOf(HeroImageSuggestionsManager.CreationResult.SUCCESS::class.java)
        val successResult = result as HeroImageSuggestionsManager.CreationResult.SUCCESS
        assertThat(successResult.replacedImage).isNull()

        // Verify suggestion was created in database
        transactor.callPrimaryReadOnly { session ->
            val suggestions = ListingQualityHeroImageSuggestionQueries.findByProductToken(session, productToken)
            assertThat(suggestions).hasSize(1)

            val suggestion = suggestions.first()
            assertThat(suggestion.productToken).isEqualTo(productToken)
            assertThat(suggestion.currentImageToken).isEqualTo(productImageToken)
            assertThat(suggestion.suggestedImageToken).isEqualTo(productImageToken)
            assertThat(suggestion.modelVersion).isEqualTo(ModelVersion.FOCUS_V2)
            assertThat(suggestion.type).isEqualTo(ListingQualityHeroImageSuggestionType.CROP)
            assertThat(suggestion.state).isEqualTo(ListingQualityHeroImageSuggestionState.ACTIVE)
        }

        // Verify image tags contain xp_fastly_1x1 tag
        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(
                session,
                productToken,
            )
            val image = dbProduct.images.first { it.token == productImageToken }
            assertThat(image.tags).anyMatch { it.startsWith("xp_fastly_1x1") }
        }
    }
    @Test
    fun `createFastlySuggestion should create suggestion and add fastly tags to HERO image`() {
        // Given
        val productToken = product.token!!.toToken<PRODUCT>()
        val heroImageToken = heroImage.token!!.toToken<IMAGE>()
        val fastlyParams = mapOf(
            FastlyImageParams.Type.XP_FASTLY_1X1 to FastlyImageParams(
                preCrop = "776,776,x0,y0",
                canvas = "100.0p,100.0p,offset-x0.0p,offset-y0.0p",
                bgColor = "FFFFFF",
            ).withModelVersion(
                ModelVersion.FOCUS_V2,
            ),
        )

        // When
        val result = heroImageSuggestionsManager.createFastlySuggestion(
            productToken = productToken,
            heroImageToken = heroImageToken,
            modelVersion = ModelVersion.FOCUS_V2,
            params = fastlyParams,
            shouldAutoApplySuggestion = false,
        )

        // Then
        assertThat(result).isInstanceOf(HeroImageSuggestionsManager.CreationResult.SUCCESS::class.java)
        val successResult = result as HeroImageSuggestionsManager.CreationResult.SUCCESS
        assertThat(successResult.replacedImage).isNull()

        // Verify suggestion was created in database
        transactor.callPrimaryReadOnly { session ->
            val suggestions = ListingQualityHeroImageSuggestionQueries.findByProductToken(session, productToken)
            assertThat(suggestions).hasSize(1)

            val suggestion = suggestions.first()
            assertThat(suggestion.productToken).isEqualTo(productToken)
            assertThat(suggestion.currentImageToken).isEqualTo(heroImageToken)
            assertThat(suggestion.suggestedImageToken).isEqualTo(heroImageToken)
            assertThat(suggestion.modelVersion).isEqualTo(ModelVersion.FOCUS_V2)
            assertThat(suggestion.type).isEqualTo(ListingQualityHeroImageSuggestionType.CROP)
            assertThat(suggestion.state).isEqualTo(ListingQualityHeroImageSuggestionState.ACTIVE)
        }

        // Verify image tags contain xp_fastly_1x1 tag
        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(
                session,
                productToken,
            )
            val image = dbProduct.images.first { it.token == heroImageToken }
            assertThat(image.tags).anyMatch { it.startsWith("xp_fastly_1x1") }
        }
    }

    @Test
    fun `creating a new CROP suggestion marks the existing active CROP suggestion as STALE`() {
        val heroImageToken = heroImage.token!!.toToken<IMAGE>()
        val fastlyParams = mapOf(
            FastlyImageParams.Type.XP_FASTLY_1X1 to FastlyImageParams(
                preCrop = "776,776,x0,y0",
                canvas = "100.0p,100.0p,offset-x0.0p,offset-y0.0p",
                bgColor = "FFFFFF",
            ).withModelVersion(ModelVersion.V1),
        )

        heroImageSuggestionsManager.createFastlySuggestion(
            productToken = productToken,
            heroImageToken = heroImageToken,
            modelVersion = ModelVersion.V1,
            params = fastlyParams,
            shouldAutoApplySuggestion = false,
        )
        heroImageSuggestionsManager.createFastlySuggestion(
            productToken = productToken,
            heroImageToken = heroImageToken,
            modelVersion = ModelVersion.V2,
            params = fastlyParams,
            shouldAutoApplySuggestion = false,
        )

        transactor.callPrimaryReadOnly { session ->
            val suggestions = ListingQualityHeroImageSuggestionQueries.findByProductToken(session, productToken)
            assertThat(suggestions).hasSize(2)
            assertThat(suggestions.first { it.modelVersion == ModelVersion.V1 }.state)
                .isEqualTo(ListingQualityHeroImageSuggestionState.STALE)
            assertThat(suggestions.first { it.modelVersion == ModelVersion.V2 }.state)
                .isEqualTo(ListingQualityHeroImageSuggestionState.ACTIVE)
        }
    }

    @Test
    fun `create skips the SWAP suggestion when the brand is excluded from hero image swaps`() {
        serviceEventFixture.createListingQualityBrandFeatureExclusion(
            brandToken = brand.token,
            featureType = BrandFeatureExclusionType.HERO_IMAGE_SWAP,
        )

        val result = heroImageSuggestionsManager.create(
            productToken = productToken,
            currentHeroImageToken = heroImage.token!!.toToken(),
            suggestedImageToken = productImage1.token!!.toToken(),
            modelVersion = ModelVersion.HIS_V5_BAD,
            shouldAutoApplySuggestion = false,
        )

        assertThat(result).isInstanceOf(HeroImageSuggestionsManager.CreationResult.SKIP::class.java)
        transactor.callPrimaryReadOnly { session ->
            assertThat(ListingQualityHeroImageSuggestionQueries.findByProductToken(session, productToken)).isEmpty()
        }
    }

    @Test
    fun `create makes the SWAP suggestion when the brand is only excluded from another feature`() {
        serviceEventFixture.createListingQualityBrandFeatureExclusion(
            brandToken = brand.token,
            featureType = BrandFeatureExclusionType.FOCUS_AUTO_CROP,
        )

        val result = heroImageSuggestionsManager.create(
            productToken = productToken,
            currentHeroImageToken = heroImage.token!!.toToken(),
            suggestedImageToken = productImage1.token!!.toToken(),
            modelVersion = ModelVersion.HIS_V5_BAD,
            shouldAutoApplySuggestion = false,
        )

        assertThat(result).isInstanceOf(HeroImageSuggestionsManager.CreationResult.SUCCESS::class.java)
        transactor.callPrimaryReadOnly { session ->
            assertThat(ListingQualityHeroImageSuggestionQueries.findByProductToken(session, productToken)).hasSize(1)
        }
    }

    @Test
    fun `createFastlySuggestion skips the CROP suggestion when the brand is excluded from FOCUS auto crops`() {
        val heroImageToken = heroImage.token!!.toToken<IMAGE>()
        serviceEventFixture.createListingQualityBrandFeatureExclusion(
            brandToken = brand.token,
            featureType = BrandFeatureExclusionType.FOCUS_AUTO_CROP,
        )

        val result = heroImageSuggestionsManager.createFastlySuggestion(
            productToken = productToken,
            heroImageToken = heroImageToken,
            modelVersion = ModelVersion.FOCUS_V2,
            params = APPLIED_FASTLY_PARAMS,
            shouldAutoApplySuggestion = true,
        )

        assertThat(result).isInstanceOf(HeroImageSuggestionsManager.CreationResult.SKIP::class.java)
        transactor.callPrimaryReadOnly { session ->
            assertThat(ListingQualityHeroImageSuggestionQueries.findByProductToken(session, productToken)).isEmpty()
        }
        assertImageHasNoFastlyTags(heroImageToken)
    }

    @Test
    fun `createFastlySuggestion does not reapply a CROP suggestion reverted by a FOCUS auto crop exclusion`() {
        val heroImageToken = heroImage.token!!.toToken<IMAGE>()
        heroImageSuggestionsManager.createFastlySuggestion(
            productToken = productToken,
            heroImageToken = heroImageToken,
            modelVersion = ModelVersion.FOCUS_V2,
            params = APPLIED_FASTLY_PARAMS,
            shouldAutoApplySuggestion = true,
        )
        serviceEventFixture.createListingQualityBrandFeatureExclusion(
            brandToken = brand.token,
            featureType = BrandFeatureExclusionType.FOCUS_AUTO_CROP,
        )
        heroImageSuggestionsManager.revertAllCropSuggestionsForProduct(productToken)

        val result = heroImageSuggestionsManager.createFastlySuggestion(
            productToken = productToken,
            heroImageToken = heroImageToken,
            modelVersion = ModelVersion.FOCUS_V2,
            params = APPLIED_FASTLY_PARAMS,
            shouldAutoApplySuggestion = true,
        )

        assertThat(result).isInstanceOf(HeroImageSuggestionsManager.CreationResult.SKIP::class.java)
        transactor.callPrimaryReadOnly { session ->
            val suggestion = ListingQualityHeroImageSuggestionQueries.findByProductToken(session, productToken).single()
            assertThat(suggestion.state).isEqualTo(ListingQualityHeroImageSuggestionState.REVERTED)
        }
        assertImageHasNoFastlyTags(heroImageToken)
    }

    @Test
    fun `createFastlySuggestion makes the CROP suggestion when the brand is only excluded from another feature`() {
        serviceEventFixture.createListingQualityBrandFeatureExclusion(
            brandToken = brand.token,
            featureType = BrandFeatureExclusionType.HERO_IMAGE_SWAP,
        )

        val result = heroImageSuggestionsManager.createFastlySuggestion(
            productToken = productToken,
            heroImageToken = heroImage.token!!.toToken(),
            modelVersion = ModelVersion.FOCUS_V2,
            params = APPLIED_FASTLY_PARAMS,
            shouldAutoApplySuggestion = true,
        )

        assertThat(result).isInstanceOf(HeroImageSuggestionsManager.CreationResult.SUCCESS::class.java)
        transactor.callPrimaryReadOnly { session ->
            assertThat(ListingQualityHeroImageSuggestionQueries.findByProductToken(session, productToken)).hasSize(1)
        }
    }

    @Test
    fun `creating a new SWAP suggestion marks the existing active SWAP suggestion as STALE`() {
        val heroImageToken = heroImage.token!!.toToken<IMAGE>()

        heroImageSuggestionsManager.create(
            productToken = productToken,
            currentHeroImageToken = heroImageToken,
            suggestedImageToken = productImage1.token!!.toToken(),
            modelVersion = ModelVersion.V1,
            shouldAutoApplySuggestion = false,
        )
        heroImageSuggestionsManager.create(
            productToken = productToken,
            currentHeroImageToken = heroImageToken,
            suggestedImageToken = productImage2.token!!.toToken(),
            modelVersion = ModelVersion.V2,
            shouldAutoApplySuggestion = false,
        )

        transactor.callPrimaryReadOnly { session ->
            val suggestions = ListingQualityHeroImageSuggestionQueries.findByProductToken(session, productToken)
            assertThat(suggestions).hasSize(2)
            assertThat(suggestions.first { it.modelVersion == ModelVersion.V1 }.state)
                .isEqualTo(ListingQualityHeroImageSuggestionState.STALE)
            assertThat(suggestions.first { it.modelVersion == ModelVersion.V2 }.state)
                .isEqualTo(ListingQualityHeroImageSuggestionState.ACTIVE)
            assertThat(suggestions).allSatisfy { suggestion ->
                assertThat(suggestion.brandToken).isEqualTo(brand.token)
            }
        }
    }

    @Test
    fun `active CROP and SWAP suggestions with different model versions can coexist`() {
        val heroImageToken = heroImage.token!!.toToken<IMAGE>()
        val fastlyParams = mapOf(
            FastlyImageParams.Type.XP_FASTLY_1X1 to FastlyImageParams(
                preCrop = "776,776,x0,y0",
                canvas = "100.0p,100.0p,offset-x0.0p,offset-y0.0p",
                bgColor = "FFFFFF",
            ).withModelVersion(ModelVersion.FOCUS_V2_ZOOM_OUT),
        )

        heroImageSuggestionsManager.createFastlySuggestion(
            productToken = productToken,
            heroImageToken = heroImageToken,
            modelVersion = ModelVersion.FOCUS_V2_ZOOM_OUT,
            params = fastlyParams,
            shouldAutoApplySuggestion = false,
        )
        heroImageSuggestionsManager.create(
            productToken = productToken,
            currentHeroImageToken = heroImageToken,
            suggestedImageToken = productImage1.token!!.toToken(),
            modelVersion = ModelVersion.HIS_V5_BAD,
            shouldAutoApplySuggestion = false,
        )

        transactor.callPrimaryReadOnly { session ->
            val suggestions = ListingQualityHeroImageSuggestionQueries.findByProductToken(session, productToken)
            assertThat(suggestions).hasSize(2)
            assertThat(suggestions.first { it.type == ListingQualityHeroImageSuggestionType.CROP }.state)
                .isEqualTo(ListingQualityHeroImageSuggestionState.ACTIVE)
            assertThat(suggestions.first { it.type == ListingQualityHeroImageSuggestionType.SWAP }.state)
                .isEqualTo(ListingQualityHeroImageSuggestionState.ACTIVE)
        }
    }

    @Test
    fun `create returns ABORT when trying to create a suggestion with the same model as an active suggestion of a different type`() {
        val heroImageToken = heroImage.token!!.toToken<IMAGE>()
        val fastlyParams = mapOf(
            FastlyImageParams.Type.XP_FASTLY_1X1 to FastlyImageParams(
                preCrop = "776,776,x0,y0",
                canvas = "100.0p,100.0p,offset-x0.0p,offset-y0.0p",
                bgColor = "FFFFFF",
            ).withModelVersion(ModelVersion.V1),
        )

        heroImageSuggestionsManager.createFastlySuggestion(
            productToken = productToken,
            heroImageToken = heroImageToken,
            modelVersion = ModelVersion.V1,
            params = fastlyParams,
            shouldAutoApplySuggestion = false,
        )
        val result = heroImageSuggestionsManager.create(
            productToken = productToken,
            currentHeroImageToken = heroImageToken,
            suggestedImageToken = productImage1.token!!.toToken(),
            modelVersion = ModelVersion.V1,
            shouldAutoApplySuggestion = false,
        )

        assertThat(result).isInstanceOf(HeroImageSuggestionsManager.CreationResult.ABORT::class.java)

        // V1 CROP suggestion must remain active and untouched
        transactor.callPrimaryReadOnly { session ->
            val suggestions = ListingQualityHeroImageSuggestionQueries.findByProductToken(session, productToken)
            assertThat(suggestions).hasSize(1)
            assertThat(suggestions.single().modelVersion).isEqualTo(ModelVersion.V1)
            assertThat(suggestions.single().state).isEqualTo(ListingQualityHeroImageSuggestionState.ACTIVE)
            assertThat(suggestions.single().type).isEqualTo(ListingQualityHeroImageSuggestionType.CROP)
        }
    }

    @Test
    fun `create returns ABORT when active SWAP suggestion with experimented model version would be overwritten`() {
        val heroImageToken = heroImage.token!!.toToken<IMAGE>()

        heroImageSuggestionsManager.create(
            productToken = productToken,
            currentHeroImageToken = heroImageToken,
            suggestedImageToken = productImage1.token!!.toToken(),
            modelVersion = ModelVersion.V3,
            shouldAutoApplySuggestion = false,
        )

        productExperimentation.setupExperimentation(enableHisModelVersions = listOf(ModelVersion.V3))

        val result = heroImageSuggestionsManager.create(
            productToken = productToken,
            currentHeroImageToken = heroImageToken,
            suggestedImageToken = productImage2.token!!.toToken(),
            modelVersion = ModelVersion.V5,
            shouldAutoApplySuggestion = false,
        )

        assertThat(result).isInstanceOf(HeroImageSuggestionsManager.CreationResult.ABORT::class.java)

        // V3 suggestion must remain active and untouched
        transactor.callPrimaryReadOnly { session ->
            val suggestions = ListingQualityHeroImageSuggestionQueries.findByProductToken(session, productToken)
            assertThat(suggestions).hasSize(1)
            assertThat(suggestions.single().modelVersion).isEqualTo(ModelVersion.V3)
            assertThat(suggestions.single().state).isEqualTo(ListingQualityHeroImageSuggestionState.ACTIVE)
        }
    }

    @Test
    fun `createFastlySuggestion returns ABORT when active CROP suggestion with experimented model version would be overwritten`() {
        val heroImageToken = heroImage.token!!.toToken<IMAGE>()
        val fastlyParams = mapOf(
            FastlyImageParams.Type.XP_FASTLY_1X1 to FastlyImageParams(
                preCrop = "776,776,x0,y0",
                canvas = "100.0p,100.0p,offset-x0.0p,offset-y0.0p",
                bgColor = "FFFFFF",
            ).withModelVersion(ModelVersion.FOCUS_V2),
        )

        heroImageSuggestionsManager.createFastlySuggestion(
            productToken = productToken,
            heroImageToken = heroImageToken,
            modelVersion = ModelVersion.FOCUS_V2,
            params = fastlyParams,
            shouldAutoApplySuggestion = false,
        )

        productExperimentation.setupExperimentation(enableFocusModelVersions = listOf(ModelVersion.FOCUS_V2))

        val result = heroImageSuggestionsManager.createFastlySuggestion(
            productToken = productToken,
            heroImageToken = heroImageToken,
            modelVersion = ModelVersion.FOCUS_V2_ZOOM_OUT,
            params = fastlyParams,
            shouldAutoApplySuggestion = false,
        )

        assertThat(result).isInstanceOf(HeroImageSuggestionsManager.CreationResult.ABORT::class.java)

        // FOCUS_V2 suggestion must remain active and untouched
        transactor.callPrimaryReadOnly { session ->
            val suggestions = ListingQualityHeroImageSuggestionQueries.findByProductToken(session, productToken)
            assertThat(suggestions).hasSize(1)
            assertThat(suggestions.single().modelVersion).isEqualTo(ModelVersion.FOCUS_V2)
            assertThat(suggestions.single().state).isEqualTo(ListingQualityHeroImageSuggestionState.ACTIVE)
        }
    }

    @Test
    fun `create with shouldAutoApplySuggestion true does not abort or stale active experimented SWAP suggestion`() {
        val heroImageToken = heroImage.token!!.toToken<IMAGE>()

        heroImageSuggestionsManager.create(
            productToken = productToken,
            currentHeroImageToken = heroImageToken,
            suggestedImageToken = productImage1.token!!.toToken(),
            modelVersion = ModelVersion.V3,
            shouldAutoApplySuggestion = false,
        )

        productExperimentation.setupExperimentation(enableHisModelVersions = listOf(ModelVersion.V3))

        val result = heroImageSuggestionsManager.create(
            productToken = productToken,
            currentHeroImageToken = heroImageToken,
            suggestedImageToken = productImage2.token!!.toToken(),
            modelVersion = ModelVersion.V5,
            shouldAutoApplySuggestion = true,
        )

        assertThat(result).isInstanceOf(HeroImageSuggestionsManager.CreationResult.SUCCESS::class.java)

        transactor.callPrimaryReadOnly { session ->
            val suggestions = ListingQualityHeroImageSuggestionQueries.findByProductToken(session, productToken)
            assertThat(suggestions).hasSize(2)
            assertThat(suggestions.first { it.modelVersion == ModelVersion.V3 }.state)
                .isEqualTo(ListingQualityHeroImageSuggestionState.ACTIVE)
            assertThat(suggestions.first { it.modelVersion == ModelVersion.V5 }.state)
                .isEqualTo(ListingQualityHeroImageSuggestionState.APPLIED)
        }
    }

    @Test
    fun `createFastlySuggestion with shouldAutoApplySuggestion true does not abort or stale active experimented CROP suggestion`() {
        val heroImageToken = heroImage.token!!.toToken<IMAGE>()
        val fastlyParams = mapOf(
            FastlyImageParams.Type.XP_FASTLY_1X1 to FastlyImageParams(
                preCrop = "776,776,x0,y0",
                canvas = "100.0p,100.0p,offset-x0.0p,offset-y0.0p",
                bgColor = "FFFFFF",
            ).withModelVersion(ModelVersion.FOCUS_V2),
        )

        heroImageSuggestionsManager.createFastlySuggestion(
            productToken = productToken,
            heroImageToken = heroImageToken,
            modelVersion = ModelVersion.FOCUS_V2,
            params = fastlyParams,
            shouldAutoApplySuggestion = false,
        )

        productExperimentation.setupExperimentation(enableFocusModelVersions = listOf(ModelVersion.FOCUS_V2))

        val result = heroImageSuggestionsManager.createFastlySuggestion(
            productToken = productToken,
            heroImageToken = heroImageToken,
            modelVersion = ModelVersion.FOCUS_V2_ZOOM_OUT,
            params = fastlyParams,
            shouldAutoApplySuggestion = true,
        )

        assertThat(result).isInstanceOf(HeroImageSuggestionsManager.CreationResult.SUCCESS::class.java)

        transactor.callPrimaryReadOnly { session ->
            val suggestions = ListingQualityHeroImageSuggestionQueries.findByProductToken(session, productToken)
            assertThat(suggestions).hasSize(2)
            assertThat(suggestions.first { it.modelVersion == ModelVersion.FOCUS_V2 }.state)
                .isEqualTo(ListingQualityHeroImageSuggestionState.ACTIVE)
            assertThat(suggestions.first { it.modelVersion == ModelVersion.FOCUS_V2_ZOOM_OUT }.state)
                .isEqualTo(ListingQualityHeroImageSuggestionState.APPLIED)
        }
    }

    @Test
    fun `creating an APPLIED SWAP suggestion does not mark existing active SWAP suggestion as STALE`() {
        val heroImageToken = heroImage.token!!.toToken<IMAGE>()

        heroImageSuggestionsManager.create(
            productToken = productToken,
            currentHeroImageToken = heroImageToken,
            suggestedImageToken = productImage1.token!!.toToken(),
            modelVersion = ModelVersion.V1,
            shouldAutoApplySuggestion = false,
        )

        val result = heroImageSuggestionsManager.create(
            productToken = productToken,
            currentHeroImageToken = heroImageToken,
            suggestedImageToken = productImage2.token!!.toToken(),
            modelVersion = ModelVersion.V2,
            shouldAutoApplySuggestion = true,
        )

        assertThat(result).isInstanceOf(HeroImageSuggestionsManager.CreationResult.SUCCESS::class.java)

        transactor.callPrimaryReadOnly { session ->
            val suggestions = ListingQualityHeroImageSuggestionQueries.findByProductToken(session, productToken)
            assertThat(suggestions).hasSize(2)
            assertThat(suggestions.first { it.modelVersion == ModelVersion.V1 }.state)
                .isEqualTo(ListingQualityHeroImageSuggestionState.ACTIVE)
            assertThat(suggestions.first { it.modelVersion == ModelVersion.V2 }.state)
                .isEqualTo(ListingQualityHeroImageSuggestionState.APPLIED)
        }
    }

    @Test
    fun `createFastlySuggestion with shouldAutoApplySuggestion true should create APPLIED suggestion and add fastly tags`() {
        // Given
        val productToken = product.token!!.toToken<PRODUCT>()
        val heroImageToken = heroImage.token!!.toToken<IMAGE>()
        val fastlyParams = mapOf(
            FastlyImageParams.Type.FASTLY_1X1 to FastlyImageParams(
                preCrop = "776,776,x0,y0",
                canvas = "100.0p,100.0p,offset-x0.0p,offset-y0.0p",
                bgColor = "FFFFFF",
            ).withModelVersion(
                ModelVersion.FOCUS_V2,
            ),
        )

        // When
        val result = heroImageSuggestionsManager.createFastlySuggestion(
            productToken = productToken,
            heroImageToken = heroImageToken,
            modelVersion = ModelVersion.FOCUS_V2,
            params = fastlyParams,
            shouldAutoApplySuggestion = true,
        )

        // Then
        assertThat(result).isInstanceOf(HeroImageSuggestionsManager.CreationResult.SUCCESS::class.java)
        val successResult = result as HeroImageSuggestionsManager.CreationResult.SUCCESS
        assertThat(successResult.replacedImage).isNull()

        // Verify suggestion was created in database with APPLIED state
        transactor.callPrimaryReadOnly { session ->
            val suggestions = ListingQualityHeroImageSuggestionQueries.findByProductToken(session, productToken)
            assertThat(suggestions).hasSize(1)

            val suggestion = suggestions.first()
            assertThat(suggestion.productToken).isEqualTo(productToken)
            assertThat(suggestion.currentImageToken).isEqualTo(heroImageToken)
            assertThat(suggestion.suggestedImageToken).isEqualTo(heroImageToken)
            assertThat(suggestion.modelVersion).isEqualTo(ModelVersion.FOCUS_V2)
            assertThat(suggestion.type).isEqualTo(ListingQualityHeroImageSuggestionType.CROP)
            assertThat(suggestion.state).isEqualTo(ListingQualityHeroImageSuggestionState.APPLIED)
        }

        // Verify image tags contain fastly_1x1 tag
        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(
                session,
                productToken,
            )
            val image = dbProduct.images.first { it.token == heroImageToken }
            assertThat(image.tags).anyMatch { it.startsWith("fastly_1x1") }
        }
    }

    @Test
    fun `creating an XP fastly suggestion keeps the applied fastly tags of an earlier auto-applied suggestion`() {
        val heroImageToken = heroImage.token!!.toToken<IMAGE>()

        heroImageSuggestionsManager.createFastlySuggestion(
            productToken = productToken,
            heroImageToken = heroImageToken,
            modelVersion = ModelVersion.FOCUS_V2,
            params = APPLIED_FASTLY_PARAMS,
            shouldAutoApplySuggestion = true,
        )

        heroImageSuggestionsManager.createFastlySuggestion(
            productToken = productToken,
            heroImageToken = heroImageToken,
            modelVersion = ModelVersion.FOCUS_V3_ZOOM_IN_FURTHER,
            params = XP_FASTLY_PARAMS,
            shouldAutoApplySuggestion = false,
        )

        transactor.callPrimaryReadOnly { session ->
            val suggestions = ListingQualityHeroImageSuggestionQueries.findByProductToken(session, productToken)
            assertThat(suggestions).hasSize(2)
            with(suggestions.first { it.modelVersion == ModelVersion.FOCUS_V2 }) {
                assertThat(type).isEqualTo(ListingQualityHeroImageSuggestionType.CROP)
                assertThat(state).isEqualTo(ListingQualityHeroImageSuggestionState.APPLIED)
            }
            with(suggestions.first { it.modelVersion == ModelVersion.FOCUS_V3_ZOOM_IN_FURTHER }) {
                assertThat(type).isEqualTo(ListingQualityHeroImageSuggestionType.CROP)
                assertThat(state).isEqualTo(ListingQualityHeroImageSuggestionState.ACTIVE)
            }
        }

        assertHeroImageHasCoexistingFastlyTags(
            heroImageToken = heroImageToken,
            appliedModelVersion = ModelVersion.FOCUS_V2,
            xpModelVersion = ModelVersion.FOCUS_V3_ZOOM_IN_FURTHER,
        )
    }

    @Test
    fun `auto-applying a fastly suggestion replaces all applied tags and same-version XP tags`() {
        val heroImageToken = heroImage.token!!.toToken<IMAGE>()

        heroImageSuggestionsManager.createFastlySuggestion(
            productToken = productToken,
            heroImageToken = heroImageToken,
            modelVersion = ModelVersion.FOCUS_V2,
            params = APPLIED_FASTLY_PARAMS,
            shouldAutoApplySuggestion = true,
        )

        heroImageSuggestionsManager.createFastlySuggestion(
            productToken = productToken,
            heroImageToken = heroImageToken,
            modelVersion = ModelVersion.FOCUS_V3_ZOOM_IN_FURTHER,
            params = XP_FASTLY_PARAMS,
            shouldAutoApplySuggestion = false,
        )

        heroImageSuggestionsManager.createFastlySuggestion(
            productToken = productToken,
            heroImageToken = heroImageToken,
            modelVersion = ModelVersion.FOCUS_V3_ZOOM_IN_FURTHER,
            params = UPDATED_APPLIED_FASTLY_PARAMS,
            shouldAutoApplySuggestion = true,
        )

        transactor.callPrimaryReadOnly { session ->
            val tags = ProductQueries.findByToken(session, productToken)
                .images.first { it.token == heroImageToken }.tags
            assertThat(tags.filter { it.startsWith("fastly_") }).singleElement()
                .asString().contains("\"preCrop\":\"700,700,x38,y38\"")
            assertThat(tags).noneMatch { it.startsWith("xp_fastly_") }
        }
    }

    @Test
    fun `auto-applying a fastly suggestion keeps XP tags from a different model version`() {
        val heroImageToken = heroImage.token!!.toToken<IMAGE>()

        heroImageSuggestionsManager.createFastlySuggestion(
            productToken = productToken,
            heroImageToken = heroImageToken,
            modelVersion = ModelVersion.FOCUS_V2,
            params = XP_FASTLY_V2_PARAMS,
            shouldAutoApplySuggestion = false,
        )

        heroImageSuggestionsManager.createFastlySuggestion(
            productToken = productToken,
            heroImageToken = heroImageToken,
            modelVersion = ModelVersion.FOCUS_V3_ZOOM_IN_FURTHER,
            params = UPDATED_APPLIED_FASTLY_PARAMS,
            shouldAutoApplySuggestion = true,
        )

        transactor.callPrimaryReadOnly { session ->
            val tags = ProductQueries.findByToken(session, productToken)
                .images.first { it.token == heroImageToken }.tags
            assertThat(tags.filter { it.startsWith("fastly_") }).singleElement()
                .asString().contains(ModelVersion.FOCUS_V3_ZOOM_IN_FURTHER.name)
            val xpTags = tags.filter { it.startsWith("xp_fastly_") }
            assertThat(xpTags).hasSize(2)
            assertThat(xpTags).allMatch { it.contains(ModelVersion.FOCUS_V2.name) }
        }
    }

    @Test
    fun `creating an XP fastly suggestion replaces all existing XP tags`() {
        val heroImageToken = heroImage.token!!.toToken<IMAGE>()

        heroImageSuggestionsManager.createFastlySuggestion(
            productToken = productToken,
            heroImageToken = heroImageToken,
            modelVersion = ModelVersion.FOCUS_V2,
            params = APPLIED_FASTLY_PARAMS,
            shouldAutoApplySuggestion = true,
        )

        heroImageSuggestionsManager.createFastlySuggestion(
            productToken = productToken,
            heroImageToken = heroImageToken,
            modelVersion = ModelVersion.FOCUS_V2,
            params = XP_FASTLY_V2_PARAMS,
            shouldAutoApplySuggestion = false,
        )

        heroImageSuggestionsManager.createFastlySuggestion(
            productToken = productToken,
            heroImageToken = heroImageToken,
            modelVersion = ModelVersion.FOCUS_V3_ZOOM_IN_FURTHER,
            params = UPDATED_XP_FASTLY_PARAMS,
            shouldAutoApplySuggestion = false,
        )

        transactor.callPrimaryReadOnly { session ->
            val tags = ProductQueries.findByToken(session, productToken)
                .images.first { it.token == heroImageToken }.tags
            assertThat(tags.filter { it.startsWith("fastly_") }).hasSize(2)
            assertThat(tags.filter { it.startsWith("xp_fastly_") }).singleElement()
                .asString().contains("\"preCrop\":\"700,700,x38,y38\"")
        }
    }

    @Test
    fun `revertSuggestion reverts an APPLIED SWAP suggestion when product state is unchanged`() {
        val heroImageToken = heroImage.token!!.toToken<IMAGE>()
        val productImage1Token = productImage1.token!!.toToken<IMAGE>()

        heroImageSuggestionsManager.create(
            productToken = productToken,
            currentHeroImageToken = heroImageToken,
            suggestedImageToken = productImage1Token,
            modelVersion = ModelVersion.HIS_V5_BAD,
            shouldAutoApplySuggestion = true,
        )

        heroImageSuggestionsManager.revertSuggestion(productToken, ModelVersion.HIS_V5_BAD)

        transactor.callPrimaryReadOnly { session ->
            val suggestion = ListingQualityHeroImageSuggestionQueries.findByProductToken(session, productToken).single()
            assertThat(suggestion.state).isEqualTo(ListingQualityHeroImageSuggestionState.REVERTED)
            val dbProduct = ProductQueries.findByToken(session, productToken)
            assertThat(dbProduct.getBestImage()?.token).isEqualTo(heroImageToken)
        }
    }

    @Test
    fun `revertSuggestion skips APPLIED SWAP when current hero image is no longer the suggested image`() {
        val heroImageToken = heroImage.token!!.toToken<IMAGE>()
        val productImage1Token = productImage1.token!!.toToken<IMAGE>()
        val productImage2Token = productImage2.token!!.toToken<IMAGE>()

        heroImageSuggestionsManager.create(
            productToken = productToken,
            currentHeroImageToken = heroImageToken,
            suggestedImageToken = productImage1Token,
            modelVersion = ModelVersion.HIS_V5_BAD,
            shouldAutoApplySuggestion = true,
        )

        // Simulate the brand swapping the hero away from the suggested image afterwards.
        transactor.callPrimary { session ->
            val suggestedImage = ImageQueries.findByToken(session, productImage1Token)
            val newHeroImage = ImageQueries.findByToken(session, productImage2Token)
            imageUpdater.setType(session, suggestedImage, Image.Type.PRODUCT)
            imageUpdater.setType(session, newHeroImage, Image.Type.HERO)
        }

        heroImageSuggestionsManager.revertSuggestion(productToken, ModelVersion.HIS_V5_BAD)

        transactor.callPrimaryReadOnly { session ->
            val suggestion = ListingQualityHeroImageSuggestionQueries.findByProductToken(session, productToken).single()
            assertThat(suggestion.state).isEqualTo(ListingQualityHeroImageSuggestionState.APPLIED)
            val dbProduct = ProductQueries.findByToken(session, productToken)
            assertThat(dbProduct.getBestImage()?.token).isEqualTo(productImage2Token)
        }
    }

    @Test
    fun `revertSuggestion skips APPLIED SWAP when original hero image is no longer on the product`() {
        val heroImageToken = heroImage.token!!.toToken<IMAGE>()
        val productImage1Token = productImage1.token!!.toToken<IMAGE>()

        heroImageSuggestionsManager.create(
            productToken = productToken,
            currentHeroImageToken = heroImageToken,
            suggestedImageToken = productImage1Token,
            modelVersion = ModelVersion.HIS_V5_BAD,
            shouldAutoApplySuggestion = true,
        )

        // Remove the original hero image from the product so reverting no longer has a target.
        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            val remaining = dbProduct.images.filter { it.token != heroImageToken }
            dbProduct.setImages(remaining)
            session.update(dbProduct)
        }

        heroImageSuggestionsManager.revertSuggestion(productToken, ModelVersion.HIS_V5_BAD)

        transactor.callPrimaryReadOnly { session ->
            val suggestion = ListingQualityHeroImageSuggestionQueries.findByProductToken(session, productToken).single()
            assertThat(suggestion.state).isEqualTo(ListingQualityHeroImageSuggestionState.APPLIED)
        }
    }

    @Test
    fun `revertSuggestion of an ACTIVE SWAP does not add a second hero image after the brand changed the hero`() {
        val heroImageToken = heroImage.token!!.toToken<IMAGE>()
        val productImage1Token = productImage1.token!!.toToken<IMAGE>()
        val productImage2Token = productImage2.token!!.toToken<IMAGE>()

        heroImageSuggestionsManager.create(
            productToken = productToken,
            currentHeroImageToken = heroImageToken,
            suggestedImageToken = productImage1Token,
            modelVersion = ModelVersion.HIS_V5_BAD,
            shouldAutoApplySuggestion = false,
        )

        transactor.callPrimary { session ->
            imageUpdater.setType(session, ImageQueries.findByToken(session, heroImageToken), Image.Type.PRODUCT)
            imageUpdater.setType(session, ImageQueries.findByToken(session, productImage2Token), Image.Type.HERO)
        }

        heroImageSuggestionsManager.revertSuggestion(productToken, ModelVersion.HIS_V5_BAD)

        transactor.callPrimaryReadOnly { session ->
            val suggestion = ListingQualityHeroImageSuggestionQueries.findByProductToken(session, productToken).single()
            assertThat(suggestion.state).isEqualTo(ListingQualityHeroImageSuggestionState.REVERTED)
            val dbProduct = ProductQueries.findByToken(session, productToken)
            assertThat(dbProduct.images.filter { it.type == Image.Type.HERO }.map { it.token })
                .containsExactly(productImage2Token)
            assertThat(dbProduct.images.single { it.token == productImage1Token }.tags)
                .doesNotContain(ProductListingQualitySuggestedHeroImageTag.getImageTag(ModelVersion.HIS_V5_BAD))
        }
    }

    private fun assertHeroImageHasCoexistingFastlyTags(
        heroImageToken: Token<IMAGE>,
        appliedModelVersion: ModelVersion,
        xpModelVersion: ModelVersion,
    ) {
        transactor.callPrimaryReadOnly { session ->
            val tags = ProductQueries.findByToken(session, productToken)
                .images.first { it.token == heroImageToken }.tags
            assertThat(tags.filter { it.startsWith("fastly_1x1:") }).singleElement()
                .asString().contains(appliedModelVersion.name)
            assertThat(tags.filter { it.startsWith("fastly_3x4:") }).singleElement()
                .asString().contains(appliedModelVersion.name)
            assertThat(tags.filter { it.startsWith("xp_fastly_1x1:") }).singleElement()
                .asString().contains(xpModelVersion.name)
            assertThat(tags.filter { it.startsWith("xp_fastly_3x4:") }).singleElement()
                .asString().contains(xpModelVersion.name)
        }
    }

    private fun assertImageHasNoFastlyTags(imageToken: Token<IMAGE>) {
        transactor.callPrimaryReadOnly { session ->
            val tags = ProductQueries.findByToken(session, productToken).images.first { it.token == imageToken }.tags
            assertThat(tags).noneMatch { it.startsWith("fastly_") || it.startsWith("xp_fastly_") }
        }
    }
}

private val APPLIED_FASTLY_PARAMS = mapOf(
    FastlyImageParams.Type.FASTLY_1X1 to FastlyImageParams(
        preCrop = "776,776,x0,y0",
        canvas = "100.0p,100.0p,offset-x0.0p,offset-y0.0p",
        bgColor = "FFFFFF",
    ).withModelVersion(ModelVersion.FOCUS_V2),
    FastlyImageParams.Type.FASTLY_3X4 to FastlyImageParams(
        preCrop = "582,776,x97,y0",
        canvas = "100.0p,100.0p,offset-x0.0p,offset-y0.0p",
        bgColor = "FFFFFF",
    ).withModelVersion(ModelVersion.FOCUS_V2),
)

private val XP_FASTLY_PARAMS = mapOf(
    FastlyImageParams.Type.XP_FASTLY_1X1 to FastlyImageParams(
        preCrop = "620,620,x78,y78",
        canvas = "100.0p,100.0p,offset-x0.0p,offset-y0.0p",
        bgColor = "FFFFFF",
    ).withModelVersion(ModelVersion.FOCUS_V3_ZOOM_IN_FURTHER),
    FastlyImageParams.Type.XP_FASTLY_3X4 to FastlyImageParams(
        preCrop = "465,620,x155,y78",
        canvas = "100.0p,100.0p,offset-x0.0p,offset-y0.0p",
        bgColor = "FFFFFF",
    ).withModelVersion(ModelVersion.FOCUS_V3_ZOOM_IN_FURTHER),
)

private val UPDATED_APPLIED_FASTLY_PARAMS = mapOf(
    FastlyImageParams.Type.FASTLY_1X1 to FastlyImageParams(
        preCrop = "700,700,x38,y38",
        canvas = "100.0p,100.0p,offset-x0.0p,offset-y0.0p",
        bgColor = "FFFFFF",
    ).withModelVersion(ModelVersion.FOCUS_V3_ZOOM_IN_FURTHER),
)

private val XP_FASTLY_V2_PARAMS = mapOf(
    FastlyImageParams.Type.XP_FASTLY_1X1 to FastlyImageParams(
        preCrop = "776,776,x0,y0",
        canvas = "100.0p,100.0p,offset-x0.0p,offset-y0.0p",
        bgColor = "FFFFFF",
    ).withModelVersion(ModelVersion.FOCUS_V2),
    FastlyImageParams.Type.XP_FASTLY_3X4 to FastlyImageParams(
        preCrop = "582,776,x97,y0",
        canvas = "100.0p,100.0p,offset-x0.0p,offset-y0.0p",
        bgColor = "FFFFFF",
    ).withModelVersion(ModelVersion.FOCUS_V2),
)

private val UPDATED_XP_FASTLY_PARAMS = mapOf(
    FastlyImageParams.Type.XP_FASTLY_1X1 to FastlyImageParams(
        preCrop = "700,700,x38,y38",
        canvas = "100.0p,100.0p,offset-x0.0p,offset-y0.0p",
        bgColor = "FFFFFF",
    ).withModelVersion(ModelVersion.FOCUS_V3_ZOOM_IN_FURTHER),
)
