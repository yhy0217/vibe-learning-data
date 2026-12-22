package com.faire.layout.actions.seo

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.seo.SEOMetaDataResponse
import com.faire.layout.users.AnonymousUserTester
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SEO)
internal class SeoGeneralMetadataActionTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    lateinit var anonymousUserTester: AnonymousUserTester

    @BeforeEach
    fun setUp() {
        anonymousUserTester = anonymousUserTesterFactory.create()
    }

    @Test
    fun `returns empty response`() {
        val response = anonymousUserTester.getGeneralMetadata("about")

        assertThat(response).isEqualTo(SEOMetaDataResponse())
    }

    @Test
    fun `returns empty response for nested path`() {
        val response = anonymousUserTester.getGeneralMetadata("help/faq/shipping")

        assertThat(response).isEqualTo(SEOMetaDataResponse())
    }
}
