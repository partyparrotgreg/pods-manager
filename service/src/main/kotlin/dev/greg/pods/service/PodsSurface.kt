package dev.greg.pods.service

import dev.greg.pods.proto.model.PodsState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow

/**
 * A system surface (popup, tile, widget) that lives as long as [PodsService].
 * Implementations are contributed through a Hilt set binding.
 */
interface PodsSurface {
    fun attach(scope: CoroutineScope, state: StateFlow<PodsState>)
}
