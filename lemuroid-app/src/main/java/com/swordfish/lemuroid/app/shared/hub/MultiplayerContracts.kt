package com.swordfish.lemuroid.app.shared.hub

import android.opengl.GLSurfaceView
import com.swordfish.lemuroid.lib.library.CoreID
import com.swordfish.lemuroid.lib.library.isIsolatedArm32Experimental
import com.swordfish.lemuroid.lib.library.GameSystem
import com.swordfish.lemuroid.lib.library.SystemCoreConfig
import kotlinx.coroutines.flow.StateFlow
import java.io.Serializable
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.CancellationException
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean

enum class MultiplayerProtocol {
    RETROARCH,
    KAILLERA,
    PPSSPP_ADHOC,
}

enum class NetplayRole {
    HOST,
    PLAYER,
    SPECTATOR,
}

data class MultiplayerChatMessage(
    val id: Long,
    val sender: String,
    val text: String,
    val timestampMs: Long = System.currentTimeMillis(),
    val isSystem: Boolean = false,
    val isSelf: Boolean = false,
)

data class NetplayHudState(
    val protocol: MultiplayerProtocol = MultiplayerProtocol.RETROARCH,
    val role: NetplayRole = NetplayRole.HOST,
    val localPortIndex: Int = 0,
    val isConnecting: Boolean = false,
    val isPeerConnected: Boolean = false,
    val connectedPlayers: Int = 1,
    val maxPlayers: Int = 4,
    val spectatorCount: Int = 0,
    val pingMs: Int? = null,
    val currentFrame: Int = 0,
    val roomAddress: String = "",
    val statusText: String = "",
    val supportsSavestateSync: Boolean = true,
    val delayFrames: Int = 0,
    val transportMode: String = "",
)

interface NetplaySessionHandle {
    val isPeerConnected: Boolean
    val isConnecting: Boolean
    val isHost: Boolean
    val isClient: Boolean
    val localPortIndex: Int
    val isPlayingLocally: Boolean
    val hudState: StateFlow<NetplayHudState>
    val handlesLocalInputInjection: Boolean
        get() = false

    fun start()

    fun close()

    fun isGameplayKey(keyCode: Int): Boolean

    fun sendLocalKey(
        action: Int,
        keyCode: Int,
    )

    fun sendLocalAnalog(
        source: Int,
        xAxis: Float,
        yAxis: Float,
    )

    fun sendPause(paused: Boolean)

    fun sendReset()

    fun onEmulatorFrameRendered()

    fun requestResync()

    fun requestToggleSpectatorOrPlay()

    fun sendChatMessage(text: String) = Unit

    val chatMessages: StateFlow<List<MultiplayerChatMessage>>
        get() = kotlinx.coroutines.flow.MutableStateFlow(emptyList())
}

data class MultiplayerSessionConfig(
    val isHost: Boolean,
    val protocol: MultiplayerProtocol = MultiplayerProtocol.RETROARCH,
    val kailleraGameId: Int = 0,
    val hostIp: String = "",
    val port: Int = DEFAULT_GAME_PORT,
    val mitmIp: String = "",
    val mitmPort: Int = DEFAULT_GAME_PORT,
    val mitmSession: String = "",
    val hostMethod: Int = 0,
    val hostFrontend: String = "",
    val mitmHandle: String = "saopaulo",
    val relayHost: String = "southamerica-east1.relay.retroarch.com",
    val relayPort: Int = DEFAULT_GAME_PORT,
    val hostDisplayName: String = "VideoGame",
    val gameTitle: String = "",
    val romFileName: String = "",
    val gameCrcHex: String = "",
    val consoleId: String = "",
    val coreName: String = "",
    val coreVersion: String = "1.0",
    val localCoreName: String = "",
    val romFileUri: String = "",
    val roomPassword: String = "",
    val maxPlayers: Int = 4,
    val romShareToken: String = "",
    val supportsSavestateSync: Boolean = true,
    val enablePpssppBuiltinServer: Boolean = false,
    val kailleraHandoffToken: String = "",
    val sessionCoreVariables: HashMap<String, String> = hashMapOf(),
) : Serializable {
    companion object {
        const val DEFAULT_GAME_PORT = 55435
        const val LAN_DISCOVERY_PORT = 55436
    }
}

