package com.faire.homepage.critical_restocks.metrics

internal enum class CriticalRestocksStage {
    DISABLED,
    POS_LINK,
    DUE_SCORES,
    PURCHASES,
    ORDERABILITY,
    RANKING,
    COMPLETE,
}
