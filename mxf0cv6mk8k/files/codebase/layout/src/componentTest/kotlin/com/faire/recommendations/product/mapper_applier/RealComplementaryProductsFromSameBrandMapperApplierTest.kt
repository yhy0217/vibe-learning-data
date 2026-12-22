package com.faire.recommendations.product.mapper_applier

import com.amazonaws.services.s3.AmazonS3
import com.faire.address.Country
import com.faire.brand.ActiveApparelBrandTokensCache
import com.faire.catalogs.products.ApparelCategoryProductCache
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.executors.FaireExecutorsModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.vendor.amazon.s3.FakeAmazonS3
import com.faire.data.provider.DataProviderTester
import com.faire.data.provider.RedisBackedDataProvider
import com.faire.layout.LayoutComponentTestModule
import com.faire.layout.TestLayoutRecommendationsExecutorServiceModule
import com.faire.layout.apparel.LayoutApparelCategoryProductCache
import com.faire.product.FakeOwningBrandCache
import com.faire.product.OwningBrandCache
import com.faire.product.ProductPreorderabilityChecker
import com.faire.recommendations.RecommenderRetailer
import com.faire.recommendations.data_providers.ApparelProductSimilarityDataProvider
import com.faire.recommendations.data_providers.ApparelProductSimilarityDataProvider.ApparelProductSimilarityKey
import com.faire.recommendations.data_providers.ApparelProductSimilarityDataProvider.RecommendationType.MORE_FROM_THIS_BRAND
import com.faire.recommendations.data_providers.SwingSameBrandRecommendationsProvider
import com.faire.recommendations.metrics.ComplementaryProductsFromSameBrandSourceMetric
import com.faire.recommendations.metrics.ComplementaryProductsFromSameBrandSourceMetric.ComplementaryProductsFromSameBrandSource.NO_RECOMMENDATIONS
import com.faire.recommendations.metrics.ComplementaryProductsFromSameBrandSourceMetric.ComplementaryProductsFromSameBrandSource.PERSONALIZED_RETAILER_BRAND_PRODUCTS
import com.faire.recommendations.metrics.ComplementaryProductsFromSameBrandSourceMetric.ComplementaryProductsFromSameBrandSource.SWING
import com.faire.recommendations.metrics.ComplementaryProductsFromSameBrandSourceMetric.Labels.SOURCE
import com.faire.recommendations.recommenders.product.fetcher.PersonalizedProductsFromSameBrandFetcher
import com.faire.recommendations.recommenders.product.mapper_applier.ComplementaryProductsFromSameBrandMapperApplier
import com.faire.recommendations.recommenders.product.mapper_applier.ComplementaryProductsFromSameBrandMapperApplier.ComplementaryProductsFromSameBrandMapperApplierData
import com.faire.recommendations.recommenders.product.mapper_applier.RealComplementaryProductsFromSameBrandMapperApplier
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
import com.faire.vendor.amazon.dynamodb.FakeAmazonDynamoDbModule
import com.google.inject.name.Names
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val RETAILER_TOKEN = "r_123".toToken<RETAILER>()
private val BRAND_TOKEN = "b_123".toToken<BRAND>()

