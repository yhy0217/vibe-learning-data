package com.faire.catalogs.product_listing_quality

import com.faire.api.isInstanceOf
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.events.ListingQualityMigratingEventsSourceProvider
import com.faire.core.env.ServiceName
import com.faire.core.event.MigratingEvent
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class CatalogsListingQualityMigratingEventsSourceProviderTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var listingQualityMigratingEventsSourceProvider: ListingQualityMigratingEventsSourceProvider

    private val nonProductListingQualityMigratingEvent = object : MigratingEvent {
        override fun shardingKey(): String = "key"
        override val emittingService: ServiceName? = null
    }

    @Test
    fun `when event is not a ListingQualityMigratingEvent, it throws an error`() {
        assertThatThrownBy {
            listingQualityMigratingEventsSourceProvider.isPublisherPrimary(nonProductListingQualityMigratingEvent)
        }
            .isInstanceOf<IllegalArgumentException>()
            .hasMessage("Event must be a ListingQualityMigratingEvent")
    }
}
