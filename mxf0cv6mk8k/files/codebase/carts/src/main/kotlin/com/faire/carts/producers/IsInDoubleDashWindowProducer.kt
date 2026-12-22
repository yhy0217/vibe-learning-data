package com.faire.carts.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.fbf.faire_source.FaireSourceDoubleDashWindowCalculator
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.FAIRE_SOURCE)
internal class IsInDoubleDashWindowProducer @Inject constructor(
    private val faireSourceDoubleDashWindowCalculator: FaireSourceDoubleDashWindowCalculator,
) : Producer {
    @Produces
    fun produces(): Boolean = faireSourceDoubleDashWindowCalculator.isCurrentRetailerInDoubleDashWindow()
}