data class FramePortInput(
    val joypadMask: Int = 0,
    val analogLeftPacked: Int = 0,
    val analogRightPacked: Int = 0,
) {
    companion object {
        val ZERO = FramePortInput(0, 0, 0)

        fun packAnalogAxes(
            x: Float,
            y: Float,
        ): Int {
            val xi = (x.coerceIn(-1f, 1f) * 32767f).toInt().toShort().toInt() and 0xFFFF
            val yi = (y.coerceIn(-1f, 1f) * 32767f).toInt().toShort().toInt() and 0xFFFF
            return (xi shl 16) or yi
        }

        fun unpackAnalogX(packed: Int): Float =
            ((packed shr 16).toShort().toInt() / 32767f).coerceIn(-1f, 1f)

        fun unpackAnalogY(packed: Int): Float =
            (packed.toShort().toInt() / 32767f).coerceIn(-1f, 1f)
    }
}

class LockstepFrameSnapshot(
    val frame: Int,
    val activePortsMask: Int,
    val ports: Array<FramePortInput>,
) {
    fun isPortActive(port: Int): Boolean = port in 0..3 && ((activePortsMask ushr port) and 1) != 0
}

class LockstepFrameSyncEngine(
    val capacity: Int = 512,
) {
    private val ringCapacity = capacity.coerceAtLeast(32)
    private val lock = Any()
    private val confirmedFrames = Array(MAX_PORTS) { IntArray(ringCapacity) { -1 } }
    private val portInputs = Array(MAX_PORTS) { Array(ringCapacity) { FramePortInput.ZERO } }

    private var currentFrame: Int = 0
    private var inputDelayFrames: Int = 2
    private var activePortsMask: Int = 0x1

    fun computeOptimalDelayFrames(
        pingMs: Int?,
        isLan: Boolean,
    ): Int = Companion.computeOptimalDelayFrames(pingMs, isLan)

    fun resetToFrameZero(
        activePortsMask: Int,
        delayFrames: Int,
    ) {
        synchronized(lock) {
            for (p in 0 until MAX_PORTS) {
                confirmedFrames[p].fill(-1)
                portInputs[p].fill(FramePortInput.ZERO)
            }
            currentFrame = 0
            inputDelayFrames = delayFrames.coerceIn(1, 6)
            this.activePortsMask = activePortsMask and PORT_MASK_ALL
            for (f in 0 until inputDelayFrames) {
                val slot = f % ringCapacity
                for (p in 0 until MAX_PORTS) {
                    if (((this.activePortsMask ushr p) and 1) != 0) {
                        confirmedFrames[p][slot] = f
                        portInputs[p][slot] = FramePortInput.ZERO
                    }
                }
            }
        }
    }

    fun updateActivePortsMask(
        newMask: Int,
        currentLeadFrame: Int,
    ) {
        synchronized(lock) {
            val sanitized = newMask and PORT_MASK_ALL
            val newlyAdded = sanitized and activePortsMask.inv()
            activePortsMask = sanitized
            if (newlyAdded != 0 && currentLeadFrame >= currentFrame) {
                val maxPrefillFrame = minOf(currentLeadFrame, currentFrame + ringCapacity - 9)
                for (p in 0 until MAX_PORTS) {
                    if (((newlyAdded ushr p) and 1) != 0) {
                        for (f in currentFrame..maxPrefillFrame) {
                            val slot = f % ringCapacity
                            if (confirmedFrames[p][slot] != f) {
                                confirmedFrames[p][slot] = f
                                portInputs[p][slot] = FramePortInput.ZERO
                            }
                        }
                    }
                }
            }
        }
    }

    fun recordInput(
        port: Int,
        frame: Int,
        input: FramePortInput,
    ): Boolean {
        if (port !in 0 until MAX_PORTS || frame < 0) return false
        synchronized(lock) {
            if (frame < currentFrame || frame >= currentFrame + ringCapacity - 8) {
                return false
            }
            val slot = frame % ringCapacity
            if (confirmedFrames[port][slot] == frame) {
                return false
            }
            confirmedFrames[port][slot] = frame
            portInputs[port][slot] = input
            return true
        }
    }

    fun getRecentHistory(
        port: Int,
        upToFrame: Int,
        maxCount: Int = 8,
    ): List<Pair<Int, FramePortInput>> {
        if (port !in 0 until MAX_PORTS || upToFrame < 0 || maxCount <= 0) return emptyList()
        synchronized(lock) {
            val limit = maxCount.coerceAtMost(ringCapacity)
            val result = ArrayList<Pair<Int, FramePortInput>>(limit)
            val minFrame = maxOf(0, upToFrame - ringCapacity + 1)
            var f = upToFrame
            while (f >= minFrame && result.size < limit) {
                val slot = f % ringCapacity
                if (confirmedFrames[port][slot] == f) {
                    result.add(f to portInputs[port][slot])
                }
                f--
            }
            return result
        }
    }

    fun pollReadyFrame(): LockstepFrameSnapshot? {
        synchronized(lock) {
            val mask = activePortsMask
            if (mask == 0) return null
            val frame = currentFrame
            val slot = frame % ringCapacity
            for (p in 0 until MAX_PORTS) {
                if (((mask ushr p) and 1) != 0 && confirmedFrames[p][slot] != frame) {
                    return null
                }
            }
            val snapshotPorts =
                Array(MAX_PORTS) { p ->
                    if (((mask ushr p) and 1) != 0) {
                        portInputs[p][slot]
                    } else {
                        FramePortInput.ZERO
                    }
                }
            currentFrame = frame + 1
            return LockstepFrameSnapshot(
                frame = frame,
                activePortsMask = mask,
                ports = snapshotPorts,
            )
        }
    }

    fun peekCurrentFrame(): Int = synchronized(lock) { currentFrame }

    fun currentDelayFrames(): Int = synchronized(lock) { inputDelayFrames }

    fun currentActivePortsMask(): Int = synchronized(lock) { activePortsMask }

    fun setDelayFrames(delayFrames: Int) {
        synchronized(lock) {
            inputDelayFrames = delayFrames.coerceIn(1, 6)
        }
    }

    companion object {
        const val MAX_PORTS = 4
        private const val PORT_MASK_ALL = 0xF

        fun computeOptimalDelayFrames(
            pingMs: Int?,
            isLan: Boolean,
        ): Int {
            // Minimum 2 frames (33ms) absorbs Wi-Fi jitter cleanly without starving frame 1 on LAN.
            if (pingMs == null) return 2
            return when {
                pingMs <= 48 -> 2
                pingMs <= 82 -> 3
                pingMs <= 125 -> 4
                else -> 5
            }
        }
    }
}

