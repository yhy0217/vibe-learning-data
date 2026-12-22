package com.faire.layout.homepage.page_generation

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.layout.TestLayoutAppModuleEuCentralRegion
import com.faire.layout.TestSetupHelper
import com.faire.layout.generation.PublishLayoutGenerationJobsRequestedEvent
import com.faire.localization.LocaleKey
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

@MiskTest(startService = true)
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class LayoutGenerationJobsRequestedEventConsumerEuRegionTest {
    @MiskTestModule
    val module = TestLayoutAppModuleEuCentralRegion()

    @Inject
    private lateinit var consumer: LayoutGenerationJobsRequestedEventConsumer

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    enum class EuCountry(val country: Country) {
        GERMANY(Country.DEU),
        FRANCE(Country.FRA),
        ITALY(Country.ITA),
        SPAIN(Country.ESP),
        NETHERLANDS(Country.NLD),
        GREAT_BRITAIN(Country.GBR),
        NORWAY(Country.NOR), // FAIRELY_EUROPEAN_REGION, not EU member
        SWITZERLAND(Country.CHE), // FAIRELY_EUROPEAN_REGION, not EU member
    }

    @ParameterizedTest
    @EnumSource(EuCountry::class)
    fun `publishes job for EU country retailer in EU region`(euCountry: EuCountry) {
        val retailerToken = testSetupHelper.createRetailer(country = euCountry.country).token

        consumer.consume(
            PublishLayoutGenerationJobsRequestedEvent(
                retailerToken = retailerToken,
                localeKey = LocaleKey.ENGLISH.toLocaleId(),
            ),
        )

        assertThat(jobPublisher.publishedJobs<LayoutGenerationJobsRequestedJob>())
            .`as`("expected job to be published for ${euCountry.country}")
            .hasSize(1)
    }

    enum class NonEuCountry(val country: Country) {
        USA(Country.USA),
        CANADA(Country.CAN),
        AUSTRALIA(Country.AUS),
    }

    @ParameterizedTest
    @EnumSource(NonEuCountry::class)
    fun `does not publish job for non-EU country retailer in EU region`(nonEuCountry: NonEuCountry) {
        val retailerToken = testSetupHelper.createRetailer(country = nonEuCountry.country).token

        consumer.consume(
            PublishLayoutGenerationJobsRequestedEvent(
                retailerToken = retailerToken,
                localeKey = LocaleKey.ENGLISH.toLocaleId(),
            ),
        )

        assertThat(jobPublisher.publishedJobs<LayoutGenerationJobsRequestedJob>())
            .`as`("expected no job for ${nonEuCountry.country}")
            .isEmpty()
    }

    @Test
    fun `does not publish job for unknown retailer in EU region`() {
        val unknownRetailerToken = Token.generate<RETAILER>()

        consumer.consume(
            PublishLayoutGenerationJobsRequestedEvent(
                retailerToken = unknownRetailerToken,
                localeKey = LocaleKey.ENGLISH.toLocaleId(),
            ),
        )

        assertThat(jobPublisher.publishedJobs<LayoutGenerationJobsRequestedJob>()).isEmpty()
    }
}
