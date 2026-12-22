package com.faire.layout.actions.seo

import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.useragent.UserAgent
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.seo.SEOMetaDataResponse
import com.faire.layout.users.AnonymousUserTester
import com.faire.proto.data.Image
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SEO)
internal class SeoFaireDirectMetadataActionTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    lateinit var testSetupHelper: TestSetupHelper

    lateinit var anonymousUserTester: AnonymousUserTester

    @BeforeEach
    fun setUp() {
        anonymousUserTester = anonymousUserTesterFactory.create()
    }

    @Test
    fun `invalid alias returns empty response`() {
        val response = anonymousUserTester.getFaireDirectMetaData("invalid-alias")

        assertThat(response).isEqualTo(SEOMetaDataResponse())
    }

    @Test
    fun `inactive brand returns empty response`() {
        val brand = testSetupHelper.createBrand(name = "Inactive", tokenAlias = "inactive", active = false)
        testSetupHelper.updateBrand(brand.token) { event -> event.copy(forceEnableFaireDirect = true) }
        testSetupHelper.createBrandSubdomain(brand.token, "inactive")

        assertThat(anonymousUserTester.getFaireDirectMetaData("inactive")).isEqualTo(SEOMetaDataResponse())
    }

    @Test
    fun `faire direct metadata returns noindex and open graph for valid brand`() {
        val brand = testSetupHelper.createBrand(
            name = "Coffee",
            tokenAlias = "coffee",
            squaredImage = Image(
                token = Token.generate<IMAGE>().id,
                url = "https://cdn.faire.com/fastly/squared.jpg",
            ),
        )
        testSetupHelper.updateBrand(brand.token) { event ->
            event.copy(
                description = "Sub Domain Description",
                forceEnableFaireDirect = true,
            )
        }
        testSetupHelper.createBrandSubdomain(brand.token, "coffee")

        anonymousUserTester.withRequestInformationOverride(
            userAgent = UserAgent.from("GoogleBot"),
        ) {
            val response = anonymousUserTester.getFaireDirectMetaData("coffee")

            with(response.robotMetaTag!!) {
                assertThat(index).isFalse()
                assertThat(follow).isTrue()
            }
            assertThat(response.alternate?.canonical).isEqualTo("https://www.faire.com/brand/${brand.token.id}")
            with(response.openGraphMetaData!!) {
                assertThat(url).isEqualTo("https://www.faire.com/direct/coffee")
                assertThat(description).isEqualTo("Sub Domain Description")
                assertThat(title).isEqualTo("Coffee Wholesale via Faire")
                assertThat(openGraphMetaDataImage.first().url)
                    .isEqualTo("https://cdn.faire.com/fastly/squared.jpg?width=1200&height=630&fit=bounds&format=jpg")
            }
        }
    }
}
