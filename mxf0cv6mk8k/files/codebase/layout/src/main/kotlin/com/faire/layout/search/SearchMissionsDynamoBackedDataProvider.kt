package com.faire.layout.search

import com.amazonaws.services.dynamodbv2.document.ItemUtils
import com.amazonaws.services.dynamodbv2.model.AttributeValue
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.mapToSet
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.CurrentUser
import com.faire.localization.LocaleKey
import com.faire.localization.uppercaseFirstLetterForLocale
import com.faire.vendor.amazon.dynamodb.DataSetDynamoEntry
import com.faire.vendor.amazon.dynamodb.DynamoBackedDataProvider
import com.faire.vendor.amazon.dynamodb.DynamoBackedDataProvider.PartitionKeySortKey.PartitionKeyNullSortKey
import com.faire.vendor.amazon.dynamodb.DynamoDBItem
import com.faire.vendor.amazon.dynamodb.TableNamingSchema
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

private val SEARCH_MISSIONS_DYNAMO_ENTRY = DataSetDynamoEntry(
    tableName = "search_missions",
    partitionKey = "retailer_token",
    tableNamingSchema = TableNamingSchema.LEGACY,
)
private const val MISSIONS_COLUMN = "missions"
private const val MAX_MISSION_QUERIES = 5

private val logger = Logger.getLogger(ProductArea.SEARCH)

@Singleton
@TagProductArea(ProductArea.SEARCH)
internal class SearchMissionsDynamoBackedDataProvider @Inject constructor(
    @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
) : DynamoBackedDataProvider<Token<RETAILER>, List<SearchMissionsDynamoBackedDataProvider.SearchMission>>(
    SEARCH_MISSIONS_DYNAMO_ENTRY,
) {

    override fun getPartitionAndSortKey(key: Token<RETAILER>): PartitionKeySortKey {
        return PartitionKeyNullSortKey(partitionKey = key.id)
    }

    override fun convertFromDynamoDBItem(item: DynamoDBItem): List<SearchMission>? {
        val raw = item.getRaw(MISSIONS_COLUMN) ?: return null
        return try {
            parseNativeList(raw as? List<*> ?: return listOf())
        } catch (e: Exception) {
            logger.warn(
                throwable = e,
                message = "Failed to parse missions from DynamoDB.",
            )
            listOf()
        }
    }

    override fun convertToDynamoDBAttributes(value: List<SearchMission>): Map<String, Any> {
        return mapOf(
            MISSIONS_COLUMN to value.map { mission ->
                mapOf(
                    "mission_token" to mission.missionToken,
                    "mission_summary" to mission.missionSummary,
                    "product_token" to mission.productToken,
                    "basis_queries" to mission.basisQueries,
                    "new_queries" to mission.newQueries,
                )
            },
        )
    }

    fun getMissions(retailerToken: Token<RETAILER>): List<SearchMission> {
        val rawMissions = get(listOf(retailerToken))[retailerToken] ?: listOf()
        val deduped = rawMissions.distinctBy { it.missionToken }
        if (deduped.size < rawMissions.size) {
            logger.error(
                "Dynamo returned duplicate mission tokens for retailer; dropping duplicates",
                metadata = mapOf(
                    "retailerToken" to retailerToken.toString(),
                    "rawCount" to rawMissions.size.toString(),
                    "dedupedCount" to deduped.size.toString(),
                    "missionTokens" to rawMissions.map { it.missionToken }.toString(),
                ),
            )
        }
        val localeKey = localeKeyProvider.get()
        return deduped.map { mission ->
            val newQueries = if (mission.newQueries.size > MAX_MISSION_QUERIES) {
                logger.error(
                    "Mission ${mission.missionToken} has ${mission.newQueries.size} queries, exceeding max of $MAX_MISSION_QUERIES",
                )
                mission.newQueries.take(MAX_MISSION_QUERIES)
            } else {
                mission.newQueries
            }
            mission.copy(
                missionSummary = mission.missionSummary.uppercaseFirstLetterForLocale(localeKey),
                newQueries = newQueries,
            )
        }
    }

    fun getMission(retailerToken: Token<RETAILER>, missionToken: String): SearchMission? {
        return getMissions(retailerToken).find { it.missionToken == missionToken }
    }

    fun invalidateCache(retailerToken: Token<RETAILER>) {
        invalidate(retailerToken)
    }

    data class SearchMission(
        val missionToken: String,
        val missionSummary: String,
        val productToken: String,
        val basisQueries: List<String>,
        val newQueries: List<String>,
    )

    companion object {
        internal fun parseMissionTokens(streamImage: Map<String, AttributeValue>?): Set<String> {
            val rawMissions = streamImage?.let { ItemUtils.toSimpleMapValue<Any>(it)[MISSIONS_COLUMN] as? List<*> }
            return parseNativeList(rawMissions.orEmpty()).mapToSet { it.missionToken }
        }

        internal fun parseNativeList(list: List<*>): List<SearchMission> {
            return list.mapNotNull { element ->
                val map = element as? Map<*, *> ?: return@mapNotNull null
                SearchMission(
                    missionToken = map["mission_token"] as? String ?: return@mapNotNull null,
                    missionSummary = map["mission_summary"] as? String ?: return@mapNotNull null,
                    productToken = map["product_token"] as? String ?: "",
                    basisQueries = (map["basis_queries"] as? List<*>)?.filterIsInstance<String>() ?: listOf(),
                    newQueries = (map["new_queries"] as? List<*>)?.filterIsInstance<String>() ?: listOf(),
                )
            }
        }
    }
}
