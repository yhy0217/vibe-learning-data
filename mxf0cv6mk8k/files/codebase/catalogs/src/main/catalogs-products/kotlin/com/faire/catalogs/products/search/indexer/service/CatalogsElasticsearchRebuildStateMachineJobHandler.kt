package com.faire.catalogs.products.search.indexer.service

import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.state_machine.durable.DurableStateMachineJobHandler
import com.faire.search.elasticsearch.indexmanagement.ElasticsearchIndexRebuildStateMachine
import com.faire.search.elasticsearch.indexmanagement.ElasticsearchIndexRebuildStateMachineJob
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Handler for the state machine that rebuilds the Elasticsearch index in Catalogs service.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class CatalogsElasticsearchRebuildStateMachineJobHandler @Inject internal constructor(
    stateMachine: ElasticsearchIndexRebuildStateMachine,
    jobPublisher: JobPublisher,
) : DurableStateMachineJobHandler<
    ElasticsearchIndexRebuildStateMachine.RebuildState,
    ElasticsearchIndexRebuildStateMachine.ExecutionData,
    ElasticsearchIndexRebuildStateMachineJob,
    >(
    jobPublisher,
    stateMachine,
)