class RemoteInputFrameLatch {
    private val lock = Any()
    private val deliveredMask = IntArray(MAX_PORTS)
    private val pendingHoldMask = IntArray(MAX_PORTS)
    private val latestNetworkMask = IntArray(MAX_PORTS)

    fun onRemoteMaskReceived(
        port: Int,
        mask: Int,
    ): Int {
        if (port !in 0 until MAX_PORTS) return mask
        synchronized(lock) {
            val risingBits = mask and deliveredMask[port].inv()
            pendingHoldMask[port] = pendingHoldMask[port] or risingBits
            val effectiveMask = mask or pendingHoldMask[port]
            deliveredMask[port] = effectiveMask
            latestNetworkMask[port] = mask
            return effectiveMask
        }
    }

    fun onFrameRendered(onPortUpdated: ((port: Int, newEffectiveMask: Int) -> Unit)? = null): IntArray {
        var changedPortsMask = 0
        val changedValues = IntArray(MAX_PORTS)
        val snapshot: IntArray
        synchronized(lock) {
            for (p in 0 until MAX_PORTS) {
                pendingHoldMask[p] = 0
                val target = latestNetworkMask[p]
                if (deliveredMask[p] != target) {
                    deliveredMask[p] = target
                    changedPortsMask = changedPortsMask or (1 shl p)
                    changedValues[p] = target
                }
            }
            snapshot = deliveredMask.copyOf()
        }
        if (onPortUpdated != null && changedPortsMask != 0) {
            for (p in 0 until MAX_PORTS) {
                if (((changedPortsMask ushr p) and 1) != 0) {
                    onPortUpdated(p, changedValues[p])
                }
            }
        }
        return snapshot
    }

    fun getDeliveredMask(port: Int): Int {
        if (port !in 0 until MAX_PORTS) return 0
        return synchronized(lock) { deliveredMask[port] }
    }

    fun resetPort(port: Int) {
        if (port !in 0 until MAX_PORTS) return
        synchronized(lock) {
            deliveredMask[port] = 0
            pendingHoldMask[port] = 0
            latestNetworkMask[port] = 0
        }
    }

