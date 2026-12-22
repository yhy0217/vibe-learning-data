package com.faire.core.jobqueue

import jakarta.inject.Qualifier
import java.util.concurrent.ExecutorService

/**
 * Annotates an [ExecutorService] that will be used by the [RealJobTicketMaster].
 */
@Qualifier
@Retention(AnnotationRetention.RUNTIME)
internal annotation class ForJobTicketDeleter
