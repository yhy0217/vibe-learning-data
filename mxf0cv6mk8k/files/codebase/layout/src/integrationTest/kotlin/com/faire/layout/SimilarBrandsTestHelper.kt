package com.faire.layout

import com.faire.address.Country
import com.faire.address.RetailerRegions.EU_RETAILER_REGION
import com.faire.address.RetailerRegions.USA_RETAILER_REGION
import com.faire.brands.BrandEvent
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.runIfNotNull
import com.faire.core.money.moneyOf
import com.faire.data.provider.DataProviderTester
import com.faire.inference.features.TestFeatureStore
import com.faire.layout.ranking.brandpagebrandcarousel.FakeBrandPageBrandCarouselCandidateScorerFactory
import com.faire.proto.data.Brand
import com.faire.recommendations.data_providers.BrandTopPQSProvider
import com.faire.search.ranking.features.FeatureIdentifierUtil
import com.faire.search.ranking.features.FeaturesBuilder
import com.faire.search.ranking.features.store.DynamoDAXFeatureStoreConstants
import com.faire.search.ranking.features.toFeatureIdentifier
import com.faire.search.suggestions.BrandSimilarityWithCountryDataProvider
import com.faire.search.suggestions.CountrySimilarBrandsKey
import com.faire.vendor.amazon.dynamodb.DynamoDBKeySchema
import com.faire.vendor.amazon.dynamodb.DynamoDBTableFactory
import com.faire.vendor.amazon.dynamodb.recreateTable
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

