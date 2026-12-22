package com.faire.layout.homepage.page_generation

import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LayoutLocaleKeyRetrievalUtil
import com.faire.layout.LayoutServiceSetting.ENABLE_ACTIVE_RETAILER_HOMEPAGE_FORCE_GENERATION
import com.faire.layout.generation.HomepageLayoutCalculatorBackfillJob
import com.faire.layout.generation.MarketHomepageLayoutCalculatorJob
import com.faire.layout.persistence.DbRetailer
import com.faire.persistence.WriteSession
import com.faire.proto.data.LayoutElement
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlin.reflect.full.declaredMemberFunctions
import kotlin.reflect.jvm.isAccessible

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class LayoutActiveRetailerHomepageForceGeneratorTaskV2Test {
    private val settings = mockk<Settings>()
    private val jobPublisher = mockk<JobPublisher>()
    private val layoutLocaleKeyRetrievalUtil = mockk<LayoutLocaleKeyRetrievalUtil>()
    private val task = LayoutActiveRetailerHomepageForceGeneratorTaskV2(settings, jobPublisher, layoutLocaleKeyRetrievalUtil)
    private val session = mockk<WriteSession>(relaxed = true)
    private val retailer = mockk<DbRetailer>()

    private val retailerId = "rtest123"

    private val publishedJobs = mutableListOf<Any>()

    @BeforeEach
    fun setUp() {
        publishedJobs.clear()
        every { retailer.token } returns retailerId.toToken<RETAILER>()
        every { settings.get(ENABLE_ACTIVE_RETAILER_HOMEPAGE_FORCE_GENERATION) } returns true
        every { layoutLocaleKeyRetrievalUtil.getLocaleKeyFromOwnerUser(any()) } returns null
        every { jobPublisher.publish(any()) } answers {
            publishedJobs.add(invocation.args[0] as Any)
        }
    }

    private fun invokeBackfill(
        params: HomepageForceGeneratorParameters = HomepageForceGeneratorParameters(),
        dryRun: Boolean = false,
    ) {
        val backfillMethod = LayoutActiveRetailerHomepageForceGeneratorTaskV2::class
            .declaredMemberFunctions
            .single { it.name == "backfill" && it.parameters.size == 5 }
        backfillMethod.isAccessible = true
        backfillMethod.call(task, session, retailer, dryRun, params)
    }

    @Test
    fun `dry run does not publish`() {
        invokeBackfill(dryRun = true)
        assertThat(publishedJobs).isEmpty()
        verify(exactly = 0) { jobPublisher.publish(any()) }
    }

    @Test
    fun `skips publish when ENABLE_ACTIVE_RETAILER_HOMEPAGE_FORCE_GENERATION is off`() {
        every { settings.get(ENABLE_ACTIVE_RETAILER_HOMEPAGE_FORCE_GENERATION) } returns false
        invokeBackfill()
        assertThat(publishedJobs).isEmpty()
        verify(exactly = 0) { jobPublisher.publish(any()) }
    }

    @Test
    fun `publishes HomepageLayoutCalculatorBackfillJob when displayPage is null`() {
        invokeBackfill()
        assertThat(publishedJobs).hasSize(1)
        assertThat(publishedJobs.single()).isInstanceOf(HomepageLayoutCalculatorBackfillJob::class.java)
        val job = publishedJobs.single() as HomepageLayoutCalculatorBackfillJob
        assertThat(job.identifier).isEqualTo(retailerId)
        assertThat(job.localeKey).isNull()
    }

    @Test
    fun `publishes MarketHomepageLayoutCalculatorJob when displayPage is FAIRE_MARKET_HOMEPAGE_V2`() {
        invokeBackfill(
            params = HomepageForceGeneratorParameters(
                displayPageName = LayoutElement.DisplayPage.FAIRE_MARKET_HOMEPAGE_V2.name,
            ),
        )
        assertThat(publishedJobs).hasSize(1)
        assertThat(publishedJobs.single()).isInstanceOf(MarketHomepageLayoutCalculatorJob::class.java)
        val job = publishedJobs.single() as MarketHomepageLayoutCalculatorJob
        assertThat(job.identifier).isEqualTo(retailerId)
        assertThat(job.localeKey).isNull()
    }
}
