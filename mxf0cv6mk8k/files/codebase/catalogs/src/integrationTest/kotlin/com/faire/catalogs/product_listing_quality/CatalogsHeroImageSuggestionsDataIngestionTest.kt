package com.faire.catalogs.product_listing_quality

import com.faire.brand.createBrand
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.product_listing_quality.entities.DbCatalogProductListingQualityRecommendationTable
import com.faire.catalogs.persistence.product_listing_quality.queries.ListingQualityHeroImageSuggestionQueries
import com.faire.catalogs.persistence.queries.ImageQueries
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.product_listing_quality.jobs.ProcessFocusCropsSuggestionJob
import com.faire.catalogs.product_listing_quality.jobs.ProcessNewHeroImageSuggestionJob
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.products.getProduct
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.protos.toBrandProductUpdate
import com.faire.images.ImageEvent
import com.faire.images.ImageUpdater
import com.faire.images.createImage
import com.faire.images.selectProductPrimaryImage
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.ProductBuilder
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionState.ACTIVE
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionState.STALE
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionType.SWAP
import com.faire.product_listing_quality.ProductListingQualityRecommendationState
import com.faire.product_listing_quality.ProductListingQualitySuggestedHeroImageTag
import com.faire.product_listing_quality.ProductListingQualitySuggestedHeroImageTag.SUGGESTED_IMAGE_TAG_V2
import com.faire.product_listing_quality.ProductListingQualitySuggestedHeroImageTag.SUGGESTED_IMAGE_TAG_V3
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductOption.Price
import com.faire.proto.data.ProductVariation
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.HeroImageRecommendation.ModelVersion
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
@MiskTest(startService = true)
internal class CatalogsHeroImageSuggestionsDataIngestionTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var wireAdapter: WireAdapter

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var imageUpdater: ImageUpdater

    private lateinit var brandUser: BrandUserTester

    private lateinit var brand: BrandEvent
    private lateinit var product: Product
    private lateinit var productToken: Token<PRODUCT>
    private lateinit var suggestedImageToken: Token<IMAGE>
    private lateinit var currentImageToken: Token<IMAGE>

    @BeforeEach
    fun setup() {
        brand = serviceEventFixture.createBrand()
        brandUser = brandUserTesterFactory.signUp(brand)

        product = productBuilderProvider.get().setImages(
            listOf(
                Image(
                    url = "http://test.test/currentImage",
                    height = 100,
                    width = 100,
                    type = Image.Type.HERO,
                ),
                Image(
                    url = "http://test.test/suggested",
                    height = 100,
                    width = 100,
                    type = Image.Type.PRODUCT,
                ),
            ),
        ).build(brand)
        productToken = product.token!!.toToken()

        currentImageToken = brandUser.getProduct(productToken.id).selectProductPrimaryImage()!!.token!!.toToken()
        suggestedImageToken =
            brandUser.getProduct(productToken.id).images.single { it.url!!.contains("suggested") }.token!!.toToken()
    }

    @Test
    @RunJobs
    fun `able to create suggestion`() {
        jobPublisher.publish(
            ProcessNewHeroImageSuggestionJob(
                productToken = productToken.id,
                suggestedHeroImageToken = suggestedImageToken.id,
                modelVersion = ModelVersion.V2,
                currentHeroImageToken = currentImageToken.id,
                shouldAutoApplySuggestion = false,
            ),
        )
        assertSuggestionExists(productToken, suggestedImageToken, currentImageToken)
    }

    @Test
    @RunJobs
    fun `can update the suggestion for a product`() {
        jobPublisher.publish(
            ProcessNewHeroImageSuggestionJob(
                productToken = productToken.id,
                suggestedHeroImageToken = suggestedImageToken.id,
                modelVersion = ModelVersion.V2,
                currentHeroImageToken = currentImageToken.id,
                shouldAutoApplySuggestion = false,
            ),
        )
        assertSuggestionExists(productToken, suggestedImageToken, currentImageToken)

        val newSuggestedImageToken = createSuggestedImageOnProduct(
            productToken = productToken,
            suggestedImageUrl = "http://test.test/newSuggestedImage",
        )

        jobPublisher.publish(
            ProcessNewHeroImageSuggestionJob(
                productToken = productToken.id,
                suggestedHeroImageToken = newSuggestedImageToken.id,
                modelVersion = ModelVersion.V2,
                currentHeroImageToken = currentImageToken.id,
                shouldAutoApplySuggestion = false,
            ),
        )
        assertSuggestionExists(productToken, newSuggestedImageToken, currentImageToken)

        // The previous suggestion should be marked as STALE
        transactor.callPrimaryReadOnly { session ->
            val dbListingQualityHeroImageSuggestions = ListingQualityHeroImageSuggestionQueries.findByProductToken(
                session = session,
                productToken = productToken,
            )
            assertThat(dbListingQualityHeroImageSuggestions).hasSize(2)
            val staleSuggestion = dbListingQualityHeroImageSuggestions.single { it.state == STALE }
            assertThat(staleSuggestion.suggestedImageToken).isEqualTo(suggestedImageToken)
            val dbPreviousSuggestedImage = ImageQueries.findByToken(session, staleSuggestion.suggestedImageToken)
            assertThat(dbPreviousSuggestedImage.tags).doesNotContain(SUGGESTED_IMAGE_TAG_V2)
        }
    }

    @Test
    @RunJobs
    fun `can update the suggestion for a product across model versions`() {
        // Given - Create V2 suggestion
        jobPublisher.publish(
            ProcessNewHeroImageSuggestionJob(
                productToken = productToken.id,
                suggestedHeroImageToken = suggestedImageToken.id,
                modelVersion = ModelVersion.V2,
                currentHeroImageToken = currentImageToken.id,
                shouldAutoApplySuggestion = false,
            ),
        )

        // Given - Initial DB state
        transactor.callPrimaryReadOnly { session ->
            val dbListingQualityHeroImageSuggestions = ListingQualityHeroImageSuggestionQueries.findByProductToken(
                session = session,
                productToken = productToken,
            )
            assertThat(dbListingQualityHeroImageSuggestions).hasSize(1)

            // The V2 suggestion should be marked as ACTIVE
            val staleSuggestion = dbListingQualityHeroImageSuggestions.single { it.modelVersion == ModelVersion.V2 }
            with(staleSuggestion) {
                assertThat(this.suggestedImageToken).isEqualTo(suggestedImageToken)
                assertThat(this.state).isEqualTo(ACTIVE)
            }
        }

        // When - Create V3 suggestion
        jobPublisher.publish(
            ProcessNewHeroImageSuggestionJob(
                productToken = productToken.id,
                suggestedHeroImageToken = suggestedImageToken.id,
                modelVersion = ModelVersion.V3,
                currentHeroImageToken = currentImageToken.id,
                shouldAutoApplySuggestion = false,
            ),
        )

        // Then - Assert DB state
        transactor.callPrimaryReadOnly { session ->
            val dbListingQualityHeroImageSuggestions = ListingQualityHeroImageSuggestionQueries.findByProductToken(
                session = session,
                productToken = productToken,
            )
            assertThat(dbListingQualityHeroImageSuggestions).hasSize(2)

            // The V2 suggestion should be marked as STALE
            val staleSuggestion = dbListingQualityHeroImageSuggestions.single { it.modelVersion == ModelVersion.V2 }
            with(staleSuggestion) {
                assertThat(this.suggestedImageToken).isEqualTo(suggestedImageToken)
                assertThat(this.state).isEqualTo(STALE)
            }

            // The V3 suggestion should be marked as ACTIVE
            val newSuggestion = dbListingQualityHeroImageSuggestions.single { it.modelVersion == ModelVersion.V3 }
            with(newSuggestion) {
                assertThat(this.suggestedImageToken).isEqualTo(suggestedImageToken)
                assertThat(this.state).isEqualTo(ACTIVE)
            }
        }
    }

    @Test
    @RunJobs
    fun `swaps the hero image when shouldAutoApplySuggestion is true`() {
        jobPublisher.publish(
            ProcessNewHeroImageSuggestionJob(
                productToken = productToken.id,
                suggestedHeroImageToken = suggestedImageToken.id,
                modelVersion = ModelVersion.V2,
                currentHeroImageToken = currentImageToken.id,
                shouldAutoApplySuggestion = true,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            assertThat(dbProduct.getBestImage()!!.token).isEqualTo(suggestedImageToken)

            val dbSuggestedImage = ImageQueries.findByToken(session, suggestedImageToken)
            assertThat(dbSuggestedImage.type).isEqualTo(Image.Type.HERO)

            val dbPreviousHeroImage = ImageQueries.findByToken(session, currentImageToken)
            assertThat(dbPreviousHeroImage.type).isNotEqualTo(Image.Type.HERO)

            assertRecommendationExist(
                session,
                productToken = productToken,
                replacedImageToken = currentImageToken,
                modelVersion = ModelVersion.V2,
            )
        }
    }

    @Test
    @RunJobs
    fun `does not swap hero image when shouldAutoApplySuggestion is false`() {
        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            assertThat(dbProduct.getBestImage()!!.token).isEqualTo(currentImageToken)
            assertThat(dbProduct.getBestImage()!!.type).isEqualTo(Image.Type.HERO)

            val dbSuggestedImage = ImageQueries.findByToken(session, suggestedImageToken)
            assertThat(dbSuggestedImage.tags).doesNotContain(SUGGESTED_IMAGE_TAG_V3)
            assertThat(dbSuggestedImage.type).isNotEqualTo(Image.Type.HERO)
        }

        jobPublisher.publish(
            ProcessNewHeroImageSuggestionJob(
                productToken = productToken.id,
                suggestedHeroImageToken = suggestedImageToken.id,
                modelVersion = ModelVersion.V3,
                currentHeroImageToken = currentImageToken.id,
                shouldAutoApplySuggestion = false,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            assertThat(dbProduct.getBestImage()!!.token).isEqualTo(currentImageToken)
            assertThat(dbProduct.getBestImage()!!.type).isEqualTo(Image.Type.HERO)

            val dbSuggestedImage = ImageQueries.findByToken(session, suggestedImageToken)
            assertThat(dbSuggestedImage.tags).contains(SUGGESTED_IMAGE_TAG_V3)
            assertThat(dbSuggestedImage.type).isNotEqualTo(Image.Type.HERO)
        }
    }

    @Test
    @RunJobs
    fun `swaps the product option hero image when shouldAutoApplySuggestion is true`() {
        val currentHeroImage = Image(url = "http://test/v1", height = 100, width = 100, type = Image.Type.HERO)
        val suggestedHeroImage = Image(url = "http://test/v2", height = 100, width = 100, type = null)

        // Given - product with option and images
        val images = listOf(currentHeroImage, suggestedHeroImage)
        val product = productBuilderProvider.get()
            .setImages(images)
            .addProductOptions(
                ProductOption(
                    variations = listOf(ProductVariation("Size", "Large")),
                    prices = listOf(
                        Price(
                            geoConstraint = GeoConstraint(country = ISO3166Alpha3.USA),
                            wholesalePrice = moneyOf(20_00L, CurrencyUnit.USD),
                            retailPrice = moneyOf(29_99L, CurrencyUnit.USD),
                        ),
                    ),
                    images = listOf(),
                ),
            )
            .build(brand)
        val productToken = product.token!!.toToken<PRODUCT>()

        // Given - image events are fired (and cleared from bus)
        assertThat(eventBus.takeEvents<ImageEvent>()).isNotEmpty()

        // When - we run DS ingestion for new hero image suggestion
        val job = ProcessNewHeroImageSuggestionJob(
            productToken = productToken.id,
            suggestedHeroImageToken = product.images.single { it.url == suggestedHeroImage.url }.token!!,
            modelVersion = ModelVersion.V2,
            currentHeroImageToken = product.images.single { it.url == currentHeroImage.url }.token!!,
            shouldAutoApplySuggestion = true,
        )
        jobPublisher.publish(job)

        // Then - validate that the hero image was updated for the product and product option
        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            assertThat(dbProduct.getBestImage()!!.url).isEqualTo(suggestedHeroImage.url)

            val productOptionToken = dbProduct.getNonDeletedOptions().single().token
            val dbProductOption = ProductOptionQueries.findByToken(session, productOptionToken)
            assertThat(dbProductOption.getBestImageToDisplay()!!.url).isEqualTo(suggestedHeroImage.url)

            assertRecommendationExist(
                session,
                productToken,
                product.images.single { it.url == currentHeroImage.url }.token!!.toToken(),
                ModelVersion.V2,
            )
        }
    }

    @Test
    @RunJobs
    fun `swaps the product option hero image if the product option has images`() {
        val currentHeroImage: Image = Image(url = "http://test/v1", height = 100, width = 100, type = Image.Type.HERO)
        val suggestedHeroImage: Image = Image(url = "http://test/v2", height = 100, width = 100, type = null)

        // Given - product with option and images
        val images = listOf(currentHeroImage, suggestedHeroImage)
        val product = productBuilderProvider.get()
            .setImages(images)
            .addProductOptions(
                ProductOption(
                    variations = listOf(ProductVariation("Size", "Large")),
                    prices = listOf(
                        Price(
                            geoConstraint = GeoConstraint(country = ISO3166Alpha3.USA),
                            wholesalePrice = moneyOf(20_00L, CurrencyUnit.USD),
                            retailPrice = moneyOf(29_99L, CurrencyUnit.USD),
                        ),
                    ),
                    images = images,
                ),
            )
            .build(brand)
        val productToken = product.token!!.toToken<PRODUCT>()

        // Given - events are fired (and cleared from bus)
        assertThat(eventBus.takeEvents<ImageEvent>()).isNotEmpty()
        assertThat(eventBus.takeEvents<ProductOptionEvent>()).isNotEmpty()

        // When - we run DS ingestion for new hero image suggestion
        jobPublisher.publish(
            ProcessNewHeroImageSuggestionJob(
                productToken = productToken.id,
                suggestedHeroImageToken = product.images.single { it.url == suggestedHeroImage.url }.token!!,
                modelVersion = ModelVersion.V2,
                currentHeroImageToken = product.images.single { it.url == currentHeroImage.url }.token!!,
                shouldAutoApplySuggestion = true,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            // Then - validate that the hero image was updated for the product and product option
            val dbProduct = ProductQueries.findByToken(session, productToken)
            assertThat(dbProduct.getBestImage()!!.url).isEqualTo(suggestedHeroImage.url)

            // Then - validate that the product option has a best image, which is the suggested hero image
            val productOptionToken = dbProduct.getNonDeletedOptions().single().token
            val dbProductOption = ProductOptionQueries.findByToken(session, productOptionToken)
            assertThat(dbProductOption.getWiredProductOptionBestImage(wireAdapter)!!.url).isEqualTo(suggestedHeroImage.url)
            assertRecommendationExist(
                session,
                productToken,
                product.images.single { it.url == currentHeroImage.url }.token!!.toToken(),
                ModelVersion.V2,
            )
        }
    }

    @Test
    @RunJobs
    fun `does not swap the hero image for product options that have no images`() {
        val currentHeroImage: Image = Image(url = "http://test/v1", height = 100, width = 100, type = Image.Type.HERO)
        val suggestedHeroImage: Image = Image(url = "http://test/v2", height = 100, width = 100, type = null)

        // Given - product with option and images
        val images = listOf(currentHeroImage, suggestedHeroImage)
        val product = productBuilderProvider.get()
            .setImages(images)
            .addProductOptions(
                ProductOption(
                    variations = listOf(ProductVariation("Size", "Large")),
                    prices = listOf(
                        Price(
                            geoConstraint = GeoConstraint(country = ISO3166Alpha3.USA),
                            wholesalePrice = moneyOf(20_00L, CurrencyUnit.USD),
                            retailPrice = moneyOf(29_99L, CurrencyUnit.USD),
                        ),
                    ),
                ),
            )
            .build(brand)
        val productToken = product.token!!.toToken<PRODUCT>()

        // Given - events are fired (and cleared from bus)
        assertThat(eventBus.takeEvents<ProductOptionEvent>()).isNotEmpty()

        // When - we run DS ingestion for new hero image suggestion
        jobPublisher.publish(
            ProcessNewHeroImageSuggestionJob(
                productToken = productToken.id,
                suggestedHeroImageToken = product.images.single { it.url == suggestedHeroImage.url }.token!!,
                modelVersion = ModelVersion.V2,
                currentHeroImageToken = product.images.single { it.url == currentHeroImage.url }.token!!,
                shouldAutoApplySuggestion = true,
            ),
        )

        // Then - data replication events should NOT have fired for the product option
        assertThat(eventBus.takeEvents<ProductOptionEvent>()).isEmpty()

        transactor.callPrimaryReadOnly { session ->
            // Then - validate that the hero image was updated for the product
            val dbProduct = ProductQueries.findByToken(session, productToken)
            assertThat(dbProduct.getBestImage()!!.url).isEqualTo(suggestedHeroImage.url)

            // Then - validate that the product option does not have a best image
            val productOptionToken = dbProduct.getNonDeletedOptions().single().token
            val dbProductOption = ProductOptionQueries.findByToken(session, productOptionToken)
            assertThat(dbProductOption.getWiredProductOptionBestImage(wireAdapter)).isNull()
        }
    }

    @Test
    @RunJobs
    fun `suggestion is not created if the image does not belong to the product`() {
        val imageToken = brandUser.uploadImage().token!!.toToken<IMAGE>()
        jobPublisher.publish(
            ProcessNewHeroImageSuggestionJob(
                productToken = productToken.id,
                suggestedHeroImageToken = imageToken.id,
                modelVersion = ModelVersion.V2,
                currentHeroImageToken = currentImageToken.id,
                shouldAutoApplySuggestion = true,
            ),
        )
        assertSuggestionNotExists(productToken, suggestedImageToken, currentImageToken)
    }

    @Test
    @RunJobs
    fun `adds suggested image tag to existing suggestions that does not have the image tag`() {
        val modelVersion = ModelVersion.V3

        // Ingest hero image suggestion
        jobPublisher.publish(
            ProcessNewHeroImageSuggestionJob(
                productToken = productToken.id,
                suggestedHeroImageToken = suggestedImageToken.id,
                modelVersion = modelVersion,
                currentHeroImageToken = currentImageToken.id,
                shouldAutoApplySuggestion = false,
            ),
        )

        // Manually clear the image tag (for testing)
        val imageTag = ProductListingQualitySuggestedHeroImageTag.getImageTag(modelVersion)
        val imageTokens = transactor.callPrimary { session ->
            // Remove imageTag from any existing images
            val dbProduct = ProductQueries.findByToken(session, productToken)
            dbProduct.images.filter { it.tags.contains(imageTag) }.map { it.token }
        }

        transactor.callPrimary { session ->
            val dbImages = ImageQueries.findByTokens(session, imageTokens)
            for (dbImage in dbImages) {
                imageUpdater.removeTag(session, dbImage, imageTag)
            }
        }

        // Re-ingest hero image suggestion
        jobPublisher.publish(
            ProcessNewHeroImageSuggestionJob(
                productToken = productToken.id,
                suggestedHeroImageToken = suggestedImageToken.id,
                modelVersion = modelVersion,
                currentHeroImageToken = currentImageToken.id,
                shouldAutoApplySuggestion = false,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbSuggestedImage = ImageQueries.findByToken(session, suggestedImageToken)
            assertThat(dbSuggestedImage.tags).contains(imageTag)
        }
    }

    @Test
    @RunJobs
    fun `able to create crop suggestion`() {
        jobPublisher.publish(
            ProcessFocusCropsSuggestionJob(
                productToken = productToken.id,
                imageToken = currentImageToken.id,
                ar1x1x = 10,
                ar1x1y = 20,
                ar1x1Width = 480,
                ar1x1Height = 480,
                ar3x4x = 30,
                ar3x4y = 40,
                ar3x4Width = 480,
                ar3x4Height = 640,
                modelVersion = ModelVersion.V2,
                shouldAutoApplySuggestion = false,
            ),
        )
        transactor.callPrimaryReadOnly { session ->
            val dbSuggestion = ListingQualityHeroImageSuggestionQueries.findActiveByProductToken(
                session = session,
                productToken = productToken,
            ).single()
            with(dbSuggestion) {
                assertThat(productToken).isEqualTo(productToken)
                assertThat(suggestedImageToken).isEqualTo(currentImageToken)
                assertThat(currentImageToken).isEqualTo(currentImageToken)
                assertThat(modelVersion).isEqualTo(ModelVersion.V2)
                assertThat(suggestedImage.tags).contains(SUGGESTED_IMAGE_TAG_V2)
                val suggestedCrop = suggestedImage.tags.single { it.startsWith("suggested_image_crop_1x1") }
                assertThat(suggestedCrop).contains("\"model_version\":\"V2\"")
                assertThat(suggestedCrop).contains("\"x\":10")
                assertThat(suggestedCrop).contains("\"y\":20")
                assertThat(suggestedCrop).contains("\"width\":480")
                assertThat(suggestedCrop).contains("\"height\":480")
                val suggestedCrop34 = suggestedImage.tags.single { it.startsWith("suggested_image_crop_3x4") }
                assertThat(suggestedCrop34).contains("\"model_version\":\"V2\"")
                assertThat(suggestedCrop34).contains("\"x\":30")
                assertThat(suggestedCrop34).contains("\"y\":40")
                assertThat(suggestedCrop34).contains("\"width\":480")
                assertThat(suggestedCrop34).contains("\"height\":640")
            }
        }
    }

    @Test
    @RunJobs
    fun `remove old crop suggestions when creating a new one`() {
        jobPublisher.publish(
            ProcessFocusCropsSuggestionJob(
                productToken = productToken.id,
                imageToken = currentImageToken.id,
                ar1x1x = 10,
                ar1x1y = 20,
                ar1x1Width = 480,
                ar1x1Height = 480,
                ar3x4x = 30,
                ar3x4y = 40,
                ar3x4Width = 480,
                ar3x4Height = 640,
                modelVersion = ModelVersion.V2,
                shouldAutoApplySuggestion = false,
            ),
        )
        jobPublisher.publish(
            ProcessFocusCropsSuggestionJob(
                productToken = productToken.id,
                imageToken = currentImageToken.id,
                ar1x1x = 12,
                ar1x1y = 22,
                ar1x1Width = 482,
                ar1x1Height = 482,
                ar3x4x = null,
                ar3x4y = null,
                ar3x4Width = null,
                ar3x4Height = null,
                modelVersion = ModelVersion.V3,
                shouldAutoApplySuggestion = false,
            ),
        )
        transactor.callPrimaryReadOnly { session ->
            val dbSuggestion = ListingQualityHeroImageSuggestionQueries.findActiveByProductToken(
                session = session,
                productToken = productToken,
            ).single()
            with(dbSuggestion) {
                assertThat(productToken).isEqualTo(productToken)
                assertThat(suggestedImageToken).isEqualTo(currentImageToken)
                assertThat(currentImageToken).isEqualTo(currentImageToken)
                assertThat(modelVersion).isEqualTo(ModelVersion.V3)
                assertThat(suggestedImage.tags).contains(SUGGESTED_IMAGE_TAG_V3)
                val suggestedCrop = suggestedImage.tags.single { it.startsWith("suggested_image_crop_1x1") }
                assertThat(suggestedCrop).contains("\"model_version\":\"V3\"")
                assertThat(suggestedCrop).contains("\"x\":12")
                assertThat(suggestedCrop).contains("\"y\":22")
                assertThat(suggestedCrop).contains("\"width\":482")
                assertThat(suggestedCrop).contains("\"height\":482")
                val suggestedCrop34 = suggestedImage.tags.singleOrNull { it.startsWith("suggested_image_crop_3x4") }
                assertThat(suggestedCrop34).isNull()
            }
        }
    }

    @Test
    @RunJobs
    fun `only create crop suggestion for the current hero image`() {
        jobPublisher.publish(
            ProcessFocusCropsSuggestionJob(
                productToken = productToken.id,
                imageToken = suggestedImageToken.id,
                ar1x1x = 10,
                ar1x1y = 20,
                ar1x1Width = 480,
                ar1x1Height = 480,
                ar3x4x = 30,
                ar3x4y = 40,
                ar3x4Width = 480,
                ar3x4Height = 640,
                modelVersion = ModelVersion.V2,
                shouldAutoApplySuggestion = false,
            ),
        )
        transactor.callPrimaryReadOnly { session ->
            val dbSuggestions = ListingQualityHeroImageSuggestionQueries.findActiveByProductToken(
                session = session,
                productToken = productToken,
            )
            assertThat(dbSuggestions).isEmpty()
        }
    }

    private fun createSuggestedImageOnProduct(
        productToken: Token<PRODUCT>,
        suggestedImageUrl: String,
    ): Token<IMAGE> {
        val product = brandUser.getProduct(productToken)
        val suggestedImage = serviceEventFixture.createImage(
            Image(
                url = suggestedImageUrl,
                height = 100,
                width = 100,
            ),
            brandUser.getOwnerToken(),
        ).toImage()

        val updatedProduct = brandUser.updateProduct(
            product.toBrandProductUpdate().copy(images = product.images + suggestedImage),
        ).product!!
        return updatedProduct.images
            .first { it.url == suggestedImageUrl }
            .token!!.toToken()
    }

    private fun assertSuggestionExists(
        productToken: Token<PRODUCT>,
        suggestedImageToken: Token<IMAGE>,
        currentImageToken: Token<IMAGE>,
    ) {
        transactor.callPrimary { session ->
            val dbSuggestion = ListingQualityHeroImageSuggestionQueries.findActiveByProductToken(
                session = session,
                productToken = productToken,
            ).single()

            with(dbSuggestion) {
                assertThat(productToken).isEqualTo(productToken)
                assertThat(suggestedImageToken).isEqualTo(suggestedImageToken)
                assertThat(suggestedImage.tags).contains(SUGGESTED_IMAGE_TAG_V2)
                assertThat(currentImageToken).isEqualTo(currentImageToken)
                assertThat(currentImage.tags).doesNotContain(SUGGESTED_IMAGE_TAG_V2)
                assertThat(modelVersion).isEqualTo(ModelVersion.V2)
                assertThat(type).isEqualTo(SWAP)
            }
        }
    }

    private fun assertSuggestionNotExists(
        productToken: Token<PRODUCT>,
        suggestedImageToken: Token<IMAGE>,
        currentImageToken: Token<IMAGE>,
    ) {
        transactor.callPrimaryReadOnly { session ->
            val dbListingQualityHeroImageSuggestions = ListingQualityHeroImageSuggestionQueries.findByProductToken(
                session = session,
                productToken = productToken,
            )
            assertThat(dbListingQualityHeroImageSuggestions).isEmpty()
            val dbSuggestedImage = ImageQueries.findByToken(session, suggestedImageToken)
            assertThat(dbSuggestedImage.tags).doesNotContain(SUGGESTED_IMAGE_TAG_V2)
            val dbCurrentImage = ImageQueries.findByToken(session, currentImageToken)
            assertThat(dbCurrentImage.tags).doesNotContain(SUGGESTED_IMAGE_TAG_V2)
        }
    }

    private fun assertRecommendationExist(
        session: ReadSession,
        productToken: Token<PRODUCT>,
        replacedImageToken: Token<IMAGE>,
        modelVersion: ModelVersion,
    ) {
        // Assert that the recommendation was created and set to APPLIED as well
        val recs = session.createYawnCriteria(DbCatalogProductListingQualityRecommendationTable) { recommendation ->
            addEq(recommendation.productToken, productToken)
            addEq(recommendation.recommendationType, ProductListingQualityRecommendation.Type.HERO_IMAGE_SUGGESTION)
        }.uniqueResult()!!
        assertThat(recs.state)
            .isEqualTo(ProductListingQualityRecommendationState.APPLIED)
        assertThat(recs.heroImageRecommendation?.replacedImageToken)
            .isEqualTo(replacedImageToken)
        assertThat(recs.heroImageRecommendation?.modelVersion).isEqualTo(modelVersion)
    }

    private fun ImageEvent.toImage(): Image {
        return Image(
            token = token.id,
            width = width,
            height = height,
            sequence = sequence,
            url = url,
            type = type,
            tags = tags.toList(),
        )
    }
}