@Singleton
internal class SimilarBrandsTestHelper @Inject constructor(
    private val brandPageBrandCarouselCandidateScorerFactory: FakeBrandPageBrandCarouselCandidateScorerFactory,
    private val dataProviderTester: DataProviderTester,
    private val brandSimilarityWithCountryDataProvider: BrandSimilarityWithCountryDataProvider,
    private val featureStore: TestFeatureStore,
    private val dynamoDBTableFactory: DynamoDBTableFactory,
    private val testSetupHelper: TestSetupHelper,
) {
    internal fun buildExpectedBrandsOnDynamo(
        targetBrandToken: Token<TokenType.BRAND>,
        buildLowMinimumBrands: Boolean? = null,
        similarScoreLimit: Int = 2,
        euScoreLimit: Int = 20,
    ): List<String?> {
        // MIN_TO_RETURN is 7, max final return is 20
        // get 3 from similarBrandScores, 2 from fraBrandScores, 15 from euBrandScores, regardless of score
        val similarBrandScores = (0..similarScoreLimit).map { buildBrand(buildLowMinimumBrands) to it + 50.0 }
        val fraBrandScores = (0..1).map { buildBrand(buildLowMinimumBrands) to it.toDouble() + 100.0 }
        val euBrandScores = (0..euScoreLimit).map { buildBrand(buildLowMinimumBrands) to it.toDouble() + 1.0 }

        val scores = (similarBrandScores + fraBrandScores + euBrandScores).associate { (brand, score) ->
            brand.token to score
        }
        brandPageBrandCarouselCandidateScorerFactory.scores = scores

        dataProviderTester.insertIntoDynamo(
            dataProvider = brandSimilarityWithCountryDataProvider,
            keyToValue = mapOf(
                CountrySimilarBrandsKey(targetBrandToken.id, "ALL") to similarBrandScores.map { it.first.token.id },
                CountrySimilarBrandsKey(targetBrandToken.id, "FRA") to fraBrandScores.map { it.first.token.id },
                CountrySimilarBrandsKey(targetBrandToken.id, "EU") to euBrandScores.map { it.first.token.id },
            ),
        )

        return (fraBrandScores.reversed() + similarBrandScores.reversed() + euBrandScores.take(15).reversed())
            .map { it.first.token.id }
    }

    internal fun buildExpectedBrandsForKNN(
        targetBrand: BrandEvent,
        minPQS: Double? = null,
        buildLowMinimumBrands: Boolean? = null,
    ): List<BrandEvent> {
        // 5 brands from FRA (same country) KNN
        val fraKNNBrandScores = (1..5).map { idx ->
            buildBrand(buildLowMinimumBrands, Country.FRA) to BrandScores(
                rankingScore = idx.toDouble() + 100.0,
                topPQS = idx.toDouble() / 10 + 0.1,
            )
        }
        // 10 brands from EU trade zone (same trade zone) KNN
        val euTradZoneKNNBrandScores = (1..10).map { idx ->
            buildBrand(buildLowMinimumBrands, Country.DEU) to BrandScores(
                rankingScore = idx.toDouble() + 1.0,
                topPQS = idx.toDouble() / 10 - 0.05,
            )
        }
        // 5 brands from EU fallback provided from Dynamo
        val fallBackEuBrandScores = (1..5).map {
            // we don't need to set top PQS for dynamo brands because they don't use KNN
            buildBrand(buildLowMinimumBrands, Country.FIN) to BrandScores(rankingScore = it.toDouble() + 50.0)
        }

        dataProviderTester.loadFromFileLines<BrandTopPQSProvider>(
            (fraKNNBrandScores + euTradZoneKNNBrandScores).map { brandScorePair ->
                "${brandScorePair.first.token}\t${brandScorePair.second.topPQS}"
            },
        )

        val features = (fraKNNBrandScores + euTradZoneKNNBrandScores).map { brandScorePair ->
            FeaturesBuilder.buildFeatures(
                brandScorePair.first.token.id,
                FeatureIdentifierUtil.TYPE_BRAND,
                mapOf(),
                mapOf(Pair("brand_multi_tower_embedding_v1", FloatArray(100) { 0.1f })),
            )
        } + FeaturesBuilder.buildFeatures(
            targetBrand.token.id,
            FeatureIdentifierUtil.TYPE_BRAND,
            mapOf(),
            mapOf(Pair("brand_multi_tower_embedding_v1", FloatArray(100) { 0.1f })),
        )

        dynamoDBTableFactory.recreateTable(
            tableName = DynamoDAXFeatureStoreConstants.ENUM_FEATURES_TABLE.tableName,
            key = DynamoDBKeySchema(FeaturesBuilder.IDENTIFIER),
        )

        featureStore.putFeaturesForTest(
            features.associateBy { it.toFeatureIdentifier()!! },
        )

        val rankingScores = (fraKNNBrandScores + euTradZoneKNNBrandScores + fallBackEuBrandScores)
            .associate { (brand, scores) ->
                brand.token to scores.rankingScore
            }
        brandPageBrandCarouselCandidateScorerFactory.scores = rankingScores

        dataProviderTester.insertIntoDynamo(
            dataProvider = brandSimilarityWithCountryDataProvider,
            keyToValue = mapOf(
                CountrySimilarBrandsKey(targetBrand.token.id, "EU") to fallBackEuBrandScores.map { it.first.token.id },
            ),
        )

        return (fraKNNBrandScores.reversed() + fallBackEuBrandScores.reversed() + euTradZoneKNNBrandScores.reversed())
            .runIfNotNull(minPQS) { minimumPQS ->
                filter { brandScorePair ->
                    val topPQS = brandScorePair.second.topPQS
                    topPQS == null || topPQS >= minimumPQS
                }
            }
            .map { it.first }
    }

    internal fun buildBrand(
        buildLowMinimumBrand: Boolean? = null,
        country: Country = Country.USA,
        updateBlock: ((BrandEvent) -> BrandEvent)? = null,
    ): BrandEvent {
        var brandEvent = testSetupHelper.createBrand(
            basedInCountry = country,
            minimums = if (buildLowMinimumBrand == true) {
                listOf(
                    Brand.Minimum(
                        retailerRegion = USA_RETAILER_REGION,
                        firstOrderMinimum = moneyOf(100_00, CurrencyUnit.USD),
                        reorderMinimum = moneyOf(50_00, CurrencyUnit.USD),
                    ),
                    Brand.Minimum(
                        retailerRegion = EU_RETAILER_REGION,
                        firstOrderMinimum = moneyOf(100_00, CurrencyUnit.EUR),
                        reorderMinimum = moneyOf(50_00, CurrencyUnit.EUR),
                    ),
                )
            } else if (buildLowMinimumBrand == false) {
                listOf(
                    Brand.Minimum(
                        retailerRegion = USA_RETAILER_REGION,
                        firstOrderMinimum = moneyOf(350_00, CurrencyUnit.USD),
                        reorderMinimum = moneyOf(220_00, CurrencyUnit.USD),
                    ),
                    Brand.Minimum(
                        retailerRegion = EU_RETAILER_REGION,
                        firstOrderMinimum = moneyOf(280_00, CurrencyUnit.EUR),
                        reorderMinimum = moneyOf(150_00, CurrencyUnit.EUR),
                    ),
                )
            } else {
                listOf()
            },
            firstOrderMinimumAmountCents = if (buildLowMinimumBrand == true) 80_00 else 280_00,
        )

        brandEvent = if (updateBlock != null) {
            updateBlock(brandEvent)
        } else {
            brandEvent
        }

        testSetupHelper.createProductForBrand(brandEvent.token)
        return brandEvent
    }

    private data class BrandScores(
        val rankingScore: Double,
        val topPQS: Double? = null,
    )
}
