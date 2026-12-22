package com.faire.catalogs.taxonomy

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyTypeAttributeValueTable
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE_VALUE
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.products.taxonomy.createTaxonomyAttribute
import com.faire.products.taxonomy.createTaxonomyAttributeValue
import com.faire.products.taxonomy.createTaxonomyType
import com.faire.products.taxonomy.createTaxonomyTypeAttributeValue
import com.faire.taxonomy.TaxonomyTypeAttributeValueEvent
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class TaxonomyTypeAttributeValueEventConsumerTest {
    @MiskTestModule
    val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var eventBus: TestEventBus

    @Test
    fun `syncing taxonomy type attribute value mapping works`() {
        val expectedTaxonomyType = serviceEventFixture.createTaxonomyType(name = "Taxonomy")
        val expectedTaxonomyAttribute = serviceEventFixture.createTaxonomyAttribute("Attribute")
        val expectedTaxonomyAttributeValue = serviceEventFixture.createTaxonomyAttributeValue(
            attributeToken = expectedTaxonomyAttribute.token,
            value = "Value",
        )
        serviceEventFixture.createTaxonomyTypeAttributeValue(
            version = 1L,
            taxonomyTypeToken = expectedTaxonomyType.token,
            taxonomyAttributeToken = expectedTaxonomyAttribute.token,
            taxonomyAttributeValueToken = expectedTaxonomyAttributeValue.token,
            deleted = false,
        )

        transactor.callPrimaryReadOnly { session ->
            val mapping = session.withoutIndexChecking {
                session.createYawnCriteria(DbCatalogTaxonomyTypeAttributeValueTable).uniqueResult()!!
            }
            with(mapping) {
                assertThat(sourceVersion).isEqualTo(1)
                assertThat(version).isEqualTo(0L)
                assertThat(taxonomyType?.token).isEqualTo(expectedTaxonomyType.token)
                assertThat(taxonomyAttribute?.token).isEqualTo(expectedTaxonomyAttribute.token)
                assertThat(taxonomyAttributeValue!!.token).isEqualTo(expectedTaxonomyAttributeValue.token)
                assertThat(deleted).isFalse()
            }
        }

        serviceEventFixture.createTaxonomyTypeAttributeValue(
            version = 2L,
            taxonomyTypeToken = expectedTaxonomyType.token,
            taxonomyAttributeToken = expectedTaxonomyAttribute.token,
            taxonomyAttributeValueToken = expectedTaxonomyAttributeValue.token,
            deleted = true,
        )

        transactor.callPrimaryReadOnly { session ->
            val mapping = session.withoutIndexChecking {
                session.createYawnCriteria(DbCatalogTaxonomyTypeAttributeValueTable).uniqueResult()!!
            }
            with(mapping) {
                assertThat(sourceVersion).isEqualTo(2L)
                assertThat(version).isEqualTo(1)
                assertThat(taxonomyType?.token).isEqualTo(expectedTaxonomyType.token)
                assertThat(taxonomyAttribute?.token).isEqualTo(expectedTaxonomyAttribute.token)
                assertThat(taxonomyAttributeValue!!.token).isEqualTo(expectedTaxonomyAttributeValue.token)
                assertThat(deleted).isTrue()
            }
        }
    }

    @Test
    fun `syncing taxonomy type attribute without value`() {
        val expectedTaxonomyType = serviceEventFixture.createTaxonomyType(name = "Taxonomy")
        val expectedTaxonomyAttribute = serviceEventFixture.createTaxonomyAttribute("Attribute")

        eventBus.simulatePublish(
            TaxonomyTypeAttributeValueEvent(
                version = 1L,
                taxonomyTypeToken = expectedTaxonomyType.token,
                taxonomyAttributeToken = expectedTaxonomyAttribute.token,
                taxonomyAttributeValueToken = null,
                deleted = false,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val mapping = session.withoutIndexChecking {
                session.createYawnCriteria(DbCatalogTaxonomyTypeAttributeValueTable).uniqueResult()!!
            }
            with(mapping) {
                assertThat(sourceVersion).isEqualTo(1)
                assertThat(version).isEqualTo(0L)
                assertThat(taxonomyType?.token).isEqualTo(expectedTaxonomyType.token)
                assertThat(taxonomyAttribute?.token).isEqualTo(expectedTaxonomyAttribute.token)
                assertThat(taxonomyAttributeValue?.token).isNull()
                assertThat(deleted).isFalse()
            }
        }
    }

    @Test
    fun `syncing taxonomy type attribute value works even if dependent entities are missing`() {
        val expectedTaxonomyTypeToken = "tt_test".toToken<TAXONOMY_TYPE>()
        val expectedTaxonomyAttributeToken = "ta_test".toToken<TAXONOMY_ATTRIBUTE>()
        val expectedTaxonomyAttributeValueToken = "tv_test".toToken<TAXONOMY_ATTRIBUTE_VALUE>()
        eventBus.simulatePublish(
            TaxonomyTypeAttributeValueEvent(
                version = 1L,
                taxonomyTypeToken = expectedTaxonomyTypeToken,
                taxonomyAttributeToken = expectedTaxonomyAttributeToken,
                taxonomyAttributeValueToken = expectedTaxonomyAttributeValueToken,
                deleted = false,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val mapping = session.withoutIndexChecking {
                session.createYawnCriteria(DbCatalogTaxonomyTypeAttributeValueTable).uniqueResult()!!
            }
            with(mapping) {
                assertThat(sourceVersion).isEqualTo(1)
                assertThat(version).isEqualTo(0L)
                assertThat(taxonomyTypeToken).isEqualTo(expectedTaxonomyTypeToken)
                assertThat(taxonomyType).isNull()
                assertThat(taxonomyAttributeToken).isEqualTo(expectedTaxonomyAttributeToken)
                assertThat(taxonomyAttribute).isNull()
                assertThat(taxonomyAttributeValueToken).isEqualTo(expectedTaxonomyAttributeValueToken)
                assertThat(taxonomyAttributeValue).isNull()
                assertThat(deleted).isFalse()
            }
        }
    }
}
