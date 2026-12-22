package com.faire.layout_compiler.product_tiles.enrichment

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.enrichment.products.producers.VisibleFaireSourceLabelsByBrandToken
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.proto.data.InformationMessage
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@RunOnRequestThread
// TODO(RachelWiens): Remove after DIS2-1390 lands
internal class NoVisibleFaireSourceLabelsProducer @Inject constructor() : Producer {
    @Produces
    @VisibleFaireSourceLabelsByBrandToken
    fun produces(): Map<Token<BRAND>, InformationMessage> = mapOf()
}
