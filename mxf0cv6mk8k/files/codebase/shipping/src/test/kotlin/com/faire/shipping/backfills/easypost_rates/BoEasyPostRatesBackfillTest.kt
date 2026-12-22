package com.faire.shipping.backfills.easypost_rates

import app.cash.backfila.client.BackfillConfig
import com.faire.common.IdConstants.OWNED_TOKEN_DELIMITER
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.core.env.Env
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.vendor.amazon.s3.S3Client
import com.google.gson.Gson
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream

private const val MODEL_RUN = "v5"
private const val PARTITION_NAME = "0/data_0_0_0.jsonl"

@TagProductArea(ProductArea.SHIPPING)
internal class BoEasyPostRatesBackfillTest {
    private val env = mockk<Env>(relaxed = true)
    private val gson = Gson()
    private val processor = mockk<BoEasyPostRateProcessor>()
    private val s3Client = mockk<S3Client>()
    private val stored = mutableMapOf<String, String>()
    private val processedTokens = mutableListOf<String>()
    private var putCount = 0
    private val backfill = BoEasyPostRatesBackfill(
        env = env,
        gson = gson,
        processor = processor,
        s3Client = s3Client,
    )

    @Test
    fun `writes one output file for an input partition`() {
        val first = requestJson(Token.generate<BRAND_ORDER>().id)
        val second = requestJson(Token.generate<BRAND_ORDER>().id)
        stubS3()
        stubSuccessfulProcess()

        backfill.runBatch(listOf(first, second), wetConfig())

        assertThat(processedTokens).hasSize(2)
        assertThat(stored.keys).containsExactly(outputKey())
        assertThat(stored.getValue(outputKey()).lineSequence().filter { it.isNotBlank() }.toList()).hasSize(2)
    }

    @Test
    fun `appends subsequent batches to the partition output`() {
        val firstToken = Token.generate<BRAND_ORDER>().id
        val secondToken = Token.generate<BRAND_ORDER>().id
        stubS3()
        stubSuccessfulProcess()

        backfill.runBatch(listOf(requestJson(firstToken)), wetConfig())
        backfill.runBatch(listOf(requestJson(secondToken)), wetConfig())

        assertThat(stored.keys).containsExactly(outputKey())
        assertThat(readStoredOutput().map { it.boToken }).containsExactly(firstToken, secondToken)
    }

    @Test
    fun `skips EasyPost when the partition output already has an ok row`() {
        val boToken = Token.generate<BRAND_ORDER>().id
        val record = requestJson(boToken)
        stubS3()
        stubSuccessfulProcess()
        stored[outputKey()] = gson.toJson(BoEasyPostRateResultRow(boToken = boToken, status = BoEasyPostRateFailure.OK)) + "\n"

        backfill.runBatch(listOf(record), wetConfig())

        assertThat(processedTokens).isEmpty()
        assertThat(readStoredOutput()).hasSize(1)
        assertThat(putCount).isEqualTo(0)
    }

    @Test
    fun `quotes only missing BOs and writes the partition once`() {
        val alreadyOk = Token.generate<BRAND_ORDER>().id
        val missing = Token.generate<BRAND_ORDER>().id
        stubS3()
        stubSuccessfulProcess()
        stored[outputKey()] = gson.toJson(BoEasyPostRateResultRow(boToken = alreadyOk, status = BoEasyPostRateFailure.OK)) + "\n"

        backfill.runBatch(
            listOf(requestJson(alreadyOk), requestJson(missing)),
            wetConfig(),
        )

        assertThat(processedTokens).containsExactly(missing)
        assertThat(readStoredOutput().map { it.boToken }).containsExactly(alreadyOk, missing)
        assertThat(putCount).isEqualTo(1)
    }

    @Test
    fun `requotes a row whose previous result was an error`() {
        val boToken = Token.generate<BRAND_ORDER>().id
        val record = requestJson(boToken)
        stubS3()
        stubSuccessfulProcess()
        stored[outputKey()] = gson.toJson(
            BoEasyPostRateResultRow(boToken = boToken, status = BoEasyPostRateFailure.ERROR, reason = "Timeout"),
        ) + "\n"

        backfill.runBatch(listOf(record), wetConfig())

        assertThat(processedTokens).containsExactly(boToken)
        assertThat(readStoredOutput()).containsExactly(BoEasyPostRateResultRow(boToken = boToken, status = BoEasyPostRateFailure.OK))
    }

    @Test
    fun `does not requote a skipped row`() {
        val boToken = Token.generate<BRAND_ORDER>().id
        val record = requestJson(boToken)
        stubS3()
        stubSuccessfulProcess()
        stored[outputKey()] = gson.toJson(
            BoEasyPostRateResultRow(
                boToken = boToken,
                status = BoEasyPostRateFailure.SKIPPED,
                reason = "IllegalStateException",
            ),
        ) + "\n"

        backfill.runBatch(listOf(record), wetConfig())

        assertThat(processedTokens).isEmpty()
        assertThat(putCount).isEqualTo(0)
    }

    @Test
    fun `does not requote an ok row whose token carries an ownership signature`() {
        val ownedToken = "${Token.generate<BRAND_ORDER>().id}${OWNED_TOKEN_DELIMITER}c2lnbmF0dXJl"
        stubS3()
        stubSuccessfulProcess()
        stored[outputKey()] =
            gson.toJson(BoEasyPostRateResultRow(boToken = ownedToken, status = BoEasyPostRateFailure.OK)) + "\n"

        backfill.runBatch(listOf(requestJson(ownedToken)), wetConfig())

        assertThat(processedTokens).isEmpty()
        assertThat(putCount).isEqualTo(0)
    }

