package com.faire.catalogs.replication

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.replicated.queries.PreorderSyncClassifiedProductOptionQueries
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.shop_integration.preorder_sync.PreorderClassificationStatus
import com.faire.shop_integration.preorder_sync.createPreorderSyncClassifiedProductOption
import com.faire.shop_integration.preorder_sync.updatePreorderSyncClassifiedProductOption
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

private const val SOURCE_ID = 42L
private const val SOURCE_VERSION = 3L

@MiskTest(startService = true)
@TagProductArea(ProductArea.PREORDERS)
internal class PreorderSyncClassifiedProductOptionEventConsumerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    private val productToken = Token.generate<PRODUCT>()
    private val productOptionToken = Token.generate<PRODUCT_OPTION>()

    @Test
    fun `a classified option is replicated with the source id and tokens`() {
        serviceEventFixture.createPreorderSyncClassifiedProductOption(
            productToken = productToken,
            productOptionToken = productOptionToken,
            id = SOURCE_ID,
        )

        assertThat(replicatedRows()).containsExactly(
            ReplicatedRow(id = SOURCE_ID, productToken = productToken, deleted = false),
        )
    }

    @Test
    fun `the time preorder fields were applied is replicated`() {
        serviceEventFixture.createPreorderSyncClassifiedProductOption(
            productToken = productToken,
            productOptionToken = productOptionToken,
            id = SOURCE_ID,
        )
        assertThat(replicatedAppliedToFaireProductAt()).isNull()
        val appliedToFaireProductAt = DateTime.parse("2026-12-07T15:00:00Z")

        serviceEventFixture.updatePreorderSyncClassifiedProductOption(productOptionToken) { event ->
            event.copy(appliedToFaireProductAt = appliedToFaireProductAt)
        }

        assertThat(replicatedAppliedToFaireProductAt()).isEqualTo(appliedToFaireProductAt)
    }

    @Test
    fun `the classification status is replicated and the deleted column is copied as sent`() {
        serviceEventFixture.createPreorderSyncClassifiedProductOption(
            productToken = productToken,
            productOptionToken = productOptionToken,
            id = SOURCE_ID,
            status = PreorderClassificationStatus.DETECTED_PREORDER,
        )

        serviceEventFixture.updatePreorderSyncClassifiedProductOption(productOptionToken) { event ->
            event.copy(status = PreorderClassificationStatus.PRODUCTS_UNMATCHED)
        }

        assertThat(replicatedStatusAndDeleted()).isEqualTo(PreorderClassificationStatus.PRODUCTS_UNMATCHED to false)
    }

    @Test
    fun `an event without a status gets one from its deleted flag`() {
        serviceEventFixture.createPreorderSyncClassifiedProductOption(
            productToken = productToken,
            productOptionToken = productOptionToken,
            id = SOURCE_ID,
        )
        assertThat(replicatedStatusAndDeleted()).isEqualTo(PreorderClassificationStatus.DETECTED_PREORDER to false)

        serviceEventFixture.updatePreorderSyncClassifiedProductOption(productOptionToken) { event ->
            event.copy(deleted = true)
        }

        assertThat(replicatedStatusAndDeleted())
            .isEqualTo(PreorderClassificationStatus.NOT_DETECTED_PREORDER to true)
    }

    @Test
    fun `an option sync no longer classifies is soft deleted on the same row`() {
        serviceEventFixture.createPreorderSyncClassifiedProductOption(
            productToken = productToken,
            productOptionToken = productOptionToken,
            id = SOURCE_ID,
        )
        serviceEventFixture.updatePreorderSyncClassifiedProductOption(productOptionToken) { event ->
            event.copy(deleted = true)
        }

        assertThat(replicatedRows()).containsExactly(
            ReplicatedRow(id = SOURCE_ID, productToken = productToken, deleted = true),
        )
    }

    @Test
    fun `an option classified again is undeleted`() {
        serviceEventFixture.createPreorderSyncClassifiedProductOption(
            productToken = productToken,
            productOptionToken = productOptionToken,
            id = SOURCE_ID,
            deleted = true,
        )
        serviceEventFixture.updatePreorderSyncClassifiedProductOption(productOptionToken) { event ->
            event.copy(deleted = false)
        }

        assertThat(replicatedRows()).containsExactly(
            ReplicatedRow(id = SOURCE_ID, productToken = productToken, deleted = false),
        )
    }

    @Test
    fun `an event older than the replicated row is ignored`() {
        serviceEventFixture.createPreorderSyncClassifiedProductOption(
            productToken = productToken,
            productOptionToken = productOptionToken,
            id = SOURCE_ID,
            version = SOURCE_VERSION,
        )
        serviceEventFixture.updatePreorderSyncClassifiedProductOption(productOptionToken) { event ->
            event.copy(version = SOURCE_VERSION - 1, deleted = true)
        }

        assertThat(replicatedRows()).containsExactly(
            ReplicatedRow(id = SOURCE_ID, productToken = productToken, deleted = false),
        )
    }

    private fun replicatedRows(): List<ReplicatedRow> {
        return transactor.callPrimaryReadOnly { session ->
            PreorderSyncClassifiedProductOptionQueries.findByProductOptionTokens(session, listOf(productOptionToken))
                .map { ReplicatedRow(id = it.id.longValue(), productToken = it.productToken, deleted = it.deleted) }
        }
    }

    private fun replicatedStatusAndDeleted(): Pair<PreorderClassificationStatus, Boolean> {
        return transactor.callPrimaryReadOnly { session ->
            PreorderSyncClassifiedProductOptionQueries.findByProductOptionTokens(session, listOf(productOptionToken))
                .single()
                .let { dbOption -> dbOption.status to dbOption.deleted }
        }
    }

    private fun replicatedAppliedToFaireProductAt(): DateTime? {
        return transactor.callPrimaryReadOnly { session ->
            PreorderSyncClassifiedProductOptionQueries.findByProductOptionTokens(session, listOf(productOptionToken))
                .single()
                .appliedToFaireProductAt
        }
    }

    private data class ReplicatedRow(val id: Long, val productToken: Token<PRODUCT>, val deleted: Boolean)
}
