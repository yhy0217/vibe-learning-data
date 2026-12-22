package com.faire.catalogs.events

import com.faire.catalogs.product_listing_quality.DbListingQualityMigratingReplicatedEntity
import com.faire.catalogs.product_listing_quality.ListingQualityRecommendationSourceOfTruthChecker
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
import com.faire.product_listing_quality.ProductListingQualityRecommendationCreationSource
import com.faire.product_listing_quality.ProductListingQualityRecommendationCreationSource.OFFLINE
import com.faire.product_listing_quality.ProductListingQualityRecommendationCreationSource.REAL_TIME
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.Type.HERO_IMAGE_AUTO_CROP
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.Type.TITLE
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class ListingQualityMigratingEntityOwnershipCheckerTest {

    private lateinit var listingQualityRecommendationSourceOfTruthChecker: ListingQualityRecommendationSourceOfTruthChecker
    private lateinit var checker: ListingQualityMigratingEntityOwnershipChecker

    @BeforeEach
    fun setup() {
        listingQualityRecommendationSourceOfTruthChecker = mockk(relaxed = true)
        checker = ListingQualityMigratingEntityOwnershipChecker(listingQualityRecommendationSourceOfTruthChecker)
    }

    @Test
    fun `isSourceForEntity returns IS_SOURCE when current service is source of truth`() {
        val brandToken = Token.generate<BRAND>()
        val entity = TestListingQualityEntity(
            brandToken = brandToken,
            recommendationType = HERO_IMAGE_AUTO_CROP,
            creationSource = REAL_TIME,
        )

        every {
            listingQualityRecommendationSourceOfTruthChecker.isSourceOfTruth(
                brandToken = brandToken,
                recommendationType = HERO_IMAGE_AUTO_CROP,
                recommendationCreationSource = REAL_TIME,
            )
        } returns true

        assertThat(checker.isSourceForEntity(entity)).isEqualTo(Result.IS_SOURCE)
    }

    @Test
    fun `isSourceForEntity returns NOT_SOURCE when current service is not source of truth`() {
        val brandToken = Token.generate<BRAND>()
        val entity = TestListingQualityEntity(
            brandToken = brandToken,
            recommendationType = TITLE,
            creationSource = OFFLINE,
        )

        every {
            listingQualityRecommendationSourceOfTruthChecker.isSourceOfTruth(
                brandToken = brandToken,
                recommendationType = TITLE,
                recommendationCreationSource = OFFLINE,
            )
        } returns false

        assertThat(checker.isSourceForEntity(entity)).isEqualTo(Result.NOT_SOURCE)
    }

    @Test
    fun `isSourceForEntity returns CANNOT_DETERMINE for non-listing-quality entity`() {
        assertThat(checker.isSourceForEntity(TestNonListingQualityEntity()))
            .isEqualTo(Result.CANNOT_DETERMINE)
    }

    private class TestListingQualityEntity(
        override val brandToken: Token<BRAND>,
        override val recommendationType: ProductListingQualityRecommendation.Type,
        override val creationSource: ProductListingQualityRecommendationCreationSource,
    ) : DbListingQualityMigratingReplicatedEntity<TestVersionedEntityEvent> {
        override lateinit var id: Id<TestListingQualityEntity>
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

    private class TestNonListingQualityEntity : DbMigratingReplicatedEntity<TestVersionedEntityEvent> {
        override lateinit var id: Id<TestNonListingQualityEntity>
        override var sourceVersion: Long = 1L

        @Transient
        override var wasReplicated: Boolean = false

        override fun sync(event: TestVersionedEntityEvent) = Unit
        override fun initialize(session: WriteSession, event: TestVersionedEntityEvent) = Unit
    }
}
