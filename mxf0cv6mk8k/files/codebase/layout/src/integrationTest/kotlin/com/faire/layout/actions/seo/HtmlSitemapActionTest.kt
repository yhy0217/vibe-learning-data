package com.faire.layout.actions.seo

import com.faire.common.Token
import com.faire.common.TokenType.GOOGLE_STORE_TYPE
import com.faire.core.event.TestEventBus
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.logged_out_store_type_page.GoogleStoreTypeSlugResolver
import com.faire.layout.users.AnonymousUserTester
import com.faire.retailers.style_quiz.GoogleStoreTypeEvent
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SEO)
internal class HtmlSitemapActionTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var slugResolver: GoogleStoreTypeSlugResolver

    private lateinit var anonymousUserTester: AnonymousUserTester

    @BeforeEach
    fun setUp() {
        anonymousUserTester = anonymousUserTesterFactory.create()
        slugResolver.invalidate()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `returns all active store types`() {
        publishStoreType(googleStoreType = "Coffee Shop")
        publishStoreType(googleStoreType = "Gift shop")
        publishStoreType(googleStoreType = "Inactive Shop", active = false)

        val response = anonymousUserTester.getStoreTypes()
        assertThat(response.storeTypes).hasSize(2)
        with(response.storeTypes[0]) {
            assertThat(slug).isEqualTo("coffee-shop")
            assertThat(displayName).isEqualTo("Coffee Shop")
        }
        with(response.storeTypes[1]) {
            assertThat(slug).isEqualTo("gift-shop")
            assertThat(displayName).isEqualTo("Gift shop")
        }
    }

    private fun publishStoreType(
        googleStoreType: String,
        active: Boolean = true,
        token: Token<GOOGLE_STORE_TYPE> = Token.generate(),
    ) {
        eventBus.simulatePublish(
            GoogleStoreTypeEvent(
                version = 1L,
                token = token,
                googleStoreType = googleStoreType,
                googleStoreTypePluralForm = null,
                active = active,
                activeInContinents = listOf("NA"),
                globalRetailerCount = 100L,
            ),
        )
    }
}
