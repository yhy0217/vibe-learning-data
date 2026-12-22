package com.faire.shipping.guaranteed_dtf.service

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.env.Env
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.core.vendor.amazon.s3.S3Buckets
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.persistence.Transactor
import com.faire.shipments.shipping_profile.BrandShippingPreferenceQueries
import com.faire.shipments.shipping_profile.DbBrandShippingPreference
import com.faire.shipments.shipping_profile.DbBrandShippingPreference.ShippingFeesTerms.DEFAULT_SHIPPING_FEES_TERMS
import com.faire.shipments.shipping_profile.DbBrandShippingPreference.ShippingFeesTerms.UPFRONT_DUTIES_TAXES_FEES
import com.faire.shipping.TestShippingAppModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.atomic.AtomicInteger

@TagProductArea(ProductArea.DUTIES)
@MiskTest(startService = true)
internal class GuaranteedDtfBrandEligibilityServiceTest {
    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var eligibilityService: GuaranteedDtfBrandEligibilityService

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandShippingPreferenceFactory: DbBrandShippingPreference.Factory

    @Inject
    private lateinit var s3Client: S3Client

    @Inject
    private lateinit var env: Env

    @Inject
    private lateinit var clock: Clock

    private val brandTokenCounter = AtomicInteger(0)

    private lateinit var brandWithNonUpfrontDtf1: Token<BRAND>
    private lateinit var brandWithNonUpfrontDtf2: Token<BRAND>
    private lateinit var brandWithUpfrontDtf1: Token<BRAND>
    private lateinit var brandWithUpfrontDtf2: Token<BRAND>

    @BeforeEach
    fun setup() {
        brandWithNonUpfrontDtf1 = createBrandWithShippingTerms(DEFAULT_SHIPPING_FEES_TERMS)
        brandWithNonUpfrontDtf2 = createBrandWithShippingTerms(DEFAULT_SHIPPING_FEES_TERMS)
        brandWithUpfrontDtf1 = createBrandWithShippingTerms(UPFRONT_DUTIES_TAXES_FEES)
        brandWithUpfrontDtf2 = createBrandWithShippingTerms(UPFRONT_DUTIES_TAXES_FEES)
    }

    @Test
    fun `updates eligible brands to upfront DTF`() {
        val (bucketName, fileName) = uploadCsv(
            Pair(brandWithNonUpfrontDtf1, true),
            Pair(brandWithNonUpfrontDtf2, true),
        )

        processEligibilityFile(bucketName, fileName)

        transactor.callPrimaryReadOnly { session ->
            val pref1 = BrandShippingPreferenceQueries.getBrandShippingPreferenceForBrand(session, brandWithNonUpfrontDtf1)
            val pref2 = BrandShippingPreferenceQueries.getBrandShippingPreferenceForBrand(session, brandWithNonUpfrontDtf2)
            assertThat(pref1!!.defaultShippingFeesTerms).isEqualTo(UPFRONT_DUTIES_TAXES_FEES)
            assertThat(pref2!!.defaultShippingFeesTerms).isEqualTo(UPFRONT_DUTIES_TAXES_FEES)
        }
    }

    @Test
    fun `updates ineligible brands to non-upfront DTF`() {
        val (bucketName, fileName) = uploadCsv(
            Pair(brandWithUpfrontDtf1, false),
            Pair(brandWithUpfrontDtf2, false),
        )

        processEligibilityFile(bucketName, fileName)

        transactor.callPrimaryReadOnly { session ->
            val pref1 = BrandShippingPreferenceQueries.getBrandShippingPreferenceForBrand(session, brandWithUpfrontDtf1)
            val pref2 = BrandShippingPreferenceQueries.getBrandShippingPreferenceForBrand(session, brandWithUpfrontDtf2)
            assertThat(pref1!!.defaultShippingFeesTerms).isEqualTo(DEFAULT_SHIPPING_FEES_TERMS)
            assertThat(pref2!!.defaultShippingFeesTerms).isEqualTo(DEFAULT_SHIPPING_FEES_TERMS)
        }
    }