    fun reset() {
        synchronized(lock) {
            deliveredMask.fill(0)
            pendingHoldMask.fill(0)
            latestNetworkMask.fill(0)
        }
    }

    private companion object {
        const val MAX_PORTS = 4
    }
}

object NetplayDpadHelper {
    const val DPAD_BITS_MASK = (1 shl 4) or (1 shl 5) or (1 shl 6) or (1 shl 7)

    @JvmStatic
    fun joypadMaskToDpadAxes(mask: Int): Pair<Float, Float> {
        val up = ((mask ushr 4) and 1) != 0
        val down = ((mask ushr 5) and 1) != 0
        val left = ((mask ushr 6) and 1) != 0
        val right = ((mask ushr 7) and 1) != 0
        val x =
            when {
                left && !right -> -1f
                right && !left -> 1f
                else -> 0f
            }
        val y =
            when {
                up && !down -> -1f
                down && !up -> 1f
                else -> 0f
            }
        return x to y
    }
}

object MultiplayerCoreResolver {
    private val coreAliases: Map<String, CoreID> =
        mapOf(
            "snes9x" to CoreID.SNES9X,
            "snes9x2010" to CoreID.SNES9X_2010,
            "snes9x2005plus" to CoreID.SNES9X_2005_PLUS,
            "snes9x2005" to CoreID.SNES9X_2005_PLUS,
            "mesens" to CoreID.MESEN_S,
            "fceumm" to CoreID.FCEUMM,
            "nestopia" to CoreID.NESTOPIA,
            "nestopiaue" to CoreID.NESTOPIA,
            "quicknes" to CoreID.QUICKNES,
            "mesen" to CoreID.MESEN,
            "genesisplusgx" to CoreID.GENESIS_PLUS_GX,
            "picodrive" to CoreID.PICODRIVE,
            "gearsystem" to CoreID.GEARSYSTEM,
            "mgba" to CoreID.MGBA,
            "gpsp" to CoreID.GPSP,
            "vbanext" to CoreID.VBA_NEXT,
            "gambatte" to CoreID.GAMBATTE,
            "sameboy" to CoreID.SAMEBOY,
            "pcsxrearmed" to CoreID.PCSX_REARMED,
            "swanstation" to CoreID.SWANSTATION,
            "duckstation" to CoreID.DUCKSTATION,
            "beetlepsx" to CoreID.BEETLE_PSX,
            "beetlepsxhw" to CoreID.BEETLE_PSX_HW,
            "mednafenpsx" to CoreID.BEETLE_PSX,
            "mednafenpsxhw" to CoreID.BEETLE_PSX_HW,
            "mupen64pluslegacy" to CoreID.MUPEN64_PLUS_LEGACY,
            "mupen64plusgles3" to CoreID.MUPEN64_PLUS_LEGACY,
            "mupen64plusnext" to CoreID.MUPEN64_PLUS_NEXT,
            "mupen64plusnextgles3" to CoreID.MUPEN64_PLUS_NEXT,
            "mupen64plus" to CoreID.MUPEN64_PLUS_NEXT,
            "paralleln64" to CoreID.PARALLEL_N64,
            "ppsspp" to CoreID.PPSSPP,
            "ppssppadhoc" to CoreID.PPSSPP,
            "finalburnneo" to CoreID.FBNEO,
            "fbneo" to CoreID.FBNEO,
            "fbalpha2012" to CoreID.FBALPHA_2012,
            "fba2012" to CoreID.FBALPHA_2012,
            "finalburnalpha2012" to CoreID.FBALPHA_2012,
            "mame2003plus" to CoreID.MAME2003PLUS,
            "mame2003" to CoreID.MAME_2003,
            "mame2000" to CoreID.MAME_2000,
            "desmume" to CoreID.DESMUME,
            "desmume2015" to CoreID.DESMUME_2015,
            "melonds" to CoreID.MELONDS,
            "noods" to CoreID.NOODS,
            "dsperate" to CoreID.DSPERATE,
            "stella" to CoreID.STELLA,
            "stella2014" to CoreID.STELLA_2014,
            "beetlepcefast" to CoreID.MEDNAFEN_PCE_FAST,
            "mednafenpcefast" to CoreID.MEDNAFEN_PCE_FAST,
            "pcefast" to CoreID.MEDNAFEN_PCE_FAST,
            "beetlepce" to CoreID.MEDNAFEN_PCE,
            "mednafenpce" to CoreID.MEDNAFEN_PCE,
            "handy" to CoreID.HANDY,
            "beetlelynx" to CoreID.MEDNAFEN_LYNX,
            "mednafenlynx" to CoreID.MEDNAFEN_LYNX,
            "prosystem" to CoreID.PROSYSTEM,
            "race" to CoreID.RACE,
            "dosboxpure" to CoreID.DOSBOX_PURE,
            "mednafenngp" to CoreID.MEDNAFEN_NGP,
            "beetleneopop" to CoreID.MEDNAFEN_NGP,
            "mednafenwswan" to CoreID.MEDNAFEN_WSWAN,
            "beetlecygne" to CoreID.MEDNAFEN_WSWAN,
            "citra" to CoreID.CITRA,
        )

