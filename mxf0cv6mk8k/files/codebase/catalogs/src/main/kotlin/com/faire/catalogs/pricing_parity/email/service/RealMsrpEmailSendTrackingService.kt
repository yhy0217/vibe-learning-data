package com.faire.catalogs.pricing_parity.email.service

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.env.Env
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.vendor.amazon.dynamodb.DynamoDBItem
import com.faire.vendor.amazon.dynamodb.DynamoDBKey
import com.faire.vendor.amazon.dynamodb.FaireDynamoDBClient
import com.faire.vendor.amazon.dynamodb.FaireDynamoDBClient.Companion.MAX_BATCH_OPERATION_LIMIT
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import software.amazon.awssdk.services.dynamodb.model.AttributeValue

@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class RealMsrpEmailSendTrackingService @Inject constructor(
    private val dynamoDBClient: FaireDynamoDBClient,
    env: Env,
) : MsrpEmailSendTrackingService {

    private val tableName = MsrpEmailSendsTableDef.entry.getTableName(env)

    override fun stampSend(brandToken: Token<BRAND>, emailType: MsrpEmailType, sentAt: DateTime) {
        val attribute = emailType.attributeName
        dynamoDBClient.updateItem(
            tableName = tableName,
            key = keyFor(brandToken),
            updateExpression = "SET $attribute = list_append(:sentAt, if_not_exists($attribute, :empty))",
            expressionAttributeValues = mapOf(
                ":sentAt" to AttributeValue.builder().l(epochMillisValue(sentAt)).build(),
                ":empty" to AttributeValue.builder().l(listOf<AttributeValue>()).build(),
            ),
        )
    }

    override fun getLastSentAt(brandToken: Token<BRAND>, emailType: MsrpEmailType): DateTime? {
        val item = dynamoDBClient.getItem(tableName, keyFor(brandToken), isConsistentRead = true) ?: return null
        val mostRecentMillis = item.sendMillis(emailType).maxOrNull() ?: return null
        return DateTime(mostRecentMillis, DateTimeZone.UTC)
    }

    override fun getLastSentAtByBrand(
        brandTokens: Set<Token<BRAND>>,
        emailType: MsrpEmailType,
    ): Map<Token<BRAND>, DateTime> {
        return buildMap {
            forEachSendHistory(brandTokens, emailType) { brandToken, sendMillis ->
                val mostRecentMillis = sendMillis.maxOrNull() ?: return@forEachSendHistory
                put(brandToken, DateTime(mostRecentMillis, DateTimeZone.UTC))
            }
        }
    }

    override fun findBrandTokensSentBetween(
        brandTokens: Set<Token<BRAND>>,
        emailType: MsrpEmailType,
        startInclusive: DateTime,
        endExclusive: DateTime,
    ): Set<Token<BRAND>> {
        val startMillis = startInclusive.millis
        val endMillis = endExclusive.millis
        return buildSet {
            forEachSendHistory(brandTokens, emailType) { brandToken, sendMillis ->
                if (sendMillis.any { it in startMillis until endMillis }) {
                    add(brandToken)
                }
            }
        }
    }

    override fun getSentInfoByBrand(
        brandTokens: Set<Token<BRAND>>,
        emailTypes: Set<MsrpEmailType>,
    ): Map<Token<BRAND>, EmailSentInfo> {
        if (emailTypes.isEmpty()) {
            return mapOf()
        }
        return buildMap {
            for ((brandToken, item) in fetchItemsByBrand(brandTokens, emailTypes.map { it.attributeName })) {
                val sentMillisByType = emailTypes.associateWith { item.sendMillis(it) }.filterValues { it.isNotEmpty() }
                if (sentMillisByType.isNotEmpty()) {
                    put(brandToken, EmailSentInfo(sentMillisByType))
                }
            }
        }
    }

    /**
     * Reads [emailType]'s send history for [brandTokens] and invokes [action] for each brand that has one.
     */
    private fun forEachSendHistory(
        brandTokens: Set<Token<BRAND>>,
        emailType: MsrpEmailType,
        action: (Token<BRAND>, List<Long>) -> Unit,
    ) {
        for ((brandToken, item) in fetchItemsByBrand(brandTokens, listOf(emailType.attributeName))) {
            val sendMillis = item.sendMillis(emailType)
            if (sendMillis.isNotEmpty()) {
                action(brandToken, sendMillis)
            }
        }
    }

    /** Batch-fetches [attributesToGet] for [brandTokens], chunked to respect DynamoDB's batch size limit. */
    private fun fetchItemsByBrand(
        brandTokens: Set<Token<BRAND>>,
        attributesToGet: List<String>,
    ): Map<Token<BRAND>, DynamoDBItem> {
        if (brandTokens.isEmpty()) {
            return mapOf()
        }
        return buildMap {
            for (chunk in brandTokens.chunked(MAX_BATCH_OPERATION_LIMIT)) {
                val items = dynamoDBClient.batchGetItem(
                    tableName = tableName,
                    keys = chunk.map { keyFor(it) },
                    attributesToGet = attributesToGet,
                    isConsistentRead = true,
                )
                for ((key, item) in items) {
                    put(key.partition.second.toToken(), item)
                }
            }
        }
    }

    private fun DynamoDBItem.sendMillis(emailType: MsrpEmailType): List<Long> {
        val sends = get<List<*>>(emailType.attributeName) ?: return listOf()
        return sends.filterIsInstance<Number>().map { it.toLong() }
    }

    private fun keyFor(brandToken: Token<BRAND>): DynamoDBKey {
        return DynamoDBKey(partition = MsrpEmailSendsTableDef.primaryKey.name to brandToken.id)
    }

    private fun epochMillisValue(sentAt: DateTime): AttributeValue {
        return AttributeValue.builder().n(sentAt.millis.toString()).build()
    }
}
