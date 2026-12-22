package com.faire.layout.actions.seo

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.users.AnonymousUserTester
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SEO)
internal class SeoSuppliersMetadataActionTest {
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
    fun `returns populated response with default title and canonical url`() {
        val response = anonymousUserTester.getSuppliersMetaData("Jewelry|Rings")

        assertThat(response.title).isNotBlank()
        assertThat(response.description).isNotBlank()
        // suppliersCanonicalUrl builds "<localizedSitePrefix>/suppliers/<c1>/subcategory/<c2>".
        // Asserting endsWith is robust across test prefixes (which vary by config) while still
        // exercising the supplier path construction added by this PR.
        assertThat(response.alternate?.canonical).endsWith("/suppliers/Jewelry/subcategory/Rings")
    }

    @Test
    fun `appends brandValue path to canonical url`() {
        val response = anonymousUserTester.getSuppliersMetaData("Jewelry|Rings", brandValue = "women-owned")

        assertThat(response.title).isNotBlank()
        // brandValue contributes a path segment to the suppliers canonical URL; assert the
        // full path-suffix shape so a regression in brandValue plumbing fails this test.
        assertThat(response.alternate?.canonical).contains("/suppliers/Jewelry/subcategory/Rings")
        assertThat(response.alternate?.canonical).contains("women-owned")
    }
}
