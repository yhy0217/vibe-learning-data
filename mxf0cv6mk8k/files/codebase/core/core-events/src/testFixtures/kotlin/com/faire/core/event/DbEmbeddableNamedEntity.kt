package com.faire.core.event

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import javax.persistence.Column
import javax.persistence.Embeddable

@Embeddable
@TagProductArea(ProductArea.EVENTS)
internal class DbEmbeddableNamedEntity {
    @Column
    lateinit var name: String
}
