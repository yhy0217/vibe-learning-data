package com.faire.shipping.guaranteed_dtf.task

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.env.Env
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.core.vendor.amazon.s3.S3Buckets
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.settings.SettingsMutator
import com.faire.shipments.CoreShipmentSetting.ENABLE_GUARANTEED_DTF_BRAND_ELIGIBILITY_TASK
import com.faire.shipments.CoreShipmentSetting.GUARANTEED_DTF_BRAND_ELIGIBILITY_S3_FILE_PATH
import com.faire.shipments.shipping_profile.BrandShippingPreferenceQueries
import com.faire.shipments.shipping_profile.DbBrandShippingPreference.Factory
import com.faire.shipments.shipping_profile.DbBrandShippingPreference.ShippingFeesTerms
import com.faire.shipments.shipping_profile.DbBrandShippingPreference.ShippingFeesTerms.DEFAULT_SHIPPING_FEES_TERMS
import com.faire.shipments.shipping_profile.DbBrandShippingPreference.ShippingFeesTerms.UPFRONT_DUTIES_TAXES_FEES
import com.faire.shipping.TestShippingAppModule
import com.faire.tasks.TestTaskRunner
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.DUTIES)
internal class GuaranteedDtfBrandEligibilityTaskTest {
    @MiskTestModule
    val module = TestShippingAppModule()

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var s3Client: S3Client

    @Inject
    private lateinit var env: Env

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandShippingPreferenceFactory: Factory

    @Inject
    private lateinit var clock: Clock

    private lateinit var bucketName: String
    private lateinit var fileName: String

    @BeforeEach
    fun setup() {
        bucketName = S3Buckets.getDataScienceBucket(env)
        fileName = "test-gdtf-eligibility-${clock.currentTimeMillis()}.csv"

        // Enable task and set file path by default
        settingsMutator.writeSingleValue(ENABLE_GUARANTEED_DTF_BRAND_ELIGIBILITY_TASK, true)
        settingsMutator.writeSingleValue(GUARANTEED_DTF_BRAND_ELIGIBILITY_S3_FILE_PATH, fileName)
    }

    @Test
    fun `task does not run when setting is disabled`() {
        settingsMutator.writeSingleValue(ENABLE_GUARANTEED_DTF_BRAND_ELIGIBILITY_TASK, false)
        val brandToken = "b_token1".toToken<BRAND>()
        uploadEligibilityCsv(Pair("b_token1", true))

        runTaskAndJobs()

        // no brand preference is created when task is disabled
        transactor.callPrimaryReadOnly { session ->
            val preference = BrandShippingPreferenceQueries.getBrandShippingPreferenceForBrand(session, brandToken)
            assertThat(preference).isNull()
        }
    }

    @Test
    fun `task does not run when S3 file path is null or empty`() {
        val brandToken = "b_token2".toToken<BRAND>()

        // Test with null
        settingsMutator.writeSingleValue(GUARANTEED_DTF_BRAND_ELIGIBILITY_S3_FILE_PATH, null)
        runTaskAndJobs()

        transactor.callPrimaryReadOnly { session ->
            val preference = BrandShippingPreferenceQueries.getBrandShippingPreferenceForBrand(session, brandToken)
            assertThat(preference).isNull()
        }

        // Test with empty string
        settingsMutator.writeSingleValue(GUARANTEED_DTF_BRAND_ELIGIBILITY_S3_FILE_PATH, "")
        runTaskAndJobs()

        transactor.callPrimaryReadOnly { session ->
            val preference = BrandShippingPreferenceQueries.getBrandShippingPreferenceForBrand(session, brandToken)
            assertThat(preference).isNull()
        }
    }

    @Test
    fun `task successfully processes CSV and creates brand eligibility`() {
        val brandToken = "b_token3".toToken<BRAND>()
        uploadEligibilityCsv(Pair("b_token3", true))

        runTaskAndJobs()

        // brand preference is created with correct eligibility
        transactor.callPrimaryReadOnly { session ->
            val preference = BrandShippingPreferenceQueries.getBrandShippingPreferenceForBrand(session, brandToken)
            assertThat(preference).isNotNull()
            assertThat(preference!!.defaultShippingFeesTerms).isEqualTo(UPFRONT_DUTIES_TAXES_FEES)
        }
    }

    @Test
    fun `task successfully updates existing brand eligibility from non-upfront to upfront DTF`() {
        val brandToken = createBrandWithPreference("b_token4", DEFAULT_SHIPPING_FEES_TERMS)
        uploadEligibilityCsv(Pair("b_token4", true))

        runTaskAndJobs()

        transactor.callPrimaryReadOnly { session ->
            val preference = BrandShippingPreferenceQueries.getBrandShippingPreferenceForBrand(session, brandToken)
            assertThat(preference).isNotNull()
            assertThat(preference!!.defaultShippingFeesTerms).isEqualTo(UPFRONT_DUTIES_TAXES_FEES)
        }
    }