    fun resolveCoreForRoom(
        system: GameSystem,
        roomCoreName: String,
    ): SystemCoreConfig? {
        val key = normalizeCoreKey(roomCoreName)
        if (key.isEmpty()) return null
        val mappedCoreId = coreAliases[key]
        if (mappedCoreId != null) {
            return system.systemCoreConfigs.firstOrNull { it.coreID == mappedCoreId }
        }
        return system.systemCoreConfigs.firstOrNull { config ->
            !config.coreID.isIsolatedArm32Experimental() && (normalizeCoreKey(config.coreID.coreName) == key ||
                normalizeCoreKey(config.coreID.coreDisplayName) == key)
        }
    }

    fun supportsNetplaySavestateSync(systemCoreConfig: SystemCoreConfig): Boolean =
        systemCoreConfig.statesSupported && !systemCoreConfig.coreID.isIsolatedArm32Experimental()

    private fun normalizeCoreKey(raw: String): String {
        var cleaned = raw.trim().lowercase(Locale.ROOT)
        if (cleaned.isEmpty()) return ""
        cleaned = cleaned.substringBefore('(').trim()
        if (cleaned.endsWith(".so") || cleaned.contains("_libretro")) {
            cleaned =
                cleaned
                    .removePrefix("lib")
                    .replace("_libretro_android.so", "")
                    .replace("_libretro.so", "")
                    .replace("_libretro", "")
                    .removeSuffix(".so")
        }
        return buildString(cleaned.length) {
            for (ch in cleaned) {
                if (ch in 'a'..'z' || ch in '0'..'9') {
                    append(ch)
                }
            }
        }
    }
}

