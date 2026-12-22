package com.faire.layout.retailers.off_faire_match

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.env.Env
import com.faire.layout.TestSetupHelper
import com.faire.retailers.off_faire_match.OffFaireRootEntityTokenResolver
import com.faire.retailers.off_faire_match.RetailerDomainScrapingBlacklistDynamoDataProvider
import com.faire.vendor.amazon.dynamodb.DataSetDynamoEntry
import com.faire.vendor.amazon.dynamodb.DynamoDBSortKeyType
import com.faire.vendor.amazon.dynamodb.DynamoDBTableFactory
import com.faire.vendor.amazon.dynamodb.FaireDynamoDBClient
import com.faire.vendor.amazon.dynamodb.TableNamingSchema
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton
import okhttp3.HttpUrl.Companion.toHttpUrl

/**
 * contain helper methods to test retailer off-Faire match functionality.
 */
private val OFF_FAIRE_PRODUCT_EMBEDDING_MATCHING_ENTRY = DataSetDynamoEntry(
    tableName = "off_faire_product_embedding_matching",
    partitionKey = "root_entity_token",
    sortKey = "external_product_id",
    sortKeyType = DynamoDBSortKeyType.NUMBER,
    tableNamingSchema = TableNamingSchema.LEGACY,
)

private const val MATCHED_PRODUCTS = "matched_product_tokens"
private const val PRODUCT_SOURCE = "product_source"

@Singleton
class RetailerOffFaireMatchTestHelper @Inject internal constructor(
    private val testSetupHelper: TestSetupHelper,
    private val dynamoDBTableFactory: DynamoDBTableFactory,
    private val retailerDomainScrapingBlacklistDynamoDataProvider: RetailerDomainScrapingBlacklistDynamoDataProvider,
    private val dynamoDBClient: FaireDynamoDBClient,
    private val env: Env,
    private val gson: Gson,
) {
    fun setUpOffFaireProductMatchingRelatedDynamoTables() {
        setUpOffFaireProductEmbeddingMatchingDynamoTable()
        setUpRetailerDomainScrapingBlacklistDynamoTable()
    }

    fun blacklistRootDomainLabel(rootDomainLabel: String) {
        retailerDomainScrapingBlacklistDynamoDataProvider.addToBlacklist(rootDomainLabel)
    }

    private fun setUpRetailerDomainScrapingBlacklistDynamoTable() {
        val table = retailerDomainScrapingBlacklistDynamoDataProvider.getDynamoTable()
        if (!dynamoDBTableFactory.tableExists(table.tableName)) {
            dynamoDBTableFactory.createTable(
                tableName = table.tableName,
                key = table.getKeySchema(),
            )
        }
    }

    /**
     * Seeds the off_faire_product_embedding_matching table with vector-search matched products
     * for the given website host and returns the set of product tokens. Used to test the
     * vector-search PYMK path (getVectorSearchMatchedFaireProducts).
     * Uses the same write format as OffFaireProductEmbeddingMatchingDynamoDataProvider.recordMatching.
     */
    fun loadAndGetSimulatedVectorMatchedFaireProductTokens(
        websiteUrl: String,
        numberOfProducts: Int = 5,
        numberOfBrands: Int = 1,
    ): Set<Token<PRODUCT>> {
        val productsPerBrand = numberOfProducts / numberOfBrands.coerceAtLeast(1)
        val remainder = numberOfProducts % numberOfBrands.coerceAtLeast(1)
        val allProductTokens = mutableListOf<Token<PRODUCT>>()

        repeat(numberOfBrands) { brandIndex ->
            val brand = testSetupHelper.createBrand(name = "Vector Match Brand $brandIndex")
            val count = productsPerBrand + if (brandIndex < remainder) 1 else 0
            val productTokens = List(count) {
                testSetupHelper.createProductForBrand(brandToken = brand.token).token
            }
            allProductTokens.addAll(productTokens)
        }
        seedVectorSearchResults(websiteUrl = websiteUrl, productTokens = allProductTokens)
        return allProductTokens.toSet()
    }

    fun seedVectorSearchResults(
        websiteUrl: String,
        productTokens: List<Token<PRODUCT>>,
    ) {
        setUpOffFaireProductEmbeddingMatchingDynamoTable()

        // off_faire_product_embedding_matching is keyed by the registrable (top private) domain, the
        // same token getMatchedProductTokens resolves to when reading, so a `www.` host collapses to
        // the bare domain (e.g. www.example.com -> example.com).
        val rootEntityToken = OffFaireRootEntityTokenResolver.resolveRootEntityTokenForHost(websiteUrl.toHttpUrl().host)
        val tableName = OFF_FAIRE_PRODUCT_EMBEDDING_MATCHING_ENTRY.getTableName(env)
        val entries = productTokens.mapIndexed { index, productToken ->
            val externalProductId = (index + 1).toLong()
            val key = OFF_FAIRE_PRODUCT_EMBEDDING_MATCHING_ENTRY.getDynamoDBKey(
                partitionValue = rootEntityToken,
                sortValue = externalProductId,
            )
            val attributes = mapOf<String, Any?>(
                MATCHED_PRODUCTS to gson.toJson(listOf(mapOf("id" to productToken.id))),
                PRODUCT_SOURCE to gson.toJson("SHOPIFY"),
            )
            key to attributes
        }.toMap()
        dynamoDBClient.batchPutItemsParallel(tableName = tableName, entries = entries)
    }

    private fun setUpOffFaireProductEmbeddingMatchingDynamoTable() {
        val tableName = OFF_FAIRE_PRODUCT_EMBEDDING_MATCHING_ENTRY.getTableName(env)
        if (!dynamoDBTableFactory.tableExists(tableName)) {
            dynamoDBTableFactory.createTable(
                tableName = tableName,
                key = OFF_FAIRE_PRODUCT_EMBEDDING_MATCHING_ENTRY.getKeySchema(),
            )
        }
    }
}
