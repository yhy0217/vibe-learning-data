package com.faire.catalogs.events

import com.faire.catalogs.product_listing_quality.DbListingQualityMigratingReplicatedEntity
import com.faire.catalogs.product_listing_quality.ListingQualityRecommendationSourceOfTruthChecker
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.event.PublishableEntity
import com.faire.core.event.VersionedEntityEvent
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.product_listing_quality.ProductListingQualityRecommendationCreationSource
import com.faire.product_listing_quality.ProductListingQualityRecommendationCreationSource.OFFLINE
import com.faire.product_listing_quality.ProductListingQualityRecommendationEvent
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.Type.TITLE
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import javax.persistence.Version

@TagProductArea(ProductArea.CATALOGS_MIGRATION)
internal class ListingQualityMigratingPublishableEntityPrePublishEventFilterTest {

    private lateinit var sourceOfTruthChecker: ListingQualityRecommendationSourceOfTruthChecker

    @BeforeEach
    fun setUp() {
        sourceOfTruthChecker = mockk<ListingQualityRecommendationSourceOfTruthChecker>(relaxed = true)
    }

    @Test
    fun `filter returns true if service is source of truth`() {
        every {
            sourceOfTruthChecker.isSourceOfTruth(
                any(),
                any(),
                any(),
            )
        } returns true

        val filter = ListingQualityMigratingPublishableEntityPrePublishEventFilter(sourceOfTruthChecker)
        val entity = TestListingQualityMigratingEntity(
            brandToken = "b_123".toToken(),
        )

        assertThat(filter.allowPublish(entity)).isTrue()
    }

    @Test
    fun `filter returns false if service is not source of truth`() {
        every {
            sourceOfTruthChecker.isSourceOfTruth(
                any(),
                any(),
                any(),
            )
        } returns false

        val filter = ListingQualityMigratingPublishableEntityPrePublishEventFilter(sourceOfTruthChecker)
        val entity = TestListingQualityMigratingEntity(
            brandToken = "b_123".toToken(),
        )

        assertThat(filter.allowPublish(entity)).isFalse()
    }

    @Test
    fun `filter returns true for non-DbListingQualityMigratingReplicatedEntity`() {
        every {
            sourceOfTruthChecker.isSourceOfTruth(
                any(),
                any(),
                any(),
            )
        } returns false

        val filter = ListingQualityMigratingPublishableEntityPrePublishEventFilter(sourceOfTruthChecker)
        val entity = TestPublishableEntity()

        assertThat(filter.allowPublish(entity)).isTrue()
    }

    @Test
    fun `filter returns true for entity that does not extend listing quality migrating interface`() {
        every {
            sourceOfTruthChecker.isSourceOfTruth(
                any(),
                any(),
                any(),
            )
        } returns false

        val filter = ListingQualityMigratingPublishableEntityPrePublishEventFilter(sourceOfTruthChecker)
        val entity = TestListingQualityMigratingEntityWithDifferentEvent(
            brandToken = "b_123".toToken(),
        )

        assertThat(filter.allowPublish(entity)).isTrue()
    }

    private class TestListingQualityMigratingEntity(
        override val brandToken: Token<BRAND>,
        override val creationSource: ProductListingQualityRecommendationCreationSource = OFFLINE,
        override val recommendationType: ProductListingQualityRecommendation.Type = TITLE,
    ) :
        DbListingQualityMigratingReplicatedEntity<ProductListingQualityRecommendationEvent> {

        @Version
        override val version: Long = 0L

        override var wasReplicated: Boolean = false

        override var sourceVersion: Long = 0L

        override lateinit var id: Id<TestListingQualityMigratingEntity>

        override fun sync(event: ProductListingQualityRecommendationEvent) {
            throw NotImplementedError()
        }

        override fun initialize(session: WriteSession, event: ProductListingQualityRecommendationEvent) {
            this.id = Id.generate()
        }

        override fun getEvent(wireAdapter: WireAdapter): ProductListingQualityRecommendationEvent {
            throw NotImplementedError()
        }
    }

    private class TestListingQualityMigratingEntityWithDifferentEvent(
        val brandToken: Token<BRAND>,
    ) : PublishableEntity<TestEvent> {

        @Version
        override val version: Long = 0L

        override fun getEvent(wireAdapter: WireAdapter): TestEvent {
            throw NotImplementedError()
        }
    }

    private class TestPublishableEntity : PublishableEntity<ProductListingQualityRecommendationEvent> {

        @Version
        override val version: Long = 0L

        override fun getEvent(wireAdapter: WireAdapter): ProductListingQualityRecommendationEvent {
            throw NotImplementedError()
        }
    }

    private class TestEvent : VersionedEntityEvent {
        override val version: Long = 0L
        override fun shardingKey(): String = "test"
    }
}