class NetplayFramePacer(
    private val onSetRenderMode: (Int) -> Unit,
    private val onRequestRender: () -> Unit,
    private val onQueueGlEvent: ((() -> Unit) -> Unit)? = null,
) {
    private val closed = AtomicBoolean(false)
    private val lockstepEnabled = AtomicBoolean(false)
    private val stepInFlight = AtomicBoolean(false)
    private val lock = Any()
    private val scheduler: ScheduledExecutorService =
        Executors.newSingleThreadScheduledExecutor { runnable ->
            Thread(runnable, "netplay-frame-pacer").apply { isDaemon = true }
        }
    private var pendingRestoreTask: ScheduledFuture<*>? = null

    @Volatile
    private var stepStartedAtNs: Long = 0L

    fun isLockstepMode(): Boolean = lockstepEnabled.get() && !closed.get()

    fun setLockstepMode(enabled: Boolean) {
        if (closed.get()) return
        lockstepEnabled.set(enabled)
        stepInFlight.set(false)
        synchronized(lock) {
            pendingRestoreTask?.cancel(false)
            pendingRestoreTask = null
        }
        if (enabled) {
            if (!closed.get()) {
                runCatching { onSetRenderMode(GLSurfaceView.RENDERMODE_WHEN_DIRTY) }
            }
            if (closed.get()) {
                runCatching {
                    onSetRenderMode(GLSurfaceView.RENDERMODE_CONTINUOUSLY)
                    onRequestRender()
                }
            }
        } else {
            runCatching {
                onSetRenderMode(GLSurfaceView.RENDERMODE_CONTINUOUSLY)
                onRequestRender()
            }
        }
    }

    fun stepLockstepFrame(applyInputsBlock: () -> Unit): Boolean {
        if (closed.get()) return false
        val nowNs = System.nanoTime()
        if (!stepInFlight.compareAndSet(false, true)) {
            val elapsedNs = nowNs - stepStartedAtNs
            if (elapsedNs < STEP_IN_FLIGHT_TIMEOUT_NS) {
                return false
            }
        }
        stepStartedAtNs = nowNs
        if (closed.get()) {
            stepInFlight.set(false)
            return false
        }
        val queueEvent = onQueueGlEvent
        if (queueEvent != null) {
            val queued =
                runCatching {
                    queueEvent {
                        if (!closed.get()) {
                            runCatching { applyInputsBlock() }
                        }
                    }
                }.isSuccess
            if (!queued) {
                stepInFlight.set(false)
                return false
            }
        } else {
            runCatching { applyInputsBlock() }
        }
        runCatching { onRequestRender() }
        return true
    }

    fun onGlFrameStepped() {
        stepInFlight.set(false)
    }

    fun requestStall(frames: Int) {
        if (closed.get() || lockstepEnabled.get()) return
        val delayMs = frames.coerceIn(1, 15) * 16L
        val proceed =
            synchronized(lock) {
                if (closed.get() || lockstepEnabled.get()) {
                    false
                } else {
                    pendingRestoreTask?.cancel(false)
                    pendingRestoreTask = null
                    true
                }
            }
        if (!proceed) return

        runCatching { onSetRenderMode(GLSurfaceView.RENDERMODE_WHEN_DIRTY) }

        val scheduled =
            synchronized(lock) {
                if (closed.get() || scheduler.isShutdown) {
                    false
                } else if (lockstepEnabled.get()) {
                    true
                } else {
                    pendingRestoreTask =
                        runCatching {
                            scheduler.schedule(
                                {
                                    if (!closed.get() && !lockstepEnabled.get()) {
                                        runCatching {
                                            onSetRenderMode(GLSurfaceView.RENDERMODE_CONTINUOUSLY)
                                            onRequestRender()
                                        }
                                    }
                                },
                                delayMs,
                                TimeUnit.MILLISECONDS,
                            )
                        }.getOrNull()
                    true
                }
            }
        if (!scheduled) {
            runCatching {
                onSetRenderMode(GLSurfaceView.RENDERMODE_CONTINUOUSLY)
                onRequestRender()
            }
        }
    }

    fun release() {
        if (!closed.compareAndSet(false, true)) return
        lockstepEnabled.set(false)
        stepInFlight.set(false)
        synchronized(lock) {
            pendingRestoreTask?.cancel(false)
            pendingRestoreTask = null
            scheduler.shutdownNow()
        }
        runCatching {
            onSetRenderMode(GLSurfaceView.RENDERMODE_CONTINUOUSLY)
            onRequestRender()
        }
    }

    private companion object {
        const val STEP_IN_FLIGHT_TIMEOUT_NS = 45_000_000L
    }
}

class StateSyncCoordinator(
    private val serializeBlock: () -> ByteArray?,
    private val unserializeBlock: (ByteArray) -> Boolean,
) {
    private val active = AtomicBoolean(false)
    private val closed = AtomicBoolean(false)
    private val executor: ExecutorService =
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "netplay-state-sync").apply { isDaemon = true }
        }

    fun setActive(active: Boolean) {
        if (closed.get()) {
            this.active.set(false)
            return
        }
        this.active.set(active)
    }

    fun serializeSafely(timeoutMs: Long = 1500L): ByteArray? = runWithTimeout(timeoutMs, null) { serializeBlock() }

    fun unserializeSafely(
        bytes: ByteArray,
        timeoutMs: Long = 1500L,
    ): Boolean = runWithTimeout(timeoutMs, false) { unserializeBlock(bytes) }

    fun close() {
        closed.set(true)
        active.set(false)
        executor.shutdownNow()
    }

    private inline fun <T> runWithTimeout(
        timeoutMs: Long,
        defaultValue: T,
        crossinline block: () -> T,
    ): T {
        if (!active.get() || closed.get()) return defaultValue
        val future =
            try {
                executor.submit(
                    Callable {
                        if (!active.get() || closed.get()) defaultValue else block()
                    },
                )
            } catch (_: RejectedExecutionException) {
                return defaultValue
            }
        return try {
            future.get(timeoutMs.coerceAtLeast(0L), TimeUnit.MILLISECONDS)
        } catch (_: TimeoutException) {
            future.cancel(true)
            defaultValue
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            future.cancel(true)
            defaultValue
        } catch (_: ExecutionException) {
            defaultValue
        } catch (_: CancellationException) {
            defaultValue
        }
    }
}
