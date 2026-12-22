package com.faire.layout.replication

import com.faire.core.event.ReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbRetailerGoogleSearchKnowledgeGraphMetadata
import com.faire.layout.persistence.DbRetailerGoogleSearchKnowledgeGraphMetadataTable
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.retailers.knowledge_graph.RetailerGoogleSearchKnowledgeGraphMetadataEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class RetailerGoogleSearchKnowledgeGraphMetadataEventConsumer @Inject constructor() :
    ReplicatedEntityEventConsumer<
        DbRetailerGoogleSearchKnowledgeGraphMetadata,
        RetailerGoogleSearchKnowledgeGraphMetadataEvent,
        >() {
    override fun getEntityOrNull(
        session: ReadSession,
        event: RetailerGoogleSearchKnowledgeGraphMetadataEvent,
    ): DbRetailerGoogleSearchKnowledgeGraphMetadata? {
        return session.createYawnCriteria(DbRetailerGoogleSearchKnowledgeGraphMetadataTable) { metadata ->
            addIn(metadata.retailerToken, event.retailerToken)
        }.uniqueResult()
    }
}
