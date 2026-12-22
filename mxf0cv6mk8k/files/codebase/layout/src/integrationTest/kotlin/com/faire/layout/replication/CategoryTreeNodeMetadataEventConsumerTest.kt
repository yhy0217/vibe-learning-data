package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType.CATEGORY_TREE_NODE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.DbCategoryTreeNodeMetadataTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.CategoryTreeNodeMetadata.CategoryGroup
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.NAVIGATION_INFRASTRUCTURE)
@MiskTest(startService = true)
internal class CategoryTreeNodeMetadataEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `syncing category tree node metadata works correctly`() {
        val categoryTreeNodeToken = Token.generate<CATEGORY_TREE_NODE>()
        testSetupHelper.createCategoryTreeNodeMetadata(
            categoryTreeNodeToken = categoryTreeNodeToken,
            categoryGroup = CategoryGroup.FOOD_AND_BEVERAGE,
            isAlcoholCategory = true,
        )
        transactor.callReplicaReadOnly { session ->
            val dbCategoryTreeNodeMetadata = session.createYawnCriteria(DbCategoryTreeNodeMetadataTable) { row ->
                addEq(row.categoryTreeNodeToken, categoryTreeNodeToken)
            }.uniqueResult()!!
            assertThat(dbCategoryTreeNodeMetadata.categoryGroup).isEqualTo(CategoryGroup.FOOD_AND_BEVERAGE)
            assertThat(dbCategoryTreeNodeMetadata.isAlcoholCategory).isTrue()
        }
    }
}
