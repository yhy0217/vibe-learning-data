package com.faire.shipping.pallet_shipping.task

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.env.Env
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.core.vendor.amazon.s3.S3Buckets
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.CrdbReadWrite
import com.faire.persistence.Transactor
import com.faire.settings.SettingsMutator
import com.faire.shipments.CoreShipmentSetting.ENABLE_PALLET_SHIPPING_BRAND_ELIGIBILITY_TASK
import com.faire.shipments.CoreShipmentSetting.PALLET_SHIPPING_BRAND_ELIGIBILITY_S3_FILE_PATH
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.pallet_shipping.persistence.brand_eligibility.DbPalletShippingBrandEligibility
import com.faire.shipping.pallet_shipping.persistence.brand_eligibility.PalletShippingBrandEligibilityQueries
import com.faire.tasks.TestTaskRunner
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class PalletShippingBrandEligibilityTaskTest {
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
    @CrdbReadWrite
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: Clock

    private lateinit var bucketName: String
    private lateinit var fileName: String

    @BeforeEach
    fun setup() {
        bucketName = S3Buckets.getDataScienceBucket(env)
        fileName = "test-pallet-eligibility-${clock.currentTimeMillis()}.csv"
        settingsMutator.writeSingleValue(ENABLE_PALLET_SHIPPING_BRAND_ELIGIBILITY_TASK, true)
        settingsMutator.writeSingleValue(PALLET_SHIPPING_BRAND_ELIGIBILITY_S3_FILE_PATH, fileName)
    }

    @Test
    fun `is off by default`() {
        settingsMutator.writeSingleValue(ENABLE_PALLET_SHIPPING_BRAND_ELIGIBILITY_TASK, false)
        val brand = Token.generate<BRAND>()
        uploadCsv(brand to true)

        runTaskAndJobs()

        assertThat(readRow(brand)).isNull()
    }

    @Test
    fun `does nothing when the S3 file path is not configured`() {
        val brand = Token.generate<BRAND>()
        uploadCsv(brand to true)

        settingsMutator.writeSingleValue(PALLET_SHIPPING_BRAND_ELIGIBILITY_S3_FILE_PATH, null)
        runTaskAndJobs()
        settingsMutator.writeSingleValue(PALLET_SHIPPING_BRAND_ELIGIBILITY_S3_FILE_PATH, "")
        runTaskAndJobs()

        assertThat(readRow(brand)).isNull()
    }

    @Test
    fun `creates rows for new brands including explicit false rows`() {
        val eligible = Token.generate<BRAND>()
        val ineligible = Token.generate<BRAND>()
        uploadCsv(eligible to true, ineligible to false)

        runTaskAndJobs()

        with(readRow(eligible)!!) {
            assertThat(isEligibleFromDag).isTrue()
            assertThat(adminOverride).isNull()
        }
        assertThat(readRow(ineligible)!!.isEligibleFromDag).isFalse()
    }

    @Test
    fun `updates dag eligibility in both directions and leaves the admin override alone`() {
        val turnedOn = createRow(isEligibleFromDag = false, adminOverride = null)
        val turnedOff = createRow(isEligibleFromDag = true, adminOverride = true)
        val overriddenOff = createRow(isEligibleFromDag = false, adminOverride = false)
        uploadCsv(turnedOn to true, turnedOff to false, overriddenOff to true)

        runTaskAndJobs()

        assertThat(readRow(turnedOn)!!.isEligibleFromDag).isTrue()
        with(readRow(turnedOff)!!) {
            assertThat(isEligibleFromDag).isFalse()
            assertThat(adminOverride).isTrue()
        }
        with(readRow(overriddenOff)!!) {
            assertThat(isEligibleFromDag).isTrue()
            assertThat(adminOverride).isFalse()
        }
    }

    @Test
    fun `does not touch brands that are missing from the file`() {
        val missingEligible = createRow(isEligibleFromDag = true, adminOverride = null)
        val inFile = Token.generate<BRAND>()
        uploadCsv(inFile to true)

        runTaskAndJobs()

        assertThat(readRow(missingEligible)!!.isEligibleFromDag).isTrue()
        assertThat(readRow(inFile)!!.isEligibleFromDag).isTrue()
    }

    @Test
    fun `does not bump the version of rows whose value is unchanged`() {
        val brand = createRow(isEligibleFromDag = true, adminOverride = null)
        uploadCsv(brand to true)

        runTaskAndJobs()

        assertThat(readRow(brand)!!.version).isEqualTo(0L)
    }

    @Test
    fun `a malformed file writes nothing`() {
        val brand = Token.generate<BRAND>()
        s3Client.put(
            bucketName,
            fileName,
            "brand_token,eligible_for_pallet_shipping\n${brand.id},true\n${Token.generate<BRAND>().id},maybe\n",
        )

        runTaskAndJobs()

        TestErrorAppender.removeMessagesContaining("Unable to parse csv file")
        TestErrorAppender.removeMessagesContaining("Unable to read eligibility file")
        assertThat(readRow(brand)).isNull()
    }

    @Test
    fun `a header-only file retries and writes nothing`() {
        val brand = createRow(isEligibleFromDag = true, adminOverride = null)
        s3Client.put(bucketName, fileName, "brand_token,eligible_for_pallet_shipping\n")

        runTaskAndJobs()

        TestErrorAppender.removeMessagesContaining("File should not be empty")
        TestErrorAppender.removeMessagesContaining("Unable to read eligibility file")
        assertThat(readRow(brand)!!.isEligibleFromDag).isTrue()
    }

    private fun runTaskAndJobs() {
        taskRunner.runTask<PalletShippingBrandEligibilityTask>()
        jobPublisher.processAndClearJobs()
    }

    private fun uploadCsv(vararg entries: Pair<Token<BRAND>, Boolean>) {
        val csv = buildString {
            appendLine("brand_token,eligible_for_pallet_shipping")
            for ((brandToken, eligible) in entries) {
                appendLine("${brandToken.id},$eligible")
            }
        }
        s3Client.put(bucketName, fileName, csv)
    }

    private fun createRow(isEligibleFromDag: Boolean, adminOverride: Boolean?): Token<BRAND> {
        val brandToken = Token.generate<BRAND>()
        transactor.callPrimary { session ->
            DbPalletShippingBrandEligibility.Factory.create(
                session = session,
                brandToken = brandToken,
                isEligibleFromDag = isEligibleFromDag,
                adminOverride = adminOverride,
            )
        }
        return brandToken
    }

    private fun readRow(brandToken: Token<BRAND>): RowState? {
        return transactor.callPrimaryReadOnly { session ->
            PalletShippingBrandEligibilityQueries.singleOrNullByBrandToken(session, brandToken)?.let {
                RowState(it.isEligibleFromDag, it.adminOverride, it.version)
            }
        }
    }

    private data class RowState(val isEligibleFromDag: Boolean, val adminOverride: Boolean?, val version: Long)
}
