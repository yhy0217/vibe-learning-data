package com.faire.catalogs.product_listing_quality

import app.cash.backfila.embedded.Backfila
import com.faire.backfila.client.runBackfill
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.images.CatalogsImageFactory
import com.faire.catalogs.persistence.product_listing_quality.queries.ListingQualityHeroImageSuggestionQueries
import com.faire.catalogs.persistence.queries.ImageQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.product_listing_quality.backfill.RevertHeroImageSwapsByProductTokensBackfill
import com.faire.catalogs.product_listing_quality.service.HeroImageSuggestionsManager
import com.faire.catalogs.product_listing_quality.service.HeroImageSuggestionsManager.AppliedSwapRevertResult
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.env.Env.Companion.STAGING2
import com.faire.core.env.FakeEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.vendor.amazon.s3.S3Buckets
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.images.ImageUpdater
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionState
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionState.APPLIED
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionState.REVERTED
import com.faire.product_listing_quality.ProductListingQualitySuggestedHeroImageTag
import com.faire.proto.data.Image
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
internal class RevertHeroImageSwapsByProductTokensBackfillTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var env: FakeEnv

    @Inject
    private lateinit var s3Client: S3Client

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var catalogsImageFactory: CatalogsImageFactory

    @Inject
    private lateinit var imageUpdater: ImageUpdater

    @Inject
    private lateinit var heroImageSuggestionsManager: HeroImageSuggestionsManager

    private lateinit var productToken: Token<PRODUCT>
    private lateinit var originalHeroImageToken: Token<IMAGE>
    private lateinit var firstSuggestedImageToken: Token<IMAGE>
    private lateinit var secondSuggestedImageToken: Token<IMAGE>

    @BeforeEach
    fun setup() {
        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get().build(brand)
        productToken = product.token!!.toToken()
        val brandUser = brandUserTesterFactory.signUp(brand)

        val images = catalogsImageFactory.createImages(
            images = listOf(
                productImage(type = Image.Type.HERO, sequence = 1, url = "http://test.test/hero.jpg"),
                productImage(type = Image.Type.PRODUCT, sequence = 2, url = "http://test.test/product1.jpg"),
                productImage(type = Image.Type.PRODUCT, sequence = 3, url = "http://test.test/product2.jpg"),
            ),
            ownerUserToken = brandUser.getOwnerToken(),
        )

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            imageUpdater.updateInSession(session, dbProduct, images, brandUser.getOwnerToken())
        }

        originalHeroImageToken = images[0].token!!.toToken()
        firstSuggestedImageToken = images[1].token!!.toToken()
        secondSuggestedImageToken = images[2].token!!.toToken()
    }

    @Test
    fun `reverts the applied swap and restores the original hero image`() {
        applySwap(suggestedImageToken = firstSuggestedImageToken)

        runBackfill()

        assertThat(suggestionStates()).containsExactly(firstSuggestedImageToken to REVERTED)
        assertThat(currentHeroImageToken()).isEqualTo(originalHeroImageToken)
        transactor.callPrimaryReadOnly { session ->
            val suggestedImage = ImageQueries.findByToken(session, firstSuggestedImageToken)
            assertThat(suggestedImage.type).isEqualTo(Image.Type.PRODUCT)
            assertThat(suggestedImage.tags)
                .doesNotContain(ProductListingQualitySuggestedHeroImageTag.getImageTag(ModelVersion.HIS_V5_BAD))
        }
    }

    @Test
    fun `reverts only the swap behind the current hero when an earlier swap is no longer the live hero`() {
        applySwap(suggestedImageToken = firstSuggestedImageToken)
        setHeroImage(originalHeroImageToken, previousHeroImageToken = firstSuggestedImageToken)
        applySwap(suggestedImageToken = secondSuggestedImageToken)

        runBackfill()

        assertThat(suggestionStates()).containsExactlyInAnyOrder(
            firstSuggestedImageToken to APPLIED,
            secondSuggestedImageToken to REVERTED,
        )
        assertThat(currentHeroImageToken()).isEqualTo(originalHeroImageToken)
    }

    @Test
    fun `reverts stacked incident swaps until the original hero is restored`() {
        applySwap(suggestedImageToken = firstSuggestedImageToken)
        applySwap(
            suggestedImageToken = secondSuggestedImageToken,
            currentHeroImageToken = firstSuggestedImageToken,
        )

        runBackfill()

        assertThat(suggestionStates()).containsExactlyInAnyOrder(
            firstSuggestedImageToken to REVERTED,
            secondSuggestedImageToken to REVERTED,
        )
        assertThat(currentHeroImageToken()).isEqualTo(originalHeroImageToken)
    }

    @Test
    fun `does not report a full revert when a stacked chain cannot restore the original hero`() {
        applySwap(suggestedImageToken = firstSuggestedImageToken)
        applySwap(
            suggestedImageToken = secondSuggestedImageToken,
            currentHeroImageToken = firstSuggestedImageToken,
        )
        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            val originalHeroImage = dbProduct.images.first { it.token == originalHeroImageToken }
            dbProduct.images.remove(originalHeroImage)
        }

        val dryRunResult = heroImageSuggestionsManager.revertAppliedSwapForCurrentHero(
            productToken = productToken,
            modelVersion = ModelVersion.HIS_V5_BAD,
            dryRun = true,
        )
        assertThat(dryRunResult).isEqualTo(AppliedSwapRevertResult.ORIGINAL_HERO_IMAGE_NOT_ON_PRODUCT)
        assertThat(suggestionStates()).containsExactlyInAnyOrder(
            firstSuggestedImageToken to APPLIED,
            secondSuggestedImageToken to APPLIED,
        )
        assertThat(currentHeroImageToken()).isEqualTo(secondSuggestedImageToken)

        val result = heroImageSuggestionsManager.revertAppliedSwapForCurrentHero(
            productToken = productToken,
            modelVersion = ModelVersion.HIS_V5_BAD,
            dryRun = false,
        )
        assertThat(result).isEqualTo(AppliedSwapRevertResult.ORIGINAL_HERO_IMAGE_NOT_ON_PRODUCT)
        assertThat(suggestionStates()).containsExactlyInAnyOrder(
            firstSuggestedImageToken to APPLIED,
            secondSuggestedImageToken to APPLIED,
        )
        assertThat(currentHeroImageToken()).isEqualTo(secondSuggestedImageToken)
    }

    @Test
    fun `skips the product when its hero changed after the swap`() {
        applySwap(suggestedImageToken = firstSuggestedImageToken)
        setHeroImage(secondSuggestedImageToken, previousHeroImageToken = firstSuggestedImageToken)

        runBackfill()

        assertThat(suggestionStates()).containsExactly(firstSuggestedImageToken to APPLIED)
        assertThat(currentHeroImageToken()).isEqualTo(secondSuggestedImageToken)
    }

    @Test
    fun `skips swaps from other model versions`() {
        applySwap(
            suggestedImageToken = firstSuggestedImageToken,
            modelVersion = ModelVersion.HIS_V5_FINE,
        )

        runBackfill()

        assertThat(suggestionStates()).containsExactly(firstSuggestedImageToken to APPLIED)
        assertThat(currentHeroImageToken()).isEqualTo(firstSuggestedImageToken)
    }

    @Test
    fun `dry run leaves the swap applied`() {
        applySwap(suggestedImageToken = firstSuggestedImageToken)

        runBackfill(dryRun = true)

        assertThat(suggestionStates()).containsExactly(firstSuggestedImageToken to APPLIED)
        assertThat(currentHeroImageToken()).isEqualTo(firstSuggestedImageToken)
    }

    @Test
    fun `logs a warning and skips invalid tokens without throwing`() {
        applySwap(suggestedImageToken = firstSuggestedImageToken)

        runBackfill(csvContent = "not_a_valid_token_at_all\n${productToken.id}")

        assertThat(suggestionStates()).containsExactly(firstSuggestedImageToken to REVERTED)
        assertThat(currentHeroImageToken()).isEqualTo(originalHeroImageToken)
    }

    @Test
    fun `skips missing products without throwing`() {
        applySwap(suggestedImageToken = firstSuggestedImageToken)
        val missingProductToken = Token.generate<PRODUCT>()

        runBackfill(csvContent = "${missingProductToken.id}\n${productToken.id}")

        assertThat(suggestionStates()).containsExactly(firstSuggestedImageToken to REVERTED)
        assertThat(currentHeroImageToken()).isEqualTo(originalHeroImageToken)
    }

    private fun productImage(type: Image.Type, sequence: Long, url: String): Image = Image(
        width = 1024,
        height = 768,
        type = type,
        sequence = sequence,
        url = url,
    )

    private fun applySwap(
        suggestedImageToken: Token<IMAGE>,
        currentHeroImageToken: Token<IMAGE> = originalHeroImageToken,
        modelVersion: ModelVersion = ModelVersion.HIS_V5_BAD,
    ) {
        heroImageSuggestionsManager.create(
            productToken = productToken,
            currentHeroImageToken = currentHeroImageToken,
            suggestedImageToken = suggestedImageToken,
            modelVersion = modelVersion,
            shouldAutoApplySuggestion = true,
        )
    }

    private fun setHeroImage(heroImageToken: Token<IMAGE>, previousHeroImageToken: Token<IMAGE>) {
        transactor.callPrimary { session ->
            imageUpdater.setType(session, ImageQueries.findByToken(session, previousHeroImageToken), Image.Type.PRODUCT)
            imageUpdater.setType(session, ImageQueries.findByToken(session, heroImageToken), Image.Type.HERO)
        }
    }

    private fun runBackfill(dryRun: Boolean = false, csvContent: String = productToken.id) {
        env.of(STAGING2) {
            uploadToS3(csvContent)
            backfila.runBackfill<RevertHeroImageSwapsByProductTokensBackfill>(dryRun = dryRun)
        }
    }

    private fun uploadToS3(content: String) {
        s3Client.put(
            bucketName = S3Buckets.getTempEngineeringBucket(env),
            fileName = RevertHeroImageSwapsByProductTokensBackfill.FILE_NAME,
            content = content,
        )
    }

    private fun suggestionStates(): List<Pair<Token<IMAGE>, ListingQualityHeroImageSuggestionState>> =
        transactor.callPrimaryReadOnly { session ->
            ListingQualityHeroImageSuggestionQueries.findByProductToken(session, productToken)
                .map { it.suggestedImageToken to it.state }
        }

    private fun currentHeroImageToken(): Token<IMAGE>? = transactor.callPrimaryReadOnly { session ->
        ProductQueries.findByToken(session, productToken).getBestImage()?.token
    }
}
