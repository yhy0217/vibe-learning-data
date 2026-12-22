package com.faire.catalogs.events

import com.faire.catalogs.bulk_products.BulkProductsServiceSourceChecker
import com.faire.catalogs.bulk_products.DbBulkProductsMigratingReplicatedEntity
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.cache.WireAdapter
import com.faire.core.event.DbMigratingReplicatedEntity
import com.faire.core.event.VersionedEntityEvent
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.multi_services.MigratingEntityOwnershipChecker.Result
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BulkProductsMigratingEntityOwnershipCheckerTest {

    private lateinit var bulkProductsServiceSourceChecker: BulkProductsServiceSourceChecker
    private lateinit var checker: BulkProductsMigratingEntityOwnershipChecker

    @BeforeEach
    fun setup() {
        bulkProductsServiceSourceChecker = mockk(relaxed = true)
        checker = BulkProductsMigratingEntityOwnershipChecker(bulkProductsServiceSourceChecker)
    }

    @Test
    fun `isSourceForEntity returns IS_SOURCE when current service is source of truth`() {
        val brandToken = Token.generate<BRAND>()
        val entity = TestBulkProductsMigratingReplicatedEntity(brandToken = brandToken)

        every { bulkProductsServiceSourceChecker.isSourceForBrand(brandToken) } returns true

        assertThat(checker.isSourceForEntity(entity)).isEqualTo(Result.IS_SOURCE)
    }

    @Test
    fun `isSourceForEntity returns NOT_SOURCE when current service is not source of truth`() {
        val brandToken = Token.generate<BRAND>()
        val entity = TestBulkProductsMigratingReplicatedEntity(brandToken = brandToken)

        every { bulkProductsServiceSourceChecker.isSourceForBrand(brandToken) } returns false

        assertThat(checker.isSourceForEntity(entity)).isEqualTo(Result.NOT_SOURCE)
    }

    @Test
    fun `isSourceForEntity returns CANNOT_DETERMINE for non-bulk-products entity`() {
        assertThat(checker.isSourceForEntity(TestNonBulkProductsEntity()))
            .isEqualTo(Result.CANNOT_DETERMINE)
    }

    private class TestBulkProductsMigratingReplicatedEntity(
        override val brandToken: Token<BRAND>,
    ) : DbBulkProductsMigratingReplicatedEntity<TestVersionedEntityEvent> {
        override lateinit var id: Id<TestBulkProductsMigratingReplicatedEntity>
        override var version: Long = 1L
        override var sourceVersion: Long = 1L

        @Transient
        override var wasReplicated: Boolean = false

        override fun sync(event: TestVersionedEntityEvent) = Unit
        override fun initialize(session: WriteSession, event: TestVersionedEntityEvent) {
            this.id = Id.generate()
        }

        override fun getEvent(wireAdapter: WireAdapter): TestVersionedEntityEvent = TestVersionedEntityEvent()
    }

    private class TestVersionedEntityEvent : VersionedEntityEvent {
        override val version: Long = 1L
        override fun shardingKey(): String = "test-shard-key"
    }

    private class TestNonBulkProductsEntity : DbMigratingReplicatedEntity<TestVersionedEntityEvent> {
        override lateinit var id: Id<TestNonBulkProductsEntity>
        override var sourceVersion: Long = 1L

        @Transient
        override var wasReplicated: Boolean = false

        override fun sync(event: TestVersionedEntityEvent) = Unit
        override fun initialize(session: WriteSession, event: TestVersionedEntityEvent) = Unit
    }
}
