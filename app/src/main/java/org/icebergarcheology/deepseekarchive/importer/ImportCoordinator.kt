package org.icebergarcheology.deepseekarchive.importer

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.icebergarcheology.deepseekarchive.model.ImportPhase
import org.icebergarcheology.deepseekarchive.model.ImportState
import java.util.concurrent.atomic.AtomicBoolean

object ImportCoordinator {
    private val _state = MutableStateFlow(ImportState())
    val state: StateFlow<ImportState> = _state.asStateFlow()
    private val cancelRequested = AtomicBoolean(false)

    fun begin(totalSources: Int, sourceBytes: Long, message: String) {
        cancelRequested.set(false)
        _state.value = ImportState(
            phase = ImportPhase.RUNNING,
            message = message,
            sourceTotal = totalSources,
            sourceBytes = sourceBytes,
        )
    }

    fun source(index: Int, total: Int, name: String, message: String) {
        _state.update {
            it.copy(
                phase = ImportPhase.RUNNING,
                sourceIndex = index,
                sourceTotal = total,
                currentName = name,
                message = message,
            )
        }
    }

    fun progress(
        imported: Int,
        updated: Int,
        skipped: Int,
        messages: Long,
        elapsedMs: Long,
        peakPssMb: Double,
    ) {
        _state.update {
            it.copy(
                phase = ImportPhase.RUNNING,
                imported = imported,
                updated = updated,
                skipped = skipped,
                messages = messages,
                elapsedMs = elapsedMs,
                peakPssMb = peakPssMb,
            )
        }
    }

    fun finish(state: ImportState) {
        _state.value = state
    }

    fun requestCancel() {
        cancelRequested.set(true)
        _state.update {
            if (it.phase == ImportPhase.RUNNING) it.copy(message = "正在安全停止并提交当前批次…") else it
        }
    }

    fun isCancelRequested(): Boolean = cancelRequested.get()
}