@MiskTest(startService = false)
@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class RealComplementaryProductsFromSameBrandMapperApplierTest {
    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(FaireExecutorsModule())
            install(TestLayoutRecommendationsExecutorServiceModule)
            install(LayoutComponentTestModule(installSettingsModules = true))
            install(FakeAmazonDynamoDbModule())
            bindSet<RedisBackedDataProvider<*, *>> {
                to<SwingSameBrandRecommendationsProvider>()
            }
            bind<PersonalizedProductsFromSameBrandFetcher.Factory>().toInstance(personalizedProductsFromSameBrandFetcherFactoryStub)

            bind<ApparelProductSimilarityDataProvider>().toInstance(apparelProductSimilarityDataProviderStub)
            bind<LayoutApparelCategoryProductCache>().toInstance(layoutApparelCategoryProductCacheStub)
            bind<ActiveApparelBrandTokensCache>().toInstance(activeApparelBrandTokensCacheStub)
            bind<ProductPreorderabilityChecker>().toInstance(productPreorderabilityCheckerStub)
            bind<OwningBrandCache>().toInstance(owningBrandCache)
            bind<ApparelCategoryProductCache>().toInstance(layoutApparelCategoryProductCacheStub)

            bind<AmazonS3>().to<FakeAmazonS3>()
            bindConstant().annotatedWith(Names.named("documents-bucket-name")).to("test-bucket")
        }
    }
    @Inject
    private lateinit var dataProviderTester: DataProviderTester

    @Inject
    private lateinit var complementaryProductsMapperApplierFactory:
        RealComplementaryProductsFromSameBrandMapperApplier.RealComplementaryProductsFromSameBrandMapperApplierFactory

    private val personalizedProductsFromSameBrandFetcherFactoryStub = mockk<PersonalizedProductsFromSameBrandFetcher.Factory>()
    private val personalizedProductsFromSameBrandFetcherStub = mockk<PersonalizedProductsFromSameBrandFetcher>()

    private val apparelProductSimilarityDataProviderStub = mockk<ApparelProductSimilarityDataProvider>()
    private val layoutApparelCategoryProductCacheStub = mockk<LayoutApparelCategoryProductCache>()
    private val activeApparelBrandTokensCacheStub = mockk<ActiveApparelBrandTokensCache>()
    private val productPreorderabilityCheckerStub = mockk<ProductPreorderabilityChecker>()
    private val owningBrandCache = FakeOwningBrandCache()

    private lateinit var complementaryProductsMapperApplier: ComplementaryProductsFromSameBrandMapperApplier

    @BeforeEach
    fun setup() {
        every {
            personalizedProductsFromSameBrandFetcherFactoryStub.create(any(), any())
        } returns personalizedProductsFromSameBrandFetcherStub
        every { personalizedProductsFromSameBrandFetcherStub.fetchDataSource(any()) } returns listOf()
        setApparelBrand(false)

        complementaryProductsMapperApplier = complementaryProductsMapperApplierFactory.create(
            data = ComplementaryProductsFromSameBrandMapperApplierData(
                sourceName = "TEST_SOURCE",
                retailer = getRecommenderRetailer(RETAILER_TOKEN),
                brandToken = BRAND_TOKEN,
                requestId = "request_id",
            ),
        )
    }

    @Test
    fun `can get complementary products from swing`() {
        val sourceProduct = "p_a".toToken<PRODUCT>()
        val recommendations = getSwingRecommendationsForProducts(List(10) { sourceProduct })
        setProductOwningBrands(recommendations.associate { it.recommendedProduct to BRAND_TOKEN })

        dataProviderTester.loadFromFileLines<SwingSameBrandRecommendationsProvider>(
            recommendations.map { it.toFileLine() },
        )

        val recommendedProducts = recommendations.map { it.recommendedProduct }.reversed()
        assertThat(
            complementaryProductsMapperApplier.filter(listOf(sourceProduct)),
        ).containsExactlyElementsOf(recommendedProducts)
        assertThatMetric(ComplementaryProductsFromSameBrandSourceMetric)
            .withLabelsFrom(ProductArea.CART_RECOMMENDATIONS)
            .withLabels(SOURCE withValue SWING)
            .hasCountOf(1)
    }

    @Test
    fun `will get an even amount of products for each input product`() {
        val firstSourceProduct = "p_a".toToken<PRODUCT>()
        val firstRecommendations = List(100) { "p_$it".toToken<PRODUCT>() }
            .mapIndexed { idx, recommendedProductToken ->
                SwingRecommendation(firstSourceProduct, recommendedProductToken, idx.toDouble())
            }

        val secondSourceProduct = "p_b".toToken<PRODUCT>()
        val secondRecommendations = List(100) { "p_${it + 300}".toToken<PRODUCT>() }
            .mapIndexed { idx, recommendedProductToken ->
                val score = idx + 300
                SwingRecommendation(secondSourceProduct, recommendedProductToken, score.toDouble())
            }

        dataProviderTester.loadFromFileLines<SwingSameBrandRecommendationsProvider>(
            (firstRecommendations + secondRecommendations).map { it.toFileLine() },
        )

        val expectedRecommendedProducts = firstRecommendations.takeRecommendations(50) + secondRecommendations.takeRecommendations(50)
        setProductOwningBrands(expectedRecommendedProducts.associateWith { BRAND_TOKEN })
        assertThat(
            complementaryProductsMapperApplier.filter(listOf(firstSourceProduct, secondSourceProduct)),
        ).containsExactlyElementsOf(expectedRecommendedProducts)
    }

    @Test
    fun `will deduplicate the products`() {
        val recommendations = List(10) { "p_$it".toToken<PRODUCT>() }

        val firstSourceProduct = "p_a".toToken<PRODUCT>()
        val firstRecommendations = recommendations.mapIndexed { idx, recommendedProductToken ->
            SwingRecommendation(firstSourceProduct, recommendedProductToken, idx.toDouble())
        }

        val secondSourceProduct = "p_b".toToken<PRODUCT>()
        val secondRecommendations = recommendations.mapIndexed { idx, recommendedProductToken ->
            SwingRecommendation(secondSourceProduct, recommendedProductToken, idx.toDouble())
        }

        dataProviderTester.loadFromFileLines<SwingSameBrandRecommendationsProvider>(
            (firstRecommendations + secondRecommendations).map { it.toFileLine() },
        )

        setProductOwningBrands(recommendations.associateWith { BRAND_TOKEN })
        assertThat(
            complementaryProductsMapperApplier.filter(listOf(firstSourceProduct, secondSourceProduct)),
        ).containsExactlyElementsOf(recommendations.reversed())
    }

    @Test
    fun `can handle more input products than the maximum number of products we want to rank`() {
        val sourceProducts = List(101) { "p_$it".toToken<PRODUCT>() }
        val recommendations = getSwingRecommendationsForProducts(sourceProducts)
        setProductOwningBrands(recommendations.associate { it.recommendedProduct to BRAND_TOKEN })

        dataProviderTester.loadFromFileLines<SwingSameBrandRecommendationsProvider>(
            recommendations.map { it.toFileLine() },
        )

        assertThat(
            complementaryProductsMapperApplier.filter(sourceProducts),
        ).containsExactlyElementsOf(recommendations.map { it.recommendedProduct }.take(100))
    }

    @Test
    fun `will fallback to personalized products`() {
        val firstSourceProduct = "p_a".toToken<PRODUCT>()

        setProductOwningBrands(mapOf())
        assertThat(complementaryProductsMapperApplier.filter(listOf(firstSourceProduct))).isEmpty()
        assertThatMetric(ComplementaryProductsFromSameBrandSourceMetric)
            .withLabelsFrom(ProductArea.CART_RECOMMENDATIONS)
            .withLabels(SOURCE withValue NO_RECOMMENDATIONS)
            .hasCountOf(1)

        val productTokens = List(5) { "p_$it".toToken<PRODUCT>() }
        every { personalizedProductsFromSameBrandFetcherStub.fetchDataSource(any()) } returns productTokens
        setProductOwningBrands(productTokens.associateWith { BRAND_TOKEN })

        assertThat(
            complementaryProductsMapperApplier.filter(listOf(firstSourceProduct)),
        ).containsExactlyElementsOf(productTokens)
        assertThatMetric(ComplementaryProductsFromSameBrandSourceMetric)
            .withLabelsFrom(ProductArea.CART_RECOMMENDATIONS)
            .withLabels(SOURCE withValue PERSONALIZED_RETAILER_BRAND_PRODUCTS)
            .hasCountOf(1)
    }

    @Test
    fun `will not backfill sparse swing recommendations by default`() {
        val sourceProduct = "p_a".toToken<PRODUCT>()
        val swingRecommendations = getSwingRecommendationsForProducts(List(5) { sourceProduct })
        val swingTokens = swingRecommendations.map { it.recommendedProduct }.reversed()
        val extraPersonalizedTokens = List(15) { "p_pers_$it".toToken<PRODUCT>() }

        setProductOwningBrands((swingTokens + extraPersonalizedTokens).associateWith { BRAND_TOKEN })
        dataProviderTester.loadFromFileLines<SwingSameBrandRecommendationsProvider>(
            swingRecommendations.map { it.toFileLine() },
        )
        every { personalizedProductsFromSameBrandFetcherStub.fetchDataSource(any()) } returns extraPersonalizedTokens

        assertThat(
            complementaryProductsMapperApplier.filter(listOf(sourceProduct)),
        ).containsExactlyElementsOf(swingTokens)
        assertThatMetric(ComplementaryProductsFromSameBrandSourceMetric)
            .withLabelsFrom(ProductArea.CART_RECOMMENDATIONS)
            .withLabels(SOURCE withValue SWING)
            .hasCountOf(1)
    }

    @Test
    fun `requests expanded personalized pool only when sparse backfill is enabled`() {
        val capturedFetcherData =
            mutableListOf<PersonalizedProductsFromSameBrandFetcher.PersonalizedProductsForSameBrandFetcherData>()
        every {
            personalizedProductsFromSameBrandFetcherFactoryStub.create(any(), any())
        } answers {
            capturedFetcherData.add(secondArg())
            personalizedProductsFromSameBrandFetcherStub
        }

        createMapperApplier(backfillSparseComplementaryProducts = false)
        createMapperApplier(backfillSparseComplementaryProducts = true)

        assertThat(capturedFetcherData.map { it.maxResults }).containsExactly(
            PersonalizedProductsFromSameBrandFetcher.DEFAULT_MAX_RESULTS,
            100,
        )
    }

    @Test
    fun `will backfill sparse swing recommendations with personalized products without duplicates`() {
        val mapperApplier = createMapperApplier(backfillSparseComplementaryProducts = true)
        val sourceProduct = "p_a".toToken<PRODUCT>()
        val swingRecommendations = getSwingRecommendationsForProducts(List(5) { sourceProduct })
        val swingTokens = swingRecommendations.map { it.recommendedProduct }.reversed()
        val extraPersonalizedTokens = List(15) { "p_pers_$it".toToken<PRODUCT>() }
        val personalizedTokens = swingTokens.take(2) + extraPersonalizedTokens

        setProductOwningBrands((swingTokens + extraPersonalizedTokens).associateWith { BRAND_TOKEN })
        dataProviderTester.loadFromFileLines<SwingSameBrandRecommendationsProvider>(
            swingRecommendations.map { it.toFileLine() },
        )
        every { personalizedProductsFromSameBrandFetcherStub.fetchDataSource(any()) } returns personalizedTokens

        assertThat(
            mapperApplier.filter(listOf(sourceProduct)),
        ).containsExactlyElementsOf(swingTokens + extraPersonalizedTokens)
        assertThatMetric(ComplementaryProductsFromSameBrandSourceMetric)
            .withLabelsFrom(ProductArea.CART_RECOMMENDATIONS)
            .withLabels(SOURCE withValue SWING)
            .hasCountOf(1)
    }

    @Test
    fun `will not backfill with personalized products when swing returns enough recommendations`() {
        val mapperApplier = createMapperApplier(backfillSparseComplementaryProducts = true)
        val sourceProduct = "p_a".toToken<PRODUCT>()
        val swingRecommendations = getSwingRecommendationsForProducts(List(50) { sourceProduct })
        val swingTokens = swingRecommendations.map { it.recommendedProduct }.reversed()
        val extraPersonalizedTokens = List(10) { "p_pers_$it".toToken<PRODUCT>() }

        setProductOwningBrands((swingTokens + extraPersonalizedTokens).associateWith { BRAND_TOKEN })
        dataProviderTester.loadFromFileLines<SwingSameBrandRecommendationsProvider>(
            swingRecommendations.map { it.toFileLine() },
        )
        every { personalizedProductsFromSameBrandFetcherStub.fetchDataSource(any()) } returns extraPersonalizedTokens

        assertThat(
            mapperApplier.filter(listOf(sourceProduct)),
        ).containsExactlyElementsOf(swingTokens)
    }

    @Test
    fun `will return swing recommendations when personalized backfill fails`() {
        val mapperApplier = createMapperApplier(backfillSparseComplementaryProducts = true)
        val sourceProduct = "p_a".toToken<PRODUCT>()
        val swingRecommendations = getSwingRecommendationsForProducts(List(5) { sourceProduct })
        val swingTokens = swingRecommendations.map { it.recommendedProduct }.reversed()

        setProductOwningBrands(swingTokens.associateWith { BRAND_TOKEN })
        dataProviderTester.loadFromFileLines<SwingSameBrandRecommendationsProvider>(
            swingRecommendations.map { it.toFileLine() },
        )
        every { personalizedProductsFromSameBrandFetcherStub.fetchDataSource(any()) } throws RuntimeException("rpc error")

        assertThat(
            mapperApplier.filter(listOf(sourceProduct)),
        ).containsExactlyElementsOf(swingTokens)
        assertThatMetric(ComplementaryProductsFromSameBrandSourceMetric)
            .withLabelsFrom(ProductArea.CART_RECOMMENDATIONS)
            .withLabels(SOURCE withValue SWING)
            .hasCountOf(1)
    }

    @Test
    fun `will use both swing and apparel recommendations for preorderable apparel products`() {
        val sourceProducts = listOf("p_a", "p_b", "p_c").map { it.toToken<PRODUCT>() }
        val recommendedApparelProductTokens = List(2) { "p_$it".toToken<PRODUCT>() }
        val recommendations = getSwingRecommendationsForProducts(sourceProducts)
        dataProviderTester.loadFromFileLines<SwingSameBrandRecommendationsProvider>(
            fileLines = recommendations.map { it.toFileLine() },
        )
        setApparelBrand(true)

        // The first two products will be apparel, but only the first one will be preorderable
        setApparelProductStatus(
            productApparelStatusMap = mapOf(
                sourceProducts[0] to true,
                sourceProducts[1] to true,
                sourceProducts[2] to false,
            ),
        )
        setProductPreorderability(
            productPreorderabilityMap = mapOf(
                sourceProducts[0] to true,
                sourceProducts[1] to false,
                sourceProducts[2] to false,
            ),
        )

        setApparelRecommendations(sourceProducts[0], recommendedApparelProductTokens)
        setApparelRecommendations(sourceProducts[1], List(4) { "p_${it + 800}".toToken() })
        setApparelRecommendations(sourceProducts[2], List(4) { "p_${it + 900}".toToken() })

        val expectedRecommendedProductTokens = recommendations.map { it.recommendedProduct } + recommendedApparelProductTokens
        setProductOwningBrands(expectedRecommendedProductTokens.associateWith { BRAND_TOKEN })
        assertThat(
            complementaryProductsMapperApplier.filter(sourceProducts),
        ).containsExactlyElementsOf(recommendedApparelProductTokens + recommendations.map { it.recommendedProduct }.takeLast(2))
    }

    @Test
    fun `will not use apparel recommendations for non apparel brands`() {
        val sourceProducts = listOf("p_a", "p_b", "p_c").map { it.toToken<PRODUCT>() }
        val recommendedApparelProductTokens = List(2) { "p_$it".toToken<PRODUCT>() }
        setApparelBrand(false)
        setApparelProductStatus(productApparelStatusMap = sourceProducts.associateWith { true })
        setProductPreorderability(productPreorderabilityMap = sourceProducts.associateWith { true })

        setApparelRecommendations(sourceProduct = null, recommendations = recommendedApparelProductTokens)
        setProductOwningBrands(recommendedApparelProductTokens.associateWith { BRAND_TOKEN })
        assertThat(complementaryProductsMapperApplier.filter(sourceProducts)).isEmpty()
    }

    @Test
    fun `will not use apparel recommendations for non apparel products`() {
        val sourceProducts = listOf("p_a", "p_b", "p_c").map { it.toToken<PRODUCT>() }
        val recommendedApparelProductTokens = List(2) { "p_$it".toToken<PRODUCT>() }
        setApparelBrand(true)
        setApparelProductStatus(productApparelStatusMap = sourceProducts.associateWith { false })
        setProductPreorderability(productPreorderabilityMap = sourceProducts.associateWith { true })

        setApparelRecommendations(sourceProduct = null, recommendations = recommendedApparelProductTokens)
        setProductOwningBrands(recommendedApparelProductTokens.associateWith { BRAND_TOKEN })
        assertThat(complementaryProductsMapperApplier.filter(sourceProducts)).isEmpty()
    }

    @Test
    fun `will not use apparel recommendations for non preorderable products`() {
        val sourceProducts = listOf("p_a", "p_b", "p_c").map { it.toToken<PRODUCT>() }
        val recommendedApparelProductTokens = List(2) { "p_$it".toToken<PRODUCT>() }
        setApparelBrand(true)
        setApparelProductStatus(productApparelStatusMap = sourceProducts.associateWith { true })
        setProductPreorderability(productPreorderabilityMap = sourceProducts.associateWith { false })

        setApparelRecommendations(sourceProduct = null, recommendations = recommendedApparelProductTokens)
        setProductOwningBrands(recommendedApparelProductTokens.associateWith { BRAND_TOKEN })
        assertThat(complementaryProductsMapperApplier.filter(sourceProducts)).isEmpty()
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `will filter and log recommendations for other brands from swing`() {
        val sourceProduct = "p_a".toToken<PRODUCT>()
        val recommendations = getSwingRecommendationsForProducts(List(10) { sourceProduct })

        val (validRecommendations, invalidRecommendations) = recommendations.partition { it.score > 4 }
        val productTokensToBrandTokens = validRecommendations.associate { it.recommendedProduct to BRAND_TOKEN } +
            invalidRecommendations.associate { it.recommendedProduct to "b_981".toToken() }
        setProductOwningBrands(productTokensToBrandTokens)

        dataProviderTester.loadFromFileLines<SwingSameBrandRecommendationsProvider>(
            recommendations.map { it.toFileLine() },
        )

        assertThat(complementaryProductsMapperApplier.filter(listOf(sourceProduct)))
            .containsExactlyElementsOf(validRecommendations.reversed().map { it.recommendedProduct })

        with(TestWarningAppender.takeLastEntry()!!) {
            assertThat(metadata)
                .containsEntry("source", SWING)
                .containsEntry("brandToken", BRAND_TOKEN.id)
                .containsEntry("badRecommendations", invalidRecommendations.reversed().map { it.recommendedProduct.id })
            assertThat(message).isEqualTo("Retrieved complementary products from a different brand!")
        }
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `will filter and log recommendations for other brands from personalized products`() {
        val sourceProduct = "p_a".toToken<PRODUCT>()
        val recommendations = List(10) { "p_$it".toToken<PRODUCT>() }

        val (validRecommendations, invalidRecommendations) = recommendations.withIndex().partition { it.index > 4 }
        val productTokensToBrandTokens = validRecommendations.associate { it.value to BRAND_TOKEN } +
            invalidRecommendations.associate { it.value to "b_981".toToken() }
        setProductOwningBrands(productTokensToBrandTokens)

        every { personalizedProductsFromSameBrandFetcherStub.fetchDataSource(any()) } returns recommendations

        assertThat(complementaryProductsMapperApplier.filter(listOf(sourceProduct)))
            .containsExactlyElementsOf(validRecommendations.map { it.value })

        with(TestWarningAppender.takeLastEntry()!!) {
            assertThat(metadata)
                .containsEntry("source", PERSONALIZED_RETAILER_BRAND_PRODUCTS)
                .containsEntry("brandToken", BRAND_TOKEN.id)
                .containsEntry("badRecommendations", invalidRecommendations.map { it.value.id })
            assertThat(message).isEqualTo("Retrieved complementary products from a different brand!")
        }
    }

    @Test
    fun `will filter out products already in the cart from recommendations - swing`() {
        val sourceProduct = "p_a".toToken<PRODUCT>()
        val secondSourceProduct = "p_b".toToken<PRODUCT>()

        val firstProductRecommendations = getSwingRecommendationsForProducts(List(10) { sourceProduct })
        val secondProductRecommendation = SwingRecommendation(
            sourceProduct = secondSourceProduct,
            recommendedProduct = sourceProduct,
            score = 20.0,
        )
        val allRecommendations = firstProductRecommendations + secondProductRecommendation

        setProductOwningBrands(allRecommendations.associate { it.recommendedProduct to BRAND_TOKEN })
        dataProviderTester.loadFromFileLines<SwingSameBrandRecommendationsProvider>(
            allRecommendations.map { it.toFileLine() },
        )

        val recommendedProducts = allRecommendations.map { it.recommendedProduct }.reversed()
        assertThat(
            complementaryProductsMapperApplier.filter(listOf(sourceProduct)),
        ).containsExactlyElementsOf(recommendedProducts.drop(1)) // the first recommendation is a source product
    }

    @Test
    fun `will filter out products already in the cart from recommendations - apparel`() {
        val sourceProducts = listOf("p_a", "p_b").map { it.toToken<PRODUCT>() }
        setApparelBrand(true)
        setApparelProductStatus(productApparelStatusMap = sourceProducts.associateWith { true })
        setProductPreorderability(productPreorderabilityMap = sourceProducts.associateWith { true })

        val recommendedApparelProductTokens = List(2) { "p_$it".toToken<PRODUCT>() }
        setApparelRecommendations(sourceProducts[0], recommendedApparelProductTokens)
        setApparelRecommendations(sourceProducts[1], listOf(sourceProducts[0]))

        setProductOwningBrands(recommendedApparelProductTokens.associateWith { BRAND_TOKEN })
        assertThat(complementaryProductsMapperApplier.filter(sourceProducts))
            .containsExactlyElementsOf(recommendedApparelProductTokens)
    }

    @Test
    fun `will filter out products already in the cart from recommendations - knn`() {
        val sourceProducts = listOf("p_a", "p_b").map { it.toToken<PRODUCT>() }

        val recommendations = List(5) { "p_$it".toToken<PRODUCT>() }
        every {
            personalizedProductsFromSameBrandFetcherStub.fetchDataSource(any())
        } returns recommendations + sourceProducts[1]

        setProductOwningBrands(recommendations.associateWith { BRAND_TOKEN })
        assertThat(complementaryProductsMapperApplier.filter(sourceProducts))
            .containsExactlyElementsOf(recommendations)
    }

    private fun getSwingRecommendationsForProducts(products: List<Token<PRODUCT>>): List<SwingRecommendation> {
        return products.mapIndexed { idx, productToken ->
            SwingRecommendation(
                sourceProduct = productToken,
                recommendedProduct = "p_${idx + 200}".toToken<PRODUCT>(),
                score = idx.toDouble(),
            )
        }
    }

    private fun setApparelBrand(isApparel: Boolean) {
        every { activeApparelBrandTokensCacheStub.isApparelBrand(any()) } returns isApparel
    }

    private fun setApparelProductStatus(productApparelStatusMap: Map<Token<PRODUCT>, Boolean>) {
        every {
            layoutApparelCategoryProductCacheStub.isApparelCategoryProductBatched(any())
        } returns productApparelStatusMap
    }

    private fun setProductPreorderability(productPreorderabilityMap: Map<Token<PRODUCT>, Boolean>) {
        every {
            productPreorderabilityCheckerStub.getProductPreorderability(any())
        } returns productPreorderabilityMap
    }

    private fun setApparelRecommendations(sourceProduct: Token<PRODUCT>?, recommendations: List<Token<PRODUCT>>) {
        every {
            val key = sourceProduct?.let { ApparelProductSimilarityKey(sourceProduct.id, MORE_FROM_THIS_BRAND.toString().lowercase()) }
                ?: any()
            apparelProductSimilarityDataProviderStub.get(key)
        } returns recommendations
    }

    private fun setProductOwningBrands(productsToOwningBrands: Map<Token<PRODUCT>, Token<BRAND>>) {
        owningBrandCache.setOwningBrands(productsToOwningBrands)
    }

    private fun createMapperApplier(
        backfillSparseComplementaryProducts: Boolean,
    ): ComplementaryProductsFromSameBrandMapperApplier = complementaryProductsMapperApplierFactory.create(
        data = ComplementaryProductsFromSameBrandMapperApplierData(
            sourceName = "TEST_SOURCE",
            retailer = getRecommenderRetailer(RETAILER_TOKEN),
            brandToken = BRAND_TOKEN,
            requestId = "request_id",
            backfillSparseComplementaryProducts = backfillSparseComplementaryProducts,
        ),
    )
}

private data class SwingRecommendation(
    val sourceProduct: Token<PRODUCT>,
    val recommendedProduct: Token<PRODUCT>,
    val score: Double,
) {
    fun toFileLine(): String = "$sourceProduct\t$recommendedProduct\t$score"
}

private fun List<SwingRecommendation>.takeRecommendations(n: Int): List<Token<PRODUCT>> {
    return this.map { it.recommendedProduct }.reversed().take(n)
}

private fun getRecommenderRetailer(retailerToken: Token<RETAILER>): RecommenderRetailer {
    return RecommenderRetailer(
        token = retailerToken,
        name = "Test",
        identityConfirmed = true,
        country = Country.USA,
        lastOrderAt = DateTime(),
        activeCartToken = null,
        bestAddress = null,
        isOnlineOnly = false,
        isSocialSeller = false,
        isReseller = true,
        stateForInsider = null,
        latestMembershipVersion = null,
        latestMembershipState = null,
        latestMembershipFreeShippingAll = false,
        createdAt = DateTime(),
        isFaireEmployeeRetailer = false,
    )
}