    @Test
    fun `handles mixed eligibility updates`() {
        val (bucketName, fileName) = uploadCsv(
            Pair(brandWithNonUpfrontDtf1, true),
            Pair(brandWithNonUpfrontDtf2, true),
            Pair(brandWithUpfrontDtf1, false),
            Pair(brandWithUpfrontDtf2, false),
        )

        processEligibilityFile(bucketName, fileName)

        transactor.callPrimaryReadOnly { session ->
            val pref1 = BrandShippingPreferenceQueries.getBrandShippingPreferenceForBrand(session, brandWithNonUpfrontDtf1)
            val pref2 = BrandShippingPreferenceQueries.getBrandShippingPreferenceForBrand(session, brandWithNonUpfrontDtf2)
            val pref3 = BrandShippingPreferenceQueries.getBrandShippingPreferenceForBrand(session, brandWithUpfrontDtf1)
            val pref4 = BrandShippingPreferenceQueries.getBrandShippingPreferenceForBrand(session, brandWithUpfrontDtf2)
            assertThat(pref1!!.defaultShippingFeesTerms).isEqualTo(UPFRONT_DUTIES_TAXES_FEES)
            assertThat(pref2!!.defaultShippingFeesTerms).isEqualTo(UPFRONT_DUTIES_TAXES_FEES)
            assertThat(pref3!!.defaultShippingFeesTerms).isEqualTo(DEFAULT_SHIPPING_FEES_TERMS)
            assertThat(pref4!!.defaultShippingFeesTerms).isEqualTo(DEFAULT_SHIPPING_FEES_TERMS)
        }
    }

    @Test
    fun `handles CSV with additional columns like updated_at and created_at`() {
        val (bucketName, fileName) = uploadCsvWithExtraColumns(
            Pair(brandWithNonUpfrontDtf1, true),
            Pair(brandWithUpfrontDtf1, false),
        )

        processEligibilityFile(bucketName, fileName)

        transactor.callPrimaryReadOnly { session ->
            val pref1 = BrandShippingPreferenceQueries.getBrandShippingPreferenceForBrand(session, brandWithNonUpfrontDtf1)
            val pref2 = BrandShippingPreferenceQueries.getBrandShippingPreferenceForBrand(session, brandWithUpfrontDtf1)
            assertThat(pref1!!.defaultShippingFeesTerms).isEqualTo(UPFRONT_DUTIES_TAXES_FEES)
            assertThat(pref2!!.defaultShippingFeesTerms).isEqualTo(DEFAULT_SHIPPING_FEES_TERMS)
        }
    }

    @Test
    fun `handles S3 file not found gracefully without updating eligibility`() {
        val bucketName = S3Buckets.getDataScienceBucket(env)
        val nonExistentFileName = "guaranteed-dtf/non-existent-file-${clock.currentTimeMillis()}.csv"

        processEligibilityFile(bucketName, nonExistentFileName)

        transactor.callPrimaryReadOnly { session ->
            val pref1 = BrandShippingPreferenceQueries.getBrandShippingPreferenceForBrand(session, brandWithNonUpfrontDtf1)
            val pref2 = BrandShippingPreferenceQueries.getBrandShippingPreferenceForBrand(session, brandWithUpfrontDtf1)
            assertThat(pref1!!.defaultShippingFeesTerms).isEqualTo(DEFAULT_SHIPPING_FEES_TERMS)
            assertThat(pref2!!.defaultShippingFeesTerms).isEqualTo(UPFRONT_DUTIES_TAXES_FEES)
        }
    }

    @Test
    fun `handles CSV with only header gracefully without updating eligibility`() {
        val bucketName = S3Buckets.getDataScienceBucket(env)
        val fileName = "guaranteed-dtf/header-only-${clock.currentTimeMillis()}.csv"
        s3Client.put(bucketName, fileName, "brand_token,eligible_for_upfront_dtf\n")

        processEligibilityFile(bucketName, fileName)

        transactor.callPrimaryReadOnly { session ->
            val pref1 = BrandShippingPreferenceQueries.getBrandShippingPreferenceForBrand(session, brandWithNonUpfrontDtf1)
            val pref2 = BrandShippingPreferenceQueries.getBrandShippingPreferenceForBrand(session, brandWithUpfrontDtf1)
            assertThat(pref1!!.defaultShippingFeesTerms).isEqualTo(DEFAULT_SHIPPING_FEES_TERMS)
            assertThat(pref2!!.defaultShippingFeesTerms).isEqualTo(UPFRONT_DUTIES_TAXES_FEES)
        }
    }