    @Test
    fun `task successfully updates existing brand eligibility from upfront to non-upfront DTF`() {
        val brandToken = createBrandWithPreference("b_token5", UPFRONT_DUTIES_TAXES_FEES)
        uploadEligibilityCsv(Pair("b_token5", false))

        runTaskAndJobs()

        transactor.callPrimaryReadOnly { session ->
            val preference = BrandShippingPreferenceQueries.getBrandShippingPreferenceForBrand(session, brandToken)
            assertThat(preference).isNotNull()
            assertThat(preference!!.defaultShippingFeesTerms).isEqualTo(DEFAULT_SHIPPING_FEES_TERMS)
        }
    }

    @Test
    fun `task processes multiple brands in CSV`() {
        val brandToken1 = "b_token6".toToken<BRAND>()
        val brandToken2 = "b_token7".toToken<BRAND>()
        val brandToken3 = "b_token8".toToken<BRAND>()

        uploadEligibilityCsv(
            Pair("b_token6", true),
            Pair("b_token7", false),
            Pair("b_token8", true),
        )

        runTaskAndJobs()

        // all brand preferences are created correctly
        transactor.callPrimaryReadOnly { session ->
            val pref1 = BrandShippingPreferenceQueries.getBrandShippingPreferenceForBrand(session, brandToken1)
            val pref2 = BrandShippingPreferenceQueries.getBrandShippingPreferenceForBrand(session, brandToken2)
            val pref3 = BrandShippingPreferenceQueries.getBrandShippingPreferenceForBrand(session, brandToken3)
            assertThat(pref1!!.defaultShippingFeesTerms).isEqualTo(UPFRONT_DUTIES_TAXES_FEES)
            assertThat(pref2!!.defaultShippingFeesTerms).isEqualTo(DEFAULT_SHIPPING_FEES_TERMS)
            assertThat(pref3!!.defaultShippingFeesTerms).isEqualTo(UPFRONT_DUTIES_TAXES_FEES)
        }
    }

    @Test
    fun `task does not change preference when no eligibility changes`() {
        val brandToken = createBrandWithPreference("b_unchanged_test", UPFRONT_DUTIES_TAXES_FEES)
        uploadEligibilityCsv(Pair("b_unchanged_test", true))

        runTaskAndJobs()

        transactor.callPrimaryReadOnly { session ->
            val preference = BrandShippingPreferenceQueries.getBrandShippingPreferenceForBrand(session, brandToken)
            assertThat(preference!!.defaultShippingFeesTerms).isEqualTo(UPFRONT_DUTIES_TAXES_FEES)
        }
    }

    @Test
    fun `task successfully processes CSV with additional columns like updated_at and created_at`() {
        val brandToken = "b_extra_cols".toToken<BRAND>()
        uploadEligibilityCsv(Pair("b_extra_cols", true), includeExtraColumns = true)

        runTaskAndJobs()

        transactor.callPrimaryReadOnly { session ->
            val preference = BrandShippingPreferenceQueries.getBrandShippingPreferenceForBrand(session, brandToken)
            assertThat(preference).isNotNull()
            assertThat(preference!!.defaultShippingFeesTerms).isEqualTo(UPFRONT_DUTIES_TAXES_FEES)
        }
    }

    @Test
    fun `task skips rows whose token is not a brand token and still processes valid brands`() {
        val validBrand = "b_valid_skip_test".toToken<BRAND>()
        uploadEligibilityCsv(
            Pair("not_a_brand_token", true),
            Pair("b_valid_skip_test", true),
        )

        runTaskAndJobs()

        transactor.callPrimaryReadOnly { session ->
            val preference = BrandShippingPreferenceQueries.getBrandShippingPreferenceForBrand(session, validBrand)
            assertThat(preference).isNotNull()
            assertThat(preference!!.defaultShippingFeesTerms).isEqualTo(UPFRONT_DUTIES_TAXES_FEES)
        }
    }

    private fun runTaskAndJobs() {
        taskRunner.runTask<GuaranteedDtfBrandEligibilityTask>()
        jobPublisher.processAndClearJobs()
    }

    private fun uploadEligibilityCsv(
        vararg entries: Pair<String, Boolean>,
        includeExtraColumns: Boolean = false,
    ) {
        val csvContent = buildString {
            if (includeExtraColumns) {
                appendLine("brand_token,eligible_for_upfront_dtf,updated_at,created_at")
                for ((brandTokenStr, eligibleForUpfrontDtf) in entries) {
                    appendLine("$brandTokenStr,$eligibleForUpfrontDtf,2026-01-01T00:00:00Z,2025-06-15T12:00:00Z")
                }
            } else {
                appendLine("brand_token,eligible_for_upfront_dtf")
                for ((brandTokenStr, eligibleForUpfrontDtf) in entries) {
                    appendLine("$brandTokenStr,$eligibleForUpfrontDtf")
                }
            }
        }
        s3Client.put(bucketName, fileName, csvContent)
    }

    private fun createBrandWithPreference(
        brandTokenStr: String,
        shippingFeesTerms: ShippingFeesTerms,
    ): Token<BRAND> {
        val brandToken = brandTokenStr.toToken<BRAND>()
        transactor.callPrimary { session ->
            brandShippingPreferenceFactory.create(
                session = session,
                brandToken = brandToken,
                defaultShippingFeesTerms = shippingFeesTerms,
            )
        }
        return brandToken
    }
}
