package com.faire.video.product_based_collections

import com.faire.core.state_machine.StateMachine
import com.faire.proto.data.ProductBasedCollectionVideo
import com.faire.proto.data.Video

private val LOADING_VIDEO_STATES = setOf(Video.State.WAITING_FOR_UPLOAD, Video.State.UPLOADED, Video.State.PROCESSING)

object ProductBasedCollectionVideoStateMachine :
    StateMachine<ProductBasedCollectionVideo.State, DbProductBasedCollectionVideo> by stateMachine

private val stateMachine = StateMachine.create<ProductBasedCollectionVideo.State, DbProductBasedCollectionVideo> {
    currentState { it.state }

    state(ProductBasedCollectionVideo.State.LOADING) {
        addTransition(ProductBasedCollectionVideo.State.LOADING)

        addEntryCondition("Video must be uploading, processing or uploaded") {
            it.video.state in LOADING_VIDEO_STATES
        }

        addTransition(ProductBasedCollectionVideo.State.PUBLISHED)
        addTransition(ProductBasedCollectionVideo.State.ERROR)
    }

    state(ProductBasedCollectionVideo.State.PUBLISHED) {
        addTransition(ProductBasedCollectionVideo.State.PUBLISHED)

        addEntryCondition("Video must be processed") { it.video.state == Video.State.PROCESSED }
    }

    state(ProductBasedCollectionVideo.State.ERROR) {
        addTransition(ProductBasedCollectionVideo.State.ERROR)

        addEntryCondition("Video must have failed") { it.video.state == Video.State.PROCESSING_FAILED }

        addTransition(ProductBasedCollectionVideo.State.LOADING)
    }
}