    @Test
    fun `handles malformed CSV gracefully without updating eligibility`() {
        val bucketName = S3Buckets.getDataScienceBucket(env)
        val fileName = "guaranteed-dtf/malformed-${clock.currentTimeMillis()}.csv"
        val malformedCsv = """
            brand_token,eligible_for_upfront_dtf
            b_malformed,maybe
        """.trimIndent()
        s3Client.put(bucketName, fileName, malformedCsv)
        TestErrorAppender.reset()

        processEligibilityFile(bucketName, fileName)

        transactor.callPrimaryReadOnly { session ->
            val pref1 = BrandShippingPreferenceQueries.getBrandShippingPreferenceForBrand(session, brandWithNonUpfrontDtf1)
            val pref2 = BrandShippingPreferenceQueries.getBrandShippingPreferenceForBrand(session, brandWithUpfrontDtf1)
            assertThat(pref1!!.defaultShippingFeesTerms).isEqualTo(DEFAULT_SHIPPING_FEES_TERMS)
            assertThat(pref2!!.defaultShippingFeesTerms).isEqualTo(UPFRONT_DUTIES_TAXES_FEES)
        }
        assertThat(TestErrorAppender.removeMessagesContaining("Unable to parse csv file")).isTrue()
    }

    @Test
    fun `creates one preference when a new brand appears twice in the file`() {
        val newBrand = "b_test_duplicate_${brandTokenCounter.incrementAndGet()}".toToken<BRAND>()
        val (bucketName, fileName) = uploadCsv(
            Pair(newBrand, true),
            Pair(newBrand, false),
        )

        processEligibilityFile(bucketName, fileName)

        transactor.callPrimaryReadOnly { session ->
            val preference = BrandShippingPreferenceQueries.getBrandShippingPreferenceForBrand(session, newBrand)
            assertThat(preference!!.defaultShippingFeesTerms).isEqualTo(DEFAULT_SHIPPING_FEES_TERMS)
        }
    }

    private fun processEligibilityFile(bucketName: String, fileName: String) {
        eligibilityService.updateBrandEligibility(eligibilityService.readEligibilityData(bucketName, fileName).orEmpty())
    }

    private fun createBrandWithShippingTerms(
        shippingFeesTerms: DbBrandShippingPreference.ShippingFeesTerms,
    ): Token<BRAND> {
        val brandToken = "b_test_${brandTokenCounter.incrementAndGet()}".toToken<BRAND>()
        transactor.callPrimary { session ->
            brandShippingPreferenceFactory.create(
                session = session,
                brandToken = brandToken,
                defaultShippingFeesTerms = shippingFeesTerms,
            )
        }
        return brandToken
    }

    private fun uploadCsv(
        vararg entries: Pair<Token<BRAND>, Boolean>,
    ): S3FileLocation {
        val bucketName = S3Buckets.getDataScienceBucket(env)
        val fileName = "guaranteed-dtf/eligibility-${clock.currentTimeMillis()}.csv"

        val csvContent = buildString {
            appendLine("brand_token,eligible_for_upfront_dtf")
            for ((brandToken, eligibleForUpfrontDtf) in entries) {
                appendLine("$brandToken,$eligibleForUpfrontDtf")
            }
        }

        s3Client.put(bucketName, fileName, csvContent)
        return S3FileLocation(bucketName, fileName)
    }

    private fun uploadCsvWithExtraColumns(
        vararg entries: Pair<Token<BRAND>, Boolean>,
    ): S3FileLocation {
        val bucketName = S3Buckets.getDataScienceBucket(env)
        val fileName = "guaranteed-dtf/eligibility-extra-cols-${clock.currentTimeMillis()}.csv"

        val csvContent = buildString {
            appendLine("brand_token,eligible_for_upfront_dtf,updated_at,created_at")
            for ((brandToken, eligibleForUpfrontDtf) in entries) {
                appendLine("$brandToken,$eligibleForUpfrontDtf,2026-01-01T00:00:00Z,2025-06-15T12:00:00Z")
            }
        }

        s3Client.put(bucketName, fileName, csvContent)
        return S3FileLocation(bucketName, fileName)
    }

    private data class S3FileLocation(val bucketName: String, val fileName: String)
}
