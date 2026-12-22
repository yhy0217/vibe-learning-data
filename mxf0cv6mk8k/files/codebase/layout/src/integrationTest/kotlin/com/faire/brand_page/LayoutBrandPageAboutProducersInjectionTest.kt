package com.faire.brand_page

import com.faire.brand.about.BrandAboutEnrichedVideosProducer
import com.faire.brand.about.BrandAboutInformationEntriesProducer
import com.faire.brand.about.BrandAboutVideoTokensProducer
import com.faire.brand.about.BrandAboutVideoViewCountsProducer
import com.faire.brand.about.BrandAboutVideosProducer
import com.faire.brand.about.BrandAboutViewedVideoTokensProducer
import com.faire.brand.about.BrandDescriptionProducer
import com.faire.brand.about.BrandViewAboutResponseProducer
import com.faire.brand.header.CanMessageBrandProducer
import com.faire.brand.shared.BrandSampleProgramProducer
import com.faire.brand.shared.HasPreviousOrdersProducer
import com.faire.brand.shared.IsShowroomBrandProducer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.google.inject.Injector
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import kotlin.reflect.KClass

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class LayoutBrandPageAboutProducersInjectionTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var injector: Injector

    @Test
    fun `the Layout injector constructs every shared producer of the about composite`() {
        assertConstructible(
            BrandAboutEnrichedVideosProducer::class,
            BrandAboutInformationEntriesProducer::class,
            BrandAboutVideoTokensProducer::class,
            BrandAboutVideoViewCountsProducer::class,
            BrandAboutVideosProducer::class,
            BrandAboutViewedVideoTokensProducer::class,
            BrandDescriptionProducer::class,
            BrandSampleProgramProducer::class,
            BrandViewAboutResponseProducer::class,
            CanMessageBrandProducer::class,
            HasPreviousOrdersProducer::class,
            IsShowroomBrandProducer::class,
        )
    }

    private fun assertConstructible(vararg types: KClass<*>) {
        val failures = types.mapNotNull { type ->
            runCatching { injector.getInstance(type.java) }.exceptionOrNull()?.let { type.simpleName to it.message }
        }

        assertThat(failures).isEmpty()
    }
}
