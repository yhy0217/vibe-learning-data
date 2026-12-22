package com.faire.catalogs.persistence.pricing_parity

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.CatalogMispricingResolutionReason
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.DbCatalogMispricingResolutionFeedback
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.DbCatalogMispricingResolutionFeedbackTable
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class DbCatalogMispricingResolutionFeedbackTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var feedbackFactory: DbCatalogMispricingResolutionFeedback.Factory

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setup() {
        brand = brandBuilderProvider.get().build()
    }

    @Test
    fun `create persists feedback with token brand user and optional reasons`() {
        val userToken = brand.ownerUserToken!!
        val saved = transactor.callPrimary { session ->
            feedbackFactory.create(
                session = session,
                brandToken = brand.token,
                userToken = userToken,
                reasons = listOf(CatalogMispricingResolutionReason.DETECTED_WEBSITE_PRICES_NOT_ACCURATE),
                textReason = "Prices were outdated on my site",
                productUrl = "https://x",
            )
        }

        assertThat(saved.token).isNotNull()
        assertThat(saved.brandToken).isEqualTo(brand.token)
        assertThat(saved.userToken).isEqualTo(userToken)
        assertThat(saved.reasons!!.single()).isEqualTo(CatalogMispricingResolutionReason.DETECTED_WEBSITE_PRICES_NOT_ACCURATE)
        assertThat(saved.textReason).isEqualTo("Prices were outdated on my site")
        assertThat(saved.productUrl).isEqualTo("https://x")

        transactor.callPrimaryReadOnly { session ->
            val loaded = session.createYawnCriteria(DbCatalogMispricingResolutionFeedbackTable) { mispricingResolutionFeedback ->
                addEq(mispricingResolutionFeedback.token, saved.token)
            }.uniqueResult()!!
            assertThat(loaded.token).isEqualTo(saved.token)
            assertThat(loaded.brandToken).isEqualTo(brand.token)
            assertThat(loaded.userToken).isEqualTo(userToken)
            assertThat(loaded.reasons).isEqualTo(saved.reasons)
            assertThat(loaded.textReason).isEqualTo(saved.textReason)
            assertThat(loaded.productUrl).isEqualTo("https://x")
        }
    }
}