    @Test
    fun `ignores a corrupt output line and still quotes missing BOs`() {
        val alreadyOk = Token.generate<BRAND_ORDER>().id
        val missing = Token.generate<BRAND_ORDER>().id
        stubS3()
        stubSuccessfulProcess()
        stored[outputKey()] = listOf(
            gson.toJson(BoEasyPostRateResultRow(boToken = alreadyOk, status = BoEasyPostRateFailure.OK)),
            "{not-json",
        ).joinToString(separator = "\n", postfix = "\n")

        backfill.runBatch(
            listOf(requestJson(alreadyOk), requestJson(missing)),
            wetConfig(),
        )

        assertThat(processedTokens).containsExactly(missing)
        assertThat(readStoredOutput().map { it.boToken }).containsExactly(alreadyOk, missing)
    }

    @Test
    fun `skips malformed JSON without calling EasyPost`() {
        stubS3()
        stubSuccessfulProcess()

        backfill.runBatch(listOf("{not-json"), wetConfig())

        assertThat(processedTokens).isEmpty()
        with(readStoredOutput().single()) {
            assertThat(status).isEqualTo(BoEasyPostRateFailure.SKIPPED)
            assertThat(reason).isEqualTo("InvalidJson")
            assertThat(boToken).matches("[0-9a-f]{64}")
        }
    }

    @Test
    fun `persists only after every record in the batch is processed`() {
        val firstToken = Token.generate<BRAND_ORDER>().id
        val secondToken = Token.generate<BRAND_ORDER>().id
        stubS3()
        every { processor.process(any()) } answers {
            assertThat(stored).isEmpty()
            val row = firstArg<BoEasyPostRateRequestRow>()
            processedTokens += row.boToken!!
            BoEasyPostRateResultRow(boToken = row.boToken, status = BoEasyPostRateFailure.OK)
        }

        backfill.runBatch(
            listOf(requestJson(firstToken), requestJson(secondToken)),
            wetConfig(),
        )

        assertThat(readStoredOutput().map { it.boToken }).containsExactly(firstToken, secondToken)
    }

    @Test
    fun `keeps an EasyPost error in the partition output and continues`() {
        val failedToken = Token.generate<BRAND_ORDER>().id
        val successfulToken = Token.generate<BRAND_ORDER>().id
        stubS3()
        every { processor.process(any()) } answers {
            val row = firstArg<BoEasyPostRateRequestRow>()
            processedTokens += row.boToken!!
            if (row.boToken == failedToken) {
                BoEasyPostRateResultRow(boToken = row.boToken, status = BoEasyPostRateFailure.ERROR, reason = "Timeout")
            } else {
                BoEasyPostRateResultRow(boToken = row.boToken, status = BoEasyPostRateFailure.OK)
            }
        }

        backfill.runBatch(
            listOf(requestJson(failedToken), requestJson(successfulToken)),
            wetConfig(),
        )

        assertThat(readStoredOutput().map { it.status }).containsExactly(BoEasyPostRateFailure.ERROR, BoEasyPostRateFailure.OK)
        assertThat(processedTokens).containsExactly(failedToken, successfulToken)
    }

    private fun stubS3() {
        every { env.infrastructureName } returns "staging"
        every { s3Client.exists(any(), any()) } answers { secondArg<String>() in stored }
        every { s3Client.readFile<String>(any(), any(), any()) } answers {
            thirdArg<(java.io.InputStream) -> String?>()(
                ByteArrayInputStream(stored.getValue(secondArg()).toByteArray()),
            )
        }
        every { s3Client.put(any(), any(), any<String>()) } answers {
            putCount++
            stored[secondArg()] = thirdArg()
            Unit
        }
    }

    private fun stubSuccessfulProcess() {
        every { processor.process(any()) } answers {
            val row = firstArg<BoEasyPostRateRequestRow>()
            processedTokens.add(row.boToken!!)
            BoEasyPostRateResultRow(boToken = row.boToken, status = BoEasyPostRateFailure.OK)
        }
    }

    private fun requestJson(boToken: String): String {
        return gson.toJson(
            BoEasyPostRateRequestRow(
                boToken = boToken,
                brandToken = "b_test",
                retailerToken = "r_test",
                shipFromAddressToken = "a_from",
                shippingAddressToken = "a_to",
                brandCurrency = "USD",
                isInternal = false,
                boWeightPredictionLb = 1.0,
                boVolumePredictionCubicInches = 10.0,
                boNumberOfParcelsPrediction = 1.0,
            ),
        )
    }

    private fun wetConfig(): BackfillConfig<BoEasyPostRatesBackfill.Parameters> {
        return BackfillConfig(
            parameters = BoEasyPostRatesBackfill.Parameters(modelRun = MODEL_RUN),
            partitionName = PARTITION_NAME,
            dryRun = false,
            backfillId = "run-1",
        )
    }

    private fun outputKey(): String {
        return BoEasyPostRatesS3Layout.outputKey(MODEL_RUN, PARTITION_NAME)
    }

    private fun readStoredOutput(): List<BoEasyPostRateResultRow> {
        return stored.getValue(outputKey()).lineSequence()
            .filter { it.isNotBlank() }
            .map { gson.fromJson(it, BoEasyPostRateResultRow::class.java) }
            .toList()
    }
}
