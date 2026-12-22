package com.faire.catalogs.product_listing_quality

import com.faire.catalogs.ListingQualityMigratingEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.events.ListingQualityMigratingEventsSourceProvider
import com.faire.common.mapToSet
import com.faire.core.event.MigratingEvent
import com.faire.core.event.MultiSourceEventSourceProvider
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.reflect.reflections.reflectFaireSubTypesOf
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import kotlin.reflect.KClass

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class ListingQualityMigratingEventsSourceProviderBindingTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var eventSourceProviders: Map<KClass<out MigratingEvent>, MultiSourceEventSourceProvider>

    @Test
    fun `it binds all ListingQualityMigratingEvent to ListingQualityMigratingEventsSourceProvider`() {
        val allListingQualityMigratingEventTypes = reflectFaireSubTypesOf<ListingQualityMigratingEvent>()
            .asSequence()
            .filterNot { it.name.contains("Test") } // ignore test implementations
            .mapToSet { it.kotlin }

        assertThat(allListingQualityMigratingEventTypes).allSatisfy { eventType ->
            assertThat(eventSourceProviders[eventType])
                .`as` {
                    "Must bind all ${ListingQualityMigratingEvent::class.simpleName}, add:\n\n" +
                        """
                        install(object : ServiceEventsModule() {
                            override fun configure() {
                                bindListingQualityRecommendationEvents(
                                    ${eventType.simpleName}::class,
                                )
                            }
                        })
                        """.trimIndent()
                }
                .isInstanceOf(ListingQualityMigratingEventsSourceProvider::class.java)
        }
    }
}
