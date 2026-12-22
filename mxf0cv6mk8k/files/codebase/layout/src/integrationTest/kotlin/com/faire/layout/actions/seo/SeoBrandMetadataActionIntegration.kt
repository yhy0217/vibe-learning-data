package com.faire.layout.actions.seo

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.users.AnonymousUserTester
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.junit.jupiter.api.BeforeEach

/**
 * Integration scaffold for brand metadata SEO; not named `*Test.kt` because there are no `@Test`
 * methods yet (Bazel auto_expand would create a zero-test shard and fail `--fail-if-no-tests`).
 * Add a sibling `*Test.kt` when you have real tests, or move `@Test` methods here only after
 * renaming this file to end with `Test.kt`.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.SEO)
internal class SeoBrandMetadataActionIntegration {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    lateinit var anonymousUser: AnonymousUserTester

    @BeforeEach
    fun setUp() {
        anonymousUser = anonymousUserTesterFactory.create()
    }
}
