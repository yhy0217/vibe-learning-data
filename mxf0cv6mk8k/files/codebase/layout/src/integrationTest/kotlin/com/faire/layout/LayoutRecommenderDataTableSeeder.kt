package com.faire.layout

import com.faire.layout_compiler.ComponentRecommenderDataDynamoProvider
import com.faire.vendor.amazon.dynamodb.DynamoDBKeySchema
import com.faire.vendor.amazon.dynamodb.DynamoDBTableFactory
import com.faire.vendor.amazon.dynamodb.recreateTable
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.junit.jupiter.api.extension.BeforeEachCallback
import org.junit.jupiter.api.extension.ExtensionContext

/**
 * Ensures the layout recommender data DynamoDB table exists for integration tests.
 */
@Singleton
internal class LayoutRecommenderDataTableSeeder @Inject constructor(
    private val dynamoDBTableFactory: DynamoDBTableFactory,
) : BeforeEachCallback {
    override fun beforeEach(context: ExtensionContext) {
        val recommenderDataTableName =
            "layout.${ComponentRecommenderDataDynamoProvider.RECOMMENDER_DATA_TABLE_NAME}"

        dynamoDBTableFactory.recreateTable(
            tableName = recommenderDataTableName,
            key = DynamoDBKeySchema(
                partitionKeyName = ComponentRecommenderDataDynamoProvider.RECOMMENDER_DATA_PARTITION_KEY,
            ),
        )
    }
}
