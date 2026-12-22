package com.faire.homepage.critical_restocks

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT

internal sealed interface CriticalRestocksHomepageCacheLookup {
    data object NotUsed : CriticalRestocksHomepageCacheLookup

    data class Hit(val scores: Map<Token<PRODUCT>, Double>) : CriticalRestocksHomepageCacheLookup

    /**
     * [storedScores] are the scores stored for this snapshot that don't cover every candidate. They are read here, under
     * the lookup's timeout, so a homepage request whose DLV2 call times out can rank with them without another Redis read.
     */
    data class Miss(val storedScores: Map<Token<PRODUCT>, Double> = mapOf()) : CriticalRestocksHomepageCacheLookup
}
