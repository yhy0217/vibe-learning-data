package com.faire.shipping.backfills.easypost_rates

import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.vendor.amazon.s3.S3Client
import com.google.gson.Gson
import java.security.MessageDigest

private val logger = Logger.getLogger(ProductArea.SHIPPING)
private const val MAX_LOGGED_LINE_CHARS = 128

internal class BoEasyPostRatePartition(
    private val gson: Gson,
    private val processor: BoEasyPostRateProcessor,
    private val s3Client: S3Client,
    private val bucket: String,
    private val outputKey: String,
    private val rows: MutableList<BoEasyPostRateResultRow>,
) {
    private val indexById = mutableMapOf<String, Int>()
    private val terminalIds = mutableSetOf<String>()
    private var changed = false

    init {
        for ((index, row) in rows.withIndex()) {
            if (row.boToken.isBlank()) continue
            indexById[row.boToken] = index
            if (BoEasyPostRateFailure.isTerminal(row.status)) {
                terminalIds += row.boToken
            }
        }
    }

    fun quoteIfNeeded(record: String) {
        val request = runCatching { parse(record) }.getOrNull()
        val recordId = recordId(record, request)
        if (recordId in terminalIds) return

        val result = quote(request, recordId)
        upsert(recordId, result)
        changed = true
        if (BoEasyPostRateFailure.isTerminal(result.status)) {
            terminalIds += recordId
        }
    }

    fun writeIfChanged() {
        if (!changed) return
        s3Client.put(
            bucketName = bucket,
            fileName = outputKey,
            content = rows.joinToString(separator = "\n", postfix = "\n") { gson.toJson(it) },
        )
    }

    private fun quote(
        request: BoEasyPostRateRequestRow?,
        recordId: String,
    ): BoEasyPostRateResultRow {
        val result = if (request == null) {
            BoEasyPostRateResultRow(
                boToken = recordId,
                status = BoEasyPostRateFailure.SKIPPED,
                reason = "InvalidJson",
                errorMessage = "Failed to parse EasyPost request row",
            )
        } else {
            runCatching { processor.process(request) }
                .getOrElse {
                    BoEasyPostRateResultRow(
                        boToken = recordId,
                        status = BoEasyPostRateFailure.status(it),
                        reason = it.javaClass.simpleName,
                        errorMessage = it.message,
                    )
                }
        }
        return if (result.boToken.isBlank()) result.copy(boToken = recordId) else result
    }

    private fun upsert(recordId: String, result: BoEasyPostRateResultRow) {
        val resultId = result.boToken.takeIf { it.isNotBlank() } ?: recordId
        val existingIndex = indexById[resultId] ?: indexById[recordId]
        if (existingIndex != null) {
            rows[existingIndex] = result
            indexById[resultId] = existingIndex
        } else {
            indexById[resultId] = rows.size
            rows += result
        }
    }

    private fun parse(record: String): BoEasyPostRateRequestRow {
        return gson.fromJson(record, BoEasyPostRateRequestRow::class.java)
    }

    private fun recordId(record: String, request: BoEasyPostRateRequestRow?): String {
        return request?.boToken?.trim().orEmpty().ifBlank { sha256(record) }
    }

    private fun sha256(record: String): String {
        return MessageDigest.getInstance("SHA-256")
            .digest(record.toByteArray())
            .joinToString(separator = "") { "%02x".format(it) }
    }

    companion object {
        fun load(
            gson: Gson,
            processor: BoEasyPostRateProcessor,
            s3Client: S3Client,
            bucket: String,
            outputKey: String,
        ): BoEasyPostRatePartition {
            return BoEasyPostRatePartition(
                gson = gson,
                processor = processor,
                s3Client = s3Client,
                bucket = bucket,
                outputKey = outputKey,
                rows = readRows(gson, s3Client, bucket, outputKey).toMutableList(),
            )
        }

        private fun readRows(
            gson: Gson,
            s3Client: S3Client,
            bucket: String,
            outputKey: String,
        ): List<BoEasyPostRateResultRow> {
            if (!s3Client.exists(bucket, outputKey)) {
                return listOf()
            }
            val content = requireNotNull(
                s3Client.readFile(bucket, outputKey) { input ->
                    input.bufferedReader().use { it.readText() }
                },
            ) {
                "Failed to read existing EasyPost backfill output at $outputKey"
            }
            return content.lineSequence()
                .filter { it.isNotBlank() }
                .mapNotNull { line ->
                    runCatching { gson.fromJson(line, BoEasyPostRateResultRow::class.java) }
                        .onFailure {
                            logger.warn(
                                it,
                                "Skipping unreadable EasyPost backfill output line",
                                mapOf(
                                    "outputKey" to outputKey,
                                    "line" to line.take(MAX_LOGGED_LINE_CHARS),
                                ),
                            )
                        }
                        .getOrNull()
                }
                .toList()
        }
    }
}
