package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.persistence.DbTaxonomyTypeAttributeRelevance.TaxonomyTypeAttributeRelevanceId
import com.faire.layout.persistence.DbTaxonomyTypeAttributeRelevanceTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.taxonomy.TaxonomyAttributeRelevance
import com.faire.taxonomy.TaxonomyTypeAttributeRelevanceEvent
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class TaxonomyTypeAttributeRelevanceEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var taxonomyTypeToken: Token<TAXONOMY_TYPE>
    private lateinit var taxonomyAttributeToken: Token<TAXONOMY_ATTRIBUTE>

    @BeforeEach
    fun setup() {
        taxonomyTypeToken = Token.generate()
        taxonomyAttributeToken = Token.generate()
    }

    @Test
    fun `replicates a taxonomy type attribute relevance from an event`() {
        eventBus.simulatePublish(
            TaxonomyTypeAttributeRelevanceEvent(
                version = 1L,
                taxonomyTypeToken = taxonomyTypeToken,
                taxonomyAttributeToken = taxonomyAttributeToken,
                relevance = TaxonomyAttributeRelevance.HIGH,
                isDeleted = false,
            ),
        )

        val relevance = findRelevance()!!
        assertThat(relevance.cid)
            .isEqualTo(TaxonomyTypeAttributeRelevanceId(taxonomyTypeToken, taxonomyAttributeToken))
        with(relevance) {
            assertThat(this.relevance).isEqualTo(TaxonomyAttributeRelevance.HIGH)
            assertThat(isDeleted).isFalse()
            assertThat(sourceVersion).isEqualTo(1L)
        }
    }

    @Test
    fun `updates existing relevance when a newer event arrives`() {
        eventBus.simulatePublish(
            TaxonomyTypeAttributeRelevanceEvent(
                version = 1L,
                taxonomyTypeToken = taxonomyTypeToken,
                taxonomyAttributeToken = taxonomyAttributeToken,
                relevance = TaxonomyAttributeRelevance.HIGH,
                isDeleted = false,
            ),
        )

        eventBus.simulatePublish(
            TaxonomyTypeAttributeRelevanceEvent(
                version = 2L,
                taxonomyTypeToken = taxonomyTypeToken,
                taxonomyAttributeToken = taxonomyAttributeToken,
                relevance = TaxonomyAttributeRelevance.LOW,
                isDeleted = true,
            ),
        )

        val relevance = findRelevance()!!
        with(relevance) {
            assertThat(this.relevance).isEqualTo(TaxonomyAttributeRelevance.LOW)
            assertThat(isDeleted).isTrue()
            assertThat(sourceVersion).isEqualTo(2L)
        }
    }

    @Test
    fun `ignores an older event for an existing relevance`() {
        eventBus.simulatePublish(
            TaxonomyTypeAttributeRelevanceEvent(
                version = 2L,
                taxonomyTypeToken = taxonomyTypeToken,
                taxonomyAttributeToken = taxonomyAttributeToken,
                relevance = TaxonomyAttributeRelevance.LOW,
                isDeleted = false,
            ),
        )

        eventBus.simulatePublish(
            TaxonomyTypeAttributeRelevanceEvent(
                version = 1L,
                taxonomyTypeToken = taxonomyTypeToken,
                taxonomyAttributeToken = taxonomyAttributeToken,
                relevance = TaxonomyAttributeRelevance.HIGH,
                isDeleted = false,
            ),
        )

        val relevance = findRelevance()!!
        with(relevance) {
            assertThat(this.relevance).isEqualTo(TaxonomyAttributeRelevance.LOW)
            assertThat(sourceVersion).isEqualTo(2L)
        }
    }

    private fun findRelevance() = transactor.callReplicaReadOnly { session ->
        session.createYawnCriteria(DbTaxonomyTypeAttributeRelevanceTable) { relevance ->
            addEq(relevance.cid.taxonomyTypeToken, taxonomyTypeToken)
            addEq(relevance.cid.taxonomyAttributeToken, taxonomyAttributeToken)
        }.uniqueResult()
    }
}
