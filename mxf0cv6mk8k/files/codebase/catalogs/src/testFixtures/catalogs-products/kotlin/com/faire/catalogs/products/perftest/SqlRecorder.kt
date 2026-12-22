package com.faire.catalogs.products.perftest

import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.ForAllSql
import com.faire.persistence.RunningTransactionInfo
import com.faire.persistence.TransactionManager
import com.faire.persistence.queryinterceptor.QueryInterceptor
import com.faire.persistence.queryinterceptor.QueryInterceptor.AfterQueryRunParam
import com.faire.persistence.queryinterceptor.QueryInterceptor.BeforeQueryRunParam
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.slf4j.MDC
import java.util.IdentityHashMap

private const val PRODUCT_MANAGER_PHASE_MDC_KEY = "catalogs.product_manager.phase"

@Singleton
class SqlRecorder @Inject internal constructor(
    private val transactionManager: TransactionManager,
) : QueryInterceptor {
    @Volatile
    private var activeRecording: ActiveRecording? = null

    fun recordOnCurrentThread(block: () -> Unit): SqlReport {
        check(activeRecording == null) { "SqlRecorder is already recording" }
        val recording = ActiveRecording(Thread.currentThread())
        activeRecording = recording
        try {
            block()
        } finally {
            activeRecording = null
        }
        return SqlReport(recording.statements.toList())
    }

    override fun beforeQueryRun(beforeQueryRunParam: BeforeQueryRunParam) = Unit

    override fun afterQueryRun(afterQueryRunParam: AfterQueryRunParam) {
        val recording = activeRecording ?: return
        if (Thread.currentThread() !== recording.thread) return

        recording.statements += RecordedStatement(
            phase = MDC.get(PRODUCT_MANAGER_PHASE_MDC_KEY),
            transaction = recording.transactionFor(transactionManager.getCurrentInfo()),
            statement = SqlStatementClassifier.classify(afterQueryRunParam.originalSql),
            rows = afterQueryRunParam.batchSize ?: 1,
        )
    }

    private class ActiveRecording(val thread: Thread) {
        val statements = mutableListOf<RecordedStatement>()

        private val transactions = IdentityHashMap<RunningTransactionInfo, RecordedTransaction>()

        fun transactionFor(info: RunningTransactionInfo?): RecordedTransaction? {
            if (info == null) return null
            return transactions.getOrPut(info) {
                RecordedTransaction(kind = TransactionKind.of(info), ordinal = transactions.size + 1)
            }
        }
    }
}

object SqlRecorderModule : KAbstractModule() {
    override fun configure() {
        bindSet<QueryInterceptor>(ForAllSql::class.java) {
            to<SqlRecorder>()
        }
    }
}
