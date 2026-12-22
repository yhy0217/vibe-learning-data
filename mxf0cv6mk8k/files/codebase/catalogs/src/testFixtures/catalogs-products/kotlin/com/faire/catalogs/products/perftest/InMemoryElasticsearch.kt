package com.faire.catalogs.products.perftest

import co.elastic.clients.elasticsearch.core.BulkRequest
import co.elastic.clients.elasticsearch.core.BulkResponse
import co.elastic.clients.json.JsonData
import co.elastic.clients.json.NdJsonpSerializable
import co.elastic.clients.json.jackson.JacksonJsonpMapper
import co.elastic.clients.transport.TransportOptions
import com.faire.catalogs.search.CatalogsElasticsearchPrimaryClusterModule
import com.faire.core.time.Clock
import com.faire.search.elasticsearch.ElasticsearchClusterName
import com.faire.test.throwingProxy
import com.faire.vendor.elastic.elasticsearch.client.ElasticsearchManagementClient
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.io.ByteArrayOutputStream
import java.io.Reader
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.time.Duration

/** One bulk request the in-memory cluster answered. */
data class ElasticsearchBulkCall(
    val index: String,
    val operationCount: Int,
    val requestBytes: Int,
)

/**
 * Stands in for catalogs-web's primary Elasticsearch cluster, so indexing runs everything up to the network call.
 * Each bulk request is serialized the way the HTTP transport serializes it, recorded, held for [bulkDelay], and
 * acknowledged without item errors. No temporary reindex alias exists, so writes only go to the main write alias.
 * Any other management call fails, because the harness shouldn't make it.
 */
@Singleton
class InMemoryElasticsearch @Inject internal constructor() :
    ElasticsearchManagementClient by throwingProxy<ElasticsearchManagementClient>() {
    override val clusterName: ElasticsearchClusterName = CatalogsElasticsearchPrimaryClusterModule.clusterName

    /**
     * How long every bulk request takes, standing in for the round trip to the cluster. It blocks in real time, even
     * when the injected clock is a test clock.
     */
    @Volatile
    var bulkDelay: Duration = Duration.ZERO

    private val wallClock = Clock()

    private val mapper = JacksonJsonpMapper()

    private val bulkCalls = CopyOnWriteArrayList<ElasticsearchBulkCall>()

    /** Every bulk request answered so far, from any thread, in arrival order. */
    fun recordedBulkCalls(): List<ElasticsearchBulkCall> = bulkCalls.toList()

    override fun bulk(bulkRequest: BulkRequest, options: TransportOptions?): BulkResponse {
        val body = ByteArrayOutputStream()
        writeNdJson(bulkRequest, body)
        wallClock.sleep(bulkDelay.inWholeMilliseconds)
        bulkCalls += ElasticsearchBulkCall(
            index = bulkRequest.index().orEmpty(),
            operationCount = bulkRequest.operations().size,
            requestBytes = body.size(),
        )
        return BulkResponse.of { it.errors(false).items(listOf()).took(bulkDelay.inWholeMilliseconds) }
    }

    override fun readJson(input: Reader): JsonData =
        JsonData.from(mapper.jsonProvider().createParser(input), mapper)

    override fun existsAlias(aliasName: String): Boolean = false

    override fun close() = Unit

    private fun writeNdJson(value: NdJsonpSerializable, body: ByteArrayOutputStream) {
        for (item in value._serializables()) {
            if (item is NdJsonpSerializable && item !== value) {
                writeNdJson(item, body)
            } else if (item != null) {
                mapper.jsonProvider().createGenerator(body).use { generator -> mapper.serialize(item, generator) }
                body.write('\n'.code)
            }
        }
    }
}
