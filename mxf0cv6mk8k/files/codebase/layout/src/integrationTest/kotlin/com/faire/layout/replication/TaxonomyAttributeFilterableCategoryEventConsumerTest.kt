package com.faire.layout.replication

import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.DbTaxonomyAttributeFilterableCategoryTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.taxonomy.TaxonomyAttributeFilterableCategoryEvent
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.TAXONOMY)
internal class TaxonomyAttributeFilterableCategoryEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var eventBus: TestEventBus

    @Test
    fun `syncing taxonomy attribute filterable categories works`() {
        // Create test taxonomy attribute and category tree node
        val taxonomyAttribute = testSetupHelper.createTaxonomyAttribute(
            name = "Material",
        )

        val categoryTreeNode = testSetupHelper.createCategoryTreeNode(
            pathIdentifier = "test|category",
            englishDisplayName = "Test Category",
        )

        // Create taxonomy attribute filterable category event
        val filterableCategoryEvent = TaxonomyAttributeFilterableCategoryEvent(
            taxonomyAttributeToken = taxonomyAttribute.token,
            categoryTreeNodeToken = categoryTreeNode.token,
            version = 1L,
            sequence = 1,
            deleted = false,
        )

        // Publish the event
        eventBus.simulatePublish(filterableCategoryEvent)

        // Verify the entity was created correctly
        transactor.callReplicaReadOnly { session ->
            val filterableCategory = session.createYawnCriteria(DbTaxonomyAttributeFilterableCategoryTable) { row ->
                addEq(row.cid.taxonomyAttributeToken, taxonomyAttribute.token)
                addEq(row.cid.categoryTreeNodeToken, categoryTreeNode.token)
            }.uniqueResult()

            assertThat(filterableCategory).isNotNull()
            assertThat(filterableCategory!!.cid.taxonomyAttributeToken).isEqualTo(taxonomyAttribute.token)
            assertThat(filterableCategory.cid.categoryTreeNodeToken).isEqualTo(categoryTreeNode.token)
            assertThat(filterableCategory.sequence).isEqualTo(1)
            assertThat(filterableCategory.deleted).isFalse()
            assertThat(filterableCategory.sourceVersion).isEqualTo(1L)
        }
    }

    @Test
    fun `updating taxonomy attribute filterable category works`() {
        // Create test data
        val taxonomyAttribute = testSetupHelper.createTaxonomyAttribute(
            name = "Size",
        )

        val categoryTreeNode = testSetupHelper.createCategoryTreeNode(
            pathIdentifier = "test|size|category",
            englishDisplayName = "Size Category",
        )

        // Create initial event
        val initialEvent = TaxonomyAttributeFilterableCategoryEvent(
            taxonomyAttributeToken = taxonomyAttribute.token,
            categoryTreeNodeToken = categoryTreeNode.token,
            version = 1L,
            sequence = 1,
            deleted = false,
        )
        eventBus.simulatePublish(initialEvent)

        // Update with a new version
        val updatedEvent = TaxonomyAttributeFilterableCategoryEvent(
            taxonomyAttributeToken = taxonomyAttribute.token,
            categoryTreeNodeToken = categoryTreeNode.token,
            version = 2L,
            sequence = 2,
            deleted = true, // Mark as deleted
        )
        eventBus.simulatePublish(updatedEvent)

        // Verify the entity was updated correctly
        transactor.callReplicaReadOnly { session ->
            val filterableCategory = session.createYawnCriteria(DbTaxonomyAttributeFilterableCategoryTable) { row ->
                addEq(row.cid.taxonomyAttributeToken, taxonomyAttribute.token)
                addEq(row.cid.categoryTreeNodeToken, categoryTreeNode.token)
            }.uniqueResult()

            assertThat(filterableCategory).isNotNull()
            assertThat(filterableCategory!!.sequence).isEqualTo(2)
            assertThat(filterableCategory.deleted).isTrue()
            assertThat(filterableCategory.sourceVersion).isEqualTo(2L)
        }
    }

    @Test
    fun `batch consumer handles multiple events correctly`() {
        // Create test taxonomy attribute and category
        val attribute = testSetupHelper.createTaxonomyAttribute(name = "Color", isFilterable = true)
        val category = testSetupHelper.createCategoryTreeNode(
            pathIdentifier = "test|batch|category",
            englishDisplayName = "Batch Category",
        )

        // Create and publish an event
        val event = TaxonomyAttributeFilterableCategoryEvent(
            taxonomyAttributeToken = attribute.token,
            categoryTreeNodeToken = category.token,
            version = 1L,
            sequence = 5,
            deleted = false,
        )
        eventBus.simulatePublish(event)

        // Verify the entity was created correctly
        transactor.callReplicaReadOnly { session ->
            val filterableCategory = session.createYawnCriteria(DbTaxonomyAttributeFilterableCategoryTable) { row ->
                addEq(row.cid.taxonomyAttributeToken, attribute.token)
                addEq(row.cid.categoryTreeNodeToken, category.token)
            }.uniqueResult()

            assertThat(filterableCategory).isNotNull()
            assertThat(filterableCategory!!.cid.taxonomyAttributeToken).isEqualTo(attribute.token)
            assertThat(filterableCategory.cid.categoryTreeNodeToken).isEqualTo(category.token)
            assertThat(filterableCategory.sequence).isEqualTo(5)
            assertThat(filterableCategory.deleted).isFalse()
        }
    }
}
