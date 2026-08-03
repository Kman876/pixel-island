package dev.kaif.island

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Handler
import android.util.Log

data class TorchInfo(
    val cameraId: String,
    val level: Int,
    /** 1 means the lamp is on/off only — the card hides the slider in that case. */
    val maxLevel: Int,
)

/**
 * Tracks the torch so the island can show it and dim it.
 *
 * Only reports while the light is actually on. A permanent torch control would
 * be the "tacky blob" behind the camera that was rejected for media — the same
 * rule applies here: no state, no pill.
 */
class TorchWatcher(context: Context, private val onChange: (TorchInfo?) -> Unit) {
    private val cm = context.getSystemService(CameraManager::class.java)
    private val handler = Handler(context.mainLooper)

    /** The lamp. Torch callbacks fire for every camera, including ones with no flash. */
    private val torchId: String? = runCatching {
        cm.cameraIdList.firstOrNull { id ->
            val c = cm.getCameraCharacteristics(id)
            c.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true &&
                c.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
        }
    }.getOrNull()

    private val maxLevel: Int = torchId?.let { id ->
        runCatching {
            cm.getCameraCharacteristics(id)
                .get(CameraCharacteristics.FLASH_INFO_STRENGTH_MAXIMUM_LEVEL) ?: 1
        }.getOrDefault(1)
    } ?: 1

    private var on = false
    private var level = maxLevel

    private val cb = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(id: String, enabled: Boolean) {
            if (id != torchId) return
            on = enabled
            emit()
        }

        // Someone else moved the brightness -- keep the slider honest
        override fun onTorchStrengthLevelChanged(id: String, newLevel: Int) {
            if (id != torchId) return
            level = newLevel
            emit()
        }

        override fun onTorchModeUnavailable(id: String) {
            if (id != torchId) return
            on = false
            emit()
        }
    }

    fun start() {
        if (torchId == null) { Log.w(TAG, "no torch camera found"); return }
        Log.i(TAG, "watching torch id=$torchId maxLevel=$maxLevel")
        runCatching { cm.registerTorchCallback(cb, handler) }
            .onFailure { Log.w(TAG, "registerTorchCallback failed: $it") }
    }

    fun stop() {
        runCatching { cm.unregisterTorchCallback(cb) }
    }

    /** Move the beam. No-op on a lamp that only does on/off. */
    fun setLevel(newLevel: Int) {
        val id = torchId ?: return
        if (maxLevel <= 1 || !on) return
        runCatching { cm.turnOnTorchWithStrengthLevel(id, newLevel.coerceIn(1, maxLevel)) }
    }

    fun turnOff() {
        val id = torchId ?: return
        runCatching { cm.setTorchMode(id, false) }
    }

    private fun emit() {
        val id = torchId
        Log.i(TAG, "torch on=$on level=$level")
        onChange(if (on && id != null) TorchInfo(id, level, maxLevel) else null)
    }

    private companion object { const val TAG = "TorchWatcher" }
}
