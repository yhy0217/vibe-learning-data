package com.faire.layout.actions

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.generation.PriorityLayoutCalculatorV2Job
import com.faire.localization.LocaleKey
import com.faire.proto.data.GenerateLayoutElementRequest
import com.faire.proto.data.LayoutElement
import com.faire.proto.languages.Language
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class GeneratePageLayoutV3ActionLocaleTest {

    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var action: GeneratePageLayoutV3Action

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Test
    fun `seedMap set correctly when not using API`() {
        val locale = LocaleKey(country = null, language = Language.FRA)
        val retailerToken = Token.generate<RETAILER>()

        val userEvent = testSetupHelper.createUser(retailerToken = retailerToken, localeKey = locale)
        testSetupHelper.createRetailer(token = retailerToken, ownerTokens = listOf(userEvent.token))

        action.generatePageLayout(
            GenerateLayoutElementRequest(
                identifier = retailerToken.id,
                displayPage = LayoutElement.DisplayPage.HOMEPAGE,
                updateInApi = false,
            ),
        )

        val job = jobPublisher.mostRecentPublishedJob<PriorityLayoutCalculatorV2Job>()
        assertThat(job.localeKey).isEqualTo(locale)
    }

    @Test
    fun `localeKey is null when no user found for retailer`() {
        val retailerToken = Token.generate<RETAILER>()

        action.generatePageLayout(
            GenerateLayoutElementRequest(
                identifier = retailerToken.id,
                displayPage = LayoutElement.DisplayPage.HOMEPAGE,
                updateInApi = false,
            ),
        )

        val job = jobPublisher.mostRecentPublishedJob<PriorityLayoutCalculatorV2Job>()
        assertThat(job.localeKey).isNull()
    }
}
