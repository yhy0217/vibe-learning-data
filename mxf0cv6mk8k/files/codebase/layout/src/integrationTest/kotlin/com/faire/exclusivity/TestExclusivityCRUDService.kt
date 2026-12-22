package com.faire.exclusivity

import com.faire.address.UberH3Index
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.EXCLUSIVITY_AGREEMENT
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.exclusivity_agreement.exclusivity_map.ExclusivityAgreementH3CellData
import com.faire.exclusivity_agreement.exclusivity_map.ExclusivityAgreementMapH3Cell
import com.faire.exclusivity_agreement.exclusivity_map.ExclusivityDynamoFetcher
import com.faire.vendor.amazon.dynamodb.DynamoDBKey
import com.faire.vendor.amazon.dynamodb.FaireDynamoDBClient
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.random.Random

private val logger = Logger.getLogger(ProductArea.EXCLUSIVITY)
private const val MAX_DYNAMO_UPDATE_RETRIES = 3
private const val RETRY_DELAY_MS = 1000

@Singleton
internal class TestExclusivityCRUDService @Inject constructor(
    private val dynamoDBClient: FaireDynamoDBClient,
    private val clock: Clock,
    private val exclusivityDynamoFetcher: ExclusivityDynamoFetcher,
) {
    fun addAgreementToNodes(
        originIndex: UberH3Index,
        brandToken: Token<BRAND>,
        agreementToken: Token<EXCLUSIVITY_AGREEMENT>,
        h3Indexes: List<UberH3Index>,
    ) {
        val existingCells = exclusivityDynamoFetcher.getCellsForIndexesIfExists(h3Indexes)
        for (h3Index in h3Indexes) {
            val existingCell = existingCells[h3Index]
            val cellContainsAgreementData = existingCell?.agreements?.any {
                it.brandToken == brandToken.id && it.exclusivityAgreementToken == agreementToken.id
            } == true
            if (cellContainsAgreementData) continue

            updateH3NodeWithRetries(
                originIndex = originIndex,
                updatingIndex = h3Index,
                brandToken = brandToken,
                agreementToken = agreementToken,
                hasExistingH3Data = existingCells[h3Index] != null,
            )
        }
    }

    fun removeAgreementFromNodes(
        brandToken: Token<BRAND>,
        agreementToken: Token<EXCLUSIVITY_AGREEMENT>,
        h3Indexes: List<UberH3Index>,
    ) {
        val existingCells = exclusivityDynamoFetcher.getCellsForIndexesIfExists(h3Indexes)
        for (h3Index in h3Indexes) {
            val existingCell = existingCells[h3Index]
            val cellContainsAgreementData = existingCell?.agreements?.any {
                it.brandToken == brandToken.id && it.exclusivityAgreementToken == agreementToken.id
            } == true
            if (!cellContainsAgreementData) continue

            removeFromH3NodeWithRetries(
                updatingIndex = h3Index,
                existingCell = existingCell,
                brandToken = brandToken,
                agreementToken = agreementToken,
            )
        }
    }

    private fun updateH3NodeWithRetries(
        originIndex: UberH3Index,
        updatingIndex: UberH3Index,
        brandToken: Token<BRAND>,
        agreementToken: Token<EXCLUSIVITY_AGREEMENT>,
        hasExistingH3Data: Boolean,
    ) {
        var hasExistingDynamoData = hasExistingH3Data
        val newAgreementData =
            ExclusivityAgreementH3CellData(brandToken.id, agreementToken.id, originIndex == updatingIndex)

        // retry in the case that we have concurrent modification on the same h3 cell or run into other dynamo issues
        for (attempt in 1..com.faire.exclusivity.MAX_DYNAMO_UPDATE_RETRIES) {
            try {
                updateH3Node(updatingIndex, newAgreementData, hasExistingDynamoData)
                return
            } catch (e: Exception) {
                if (attempt == MAX_DYNAMO_UPDATE_RETRIES) {
                    logger.error(
                        "Failed to update exclusivity agreement ${agreementToken.id} " +
                            "h3 node ${updatingIndex.h3Index}: investigation required",
                    )
                    throw e
                }

                // add jitter to the retry delay, similar to our SQL transaction retries
                val retryDelay = RETRY_DELAY_MS
                val randomDelayMs = retryDelay / 2 + Random.nextInt(0, retryDelay / 2)
                logger.warn(
                    e,
                    "Transaction failed attempt $attempt/${MAX_DYNAMO_UPDATE_RETRIES}, retrying in ${randomDelayMs}ms",
                )
                clock.sleep(randomDelayMs.toLong())

                hasExistingDynamoData = exclusivityDynamoFetcher
                    .getCellsForIndexesIfExists(listOf(updatingIndex))[updatingIndex] != null
            }
        }
    }

    /** Updates the dynamo entry:
     *   - if data previously existed in dynamo, append the new agreement to the existing list
     *   - if data did not previously exist in dynamo, create a new entry
     */
    private fun updateH3Node(
        h3Index: UberH3Index,
        exclusivityAgreementData: ExclusivityAgreementH3CellData,
        hasExistingDynamoData: Boolean,
    ) {
        val dynamoKey = exclusivityDynamoFetcher.dynamoTableEntry.getDynamoDBKey(h3Index.h3Index)

        if (hasExistingDynamoData) {
            appendAgreementToDynamoEntry(dynamoKey, exclusivityAgreementData)
        } else {
            createNewDynamoH3Cell(h3Index, exclusivityAgreementData, dynamoKey)
        }
    }

    private fun appendAgreementToDynamoEntry(
        dynamoKey: DynamoDBKey,
        exclusivityAgreementData: ExclusivityAgreementH3CellData,
    ) {
        val newAgreementAttribute = exclusivityAgreementData.toDynamoAttribute()

        // update by appending the new agreement to the existing list
        dynamoDBClient.updateItem(
            tableName = exclusivityDynamoFetcher.dynamoTableEntry.tableName,
            key = dynamoKey,
            attributes = mapOf(newAgreementAttribute.first to newAgreementAttribute.second),
        )
    }

    /**
     * Removes the agreement from the dynamo entry:
     *  - if the entry has no agreements remaining, delete the entry
     *  - if the entry has other agreements remaining, remove the agreement from the list
     */
    private fun removeFromH3NodeWithRetries(
        updatingIndex: UberH3Index,
        existingCell: ExclusivityAgreementMapH3Cell,
        brandToken: Token<BRAND>,
        agreementToken: Token<EXCLUSIVITY_AGREEMENT>,
    ) {
        // retry in the case that we have concurrent modification on the same h3 cell or run into other dynamo issues
        for (attempt in 1..MAX_DYNAMO_UPDATE_RETRIES) {
            try {
                removeFromH3Node(updatingIndex, existingCell, brandToken, agreementToken)
                return
            } catch (e: Exception) {
                if (attempt == MAX_DYNAMO_UPDATE_RETRIES) {
                    logger.error(
                        "Failed to remove exclusivity agreement ${agreementToken.id} " +
                            "h3 node ${updatingIndex.h3Index}: investigation required",
                    )
                    throw e
                }

                // add jitter to the retry delay, similar to our SQL transaction retries
                val retryDelay = RETRY_DELAY_MS
                val randomDelayMs = retryDelay / 2 + Random.nextInt(0, retryDelay / 2)
                logger.warn(
                    e,
                    "Transaction failed attempt $attempt/${MAX_DYNAMO_UPDATE_RETRIES}, retrying in ${randomDelayMs}ms",
                )
                clock.sleep(randomDelayMs.toLong())
            }
        }
    }

    private fun removeFromH3Node(
        updatingIndex: UberH3Index,
        existingCell: ExclusivityAgreementMapH3Cell,
        brandToken: Token<BRAND>,
        agreementToken: Token<EXCLUSIVITY_AGREEMENT>,
    ) {
        val newAgreements = existingCell.agreements.filter {
            it.brandToken != brandToken.id || it.exclusivityAgreementToken != agreementToken.id
        }
        if (newAgreements.isEmpty()) {
            dynamoDBClient.deleteItem(
                tableName = exclusivityDynamoFetcher.dynamoTableEntry.tableName,
                key = exclusivityDynamoFetcher.dynamoTableEntry.getDynamoDBKey(updatingIndex.h3Index),
            )
        } else {
            val newCell = ExclusivityAgreementMapH3Cell(updatingIndex, newAgreements)
            dynamoDBClient.putItem(
                tableName = exclusivityDynamoFetcher.dynamoTableEntry.tableName,
                key = exclusivityDynamoFetcher.dynamoTableEntry.getDynamoDBKey(updatingIndex.h3Index),
                attributes = newCell.getDynamoAttributes(),
            )
        }
    }

    // add a new entry to dynamo if no entry with the same h3Index exists
    private fun createNewDynamoH3Cell(
        h3Index: UberH3Index,
        exclusivityAgreementData: ExclusivityAgreementH3CellData,
        dynamoKey: DynamoDBKey,
    ) {
        val exclusivityH3Cell = ExclusivityAgreementMapH3Cell(h3Index, listOf(exclusivityAgreementData))
        dynamoDBClient.putItem(
            tableName = exclusivityDynamoFetcher.dynamoTableEntry.tableName,
            key = dynamoKey,
            attributes = exclusivityH3Cell.getDynamoAttributes(),
            conditionExpression = "attribute_not_exists(${dynamoKey.partition.first})",
            nameMap = null,
            valueMap = null,
        )
    }
}
