package com.faire.catalogs.persistence.replicated

import com.faire.catalogs.persistence.replicated.entities.DbCatalogBrandMilestone
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.UserMilestone.BrandMilestone.HAS_SEEN_PRODUCT_BASED_COLLECTIONS
import com.faire.users.BrandMilestoneEvent
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCTS_API)
internal class DbCatalogBrandMilestoneTest {

    @Test
    fun `sync assigns createdAt from event when createdAt is present`() {
        val entity = DbCatalogBrandMilestone()
        val brandToken = Token.generate<BRAND>()
        val eventCreatedAt = DateTime(2024, 6, 15, 10, 0, 0, DateTimeZone.UTC)
        val event = BrandMilestoneEvent(
            version = 1L,
            brandToken = brandToken,
            brandMilestone = HAS_SEEN_PRODUCT_BASED_COLLECTIONS,
            count = 1L,
            createdAt = eventCreatedAt,
        )

        entity.sync(event)

        assertThat(entity.createdAt).isEqualTo(eventCreatedAt)
    }

    @Test
    fun `sync does not overwrite createdAt when event createdAt is null`() {
        val entity = DbCatalogBrandMilestone()
        val brandToken = Token.generate<BRAND>()
        val firstCreatedAt = DateTime(2024, 6, 15, 10, 0, 0, DateTimeZone.UTC)
        val firstEvent = BrandMilestoneEvent(
            version = 1L,
            brandToken = brandToken,
            brandMilestone = HAS_SEEN_PRODUCT_BASED_COLLECTIONS,
            count = 1L,
            createdAt = firstCreatedAt,
        )
        entity.sync(firstEvent)

        val secondEvent = BrandMilestoneEvent(
            version = 2L,
            brandToken = brandToken,
            brandMilestone = HAS_SEEN_PRODUCT_BASED_COLLECTIONS,
            count = 2L,
            createdAt = null,
        )
        entity.sync(secondEvent)

        assertThat(entity.createdAt).isEqualTo(firstCreatedAt)
        assertThat(entity.count).isEqualTo(2L)
    }
}
