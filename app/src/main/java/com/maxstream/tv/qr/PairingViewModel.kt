package com.maxstream.tv.qr

import android.content.Context
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.maxstream.tv.core.Subscription
import com.maxstream.tv.data.CatalogRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.net.Inet4Address
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** No credentials are ever part of observable UI state. */
data class PairingUiState(
    val phase: PairingPhase = PairingPhase.OFFLINE,
    val url: String? = null,
    val qrBitmap: Bitmap? = null,
    val remainingSeconds: Int = 0,
    val message: String = "",
    val addedId: String? = null,
)

enum class PairingPhase { OFFLINE, STARTING, READY, SAVING, REFRESHING, ERROR, SAVED_REFRESH_ERROR, EXPIRED, SUCCESS }

@HiltViewModel
class PairingViewModel @Inject constructor(
    private val repository: CatalogRepository,
    @ApplicationContext private val context: Context,
) : ViewModel() {
    private val mutableState = MutableStateFlow(PairingUiState())
    val state: StateFlow<PairingUiState> = mutableState.asStateFlow()
    private val generation = AtomicLong(0)
    private val operationPending = AtomicBoolean(false)
    @Volatile private var attached = false
    @Volatile private var server: PairingServer? = null
    private var startupJob: Job? = null
    private var expiryJob: Job? = null
    // Retain only the saved ID on refresh failure. Retrying must refresh it, never create a duplicate.
    private var savedId: String? = null

    /** Called by the screen's DisposableEffect; a ViewModel alone must not keep a server alive. */
    fun attach() {
        attached = true
        if (operationPending.get() || mutableState.value.phase == PairingPhase.SUCCESS) return
        if (savedId != null) {
            mutableState.update { it.copy(phase = PairingPhase.SAVED_REFRESH_ERROR,
                message = "تم حفظ الاشتراك. أعد محاولة تحديث المحتوى لإكمال الإضافة.") }
        } else if (server == null) {
            startSession()
        }
    }

    fun detach() {
        attached = false
        closeSession()
        mutableState.update {
            it.copy(url = null, qrBitmap = null, remainingSeconds = 0,
                phase = when {
                    operationPending.get() -> it.phase
                    it.phase == PairingPhase.SUCCESS -> PairingPhase.SUCCESS
                    savedId != null -> PairingPhase.SAVED_REFRESH_ERROR
                    else -> PairingPhase.OFFLINE
                })
        }
        // An already accepted save may finish in this ViewModel, but the HTTP listener is closed now.
        // viewModelScope cancels repository work when the navigation entry/ViewModel itself is cleared.
    }

    fun retry() {
        if (!attached || operationPending.get() || server?.submissionInProgress == true) return
        val id = savedId
        if (id != null) {
            if (operationPending.compareAndSet(false, true)) {
                viewModelScope.launch { refreshSaved(id) }
            }
        } else {
            startSession()
        }
    }

    fun acknowledgeAdded(id: String) {
        if (mutableState.value.addedId != id) return
        // Manual route switching may retain this ViewModel on the Activity across screen visits.
        // Forget the completed operation, revoke its consumed session, and allow attach() to start anew.
        savedId = null
        closeSession()
        mutableState.value = PairingUiState()
    }

    private fun startSession() {
        if (operationPending.get()) return
        closeSession()
        val epoch = generation.get()
        mutableState.value = PairingUiState(phase = PairingPhase.STARTING,
            message = "جارٍ إنشاء جلسة اقتران محلية…")
        startupJob = viewModelScope.launch {
            var candidate: PairingServer? = null
            try {
                val setup = withContext(Dispatchers.IO) {
                    val ip = selectLanIpv4() ?: throw NoLanAddress()
                    val local = PairingServer(ip) { subscription -> acceptSubmission(epoch, subscription) }
                    candidate = local
                    local.start(5_000, true)
                    val url = local.pairingUrl
                    Setup(local, url, qrBitmap(url))
                }
                ensureActive()
                if (!attached || epoch != generation.get() || operationPending.get()) return@launch
                server = setup.server
                candidate = null // Transfer ownership; all cancellation paths above close the candidate.
                mutableState.value = PairingUiState(
                    phase = PairingPhase.READY, url = setup.url, qrBitmap = setup.bitmap,
                    remainingSeconds = secondsLeft(setup.server),
                    message = "امسح الرمز بهاتف متصل بالشبكة نفسها، ثم أدخل بيانات الاشتراك.",
                )
                beginExpiryTimer(setup.server, epoch)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: NoLanAddress) {
                if (attached && epoch == generation.get()) {
                    mutableState.value = PairingUiState(phase = PairingPhase.ERROR,
                        message = "لم نعثر على عنوان IPv4 لشبكة Wi-Fi أو Ethernet. اتصل بشبكة خاصة ثم أعد الاتصال.")
                }
            } catch (_: Exception) {
                if (attached && epoch == generation.get()) {
                    mutableState.value = PairingUiState(phase = PairingPhase.ERROR,
                        message = "تعذر بدء الاقتران المحلي. تحقق من اتصال الشبكة ثم أعد المحاولة.")
                }
            } finally {
                withContext(NonCancellable + Dispatchers.IO) { candidate?.stop() }
            }
        }
    }

    /** Invoked on NanoHTTPD's worker. Atomically accept once and queue work without blocking it. */
    private fun acceptSubmission(epoch: Long, subscription: Subscription): Boolean {
        val receivingServer = server ?: return false
        if (!attached || generation.get() != epoch ||
            !operationPending.compareAndSet(false, true)) return false
        if (!attached || generation.get() != epoch || server !== receivingServer) {
            operationPending.set(false)
            return false
        }
        viewModelScope.launch {
            try {
                mutableState.update { it.copy(phase = PairingPhase.SAVING,
                    message = "جارٍ التحقق من الاشتراك وحفظه…") }
                val id = withContext(Dispatchers.IO) { repository.saveSubscription(subscription) }
                savedId = id
                receivingServer.markConsumed()
                // Persistence is the hand-off point: let the TV leave QR immediately.
                // Catalog refresh may be slow or unavailable and must not hide a saved account.
                mutableState.update { it.copy(phase = PairingPhase.REFRESHING, addedId = id,
                    message = "تم حفظ الاشتراك. جارٍ تحديث القنوات والمحتوى…") }
                refreshSaved(id)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                receivingServer.allowRetry()
                mutableState.update { it.copy(phase = PairingPhase.ERROR,
                    message = "تعذر التحقق من الاشتراك أو حفظه. تحقق من البيانات واتصال الخادم. أعد فتح صفحة الهاتف أو أنشئ رمزًا جديدًا.") }
            } finally {
                operationPending.set(false)
            }
        }
        return true
    }

    private suspend fun refreshSaved(id: String) {
        try {
            mutableState.update { it.copy(phase = PairingPhase.REFRESHING,
                message = "تم الحفظ. جارٍ تحديث القنوات والمحتوى…") }
            withContext(Dispatchers.IO) { repository.refresh(id) }
            mutableState.update { it.copy(phase = PairingPhase.SUCCESS, addedId = id,
                message = "تمت إضافة الاشتراك وتحديث المحتوى بنجاح.") }
            // The screen navigates after acknowledging this StateFlow result. Keep the listener long
            // enough for its generic 202 response to finish; disposal/TTL then closes it.
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            mutableState.update { it.copy(phase = PairingPhase.SAVED_REFRESH_ERROR,
                message = "تم حفظ الاشتراك، لكن تعذر تحديث المحتوى. أعد محاولة التحديث؛ لن يُنشأ اشتراك مكرر.") }
        } finally {
            operationPending.set(false)
        }
    }

    private fun beginExpiryTimer(local: PairingServer, epoch: Long) {
        expiryJob = viewModelScope.launch {
            while (attached && generation.get() == epoch) {
                val remaining = secondsLeft(local)
                mutableState.update { it.copy(remainingSeconds = remaining) }
                if (remaining == 0) {
                    if (server === local) server = null
                    withContext(Dispatchers.IO) { local.stop() }
                    mutableState.update { current -> current.copy(url = null, qrBitmap = null,
                        phase = if (current.phase in setOf(PairingPhase.READY, PairingPhase.ERROR)) PairingPhase.EXPIRED else current.phase,
                        message = if (current.phase in setOf(PairingPhase.READY, PairingPhase.ERROR))
                            "انتهت صلاحية رمز الاقتران. أنشئ رمزًا جديدًا للمتابعة." else current.message) }
                    break
                }
                delay(1_000)
            }
        }
    }

    private fun closeSession() {
        generation.incrementAndGet()
        startupJob?.cancel()
        startupJob = null
        expiryJob?.cancel()
        expiryJob = null
        val local = server
        server = null
        // NanoHTTPD.stop closes the bound socket and all clients; no permanent/background service.
        local?.stop()
    }

    override fun onCleared() {
        attached = false
        closeSession()
        super.onCleared()
    }

    private fun selectLanIpv4(): String? {
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return null
        val active = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) manager.activeNetwork else null
        return manager.allNetworks.flatMap { network ->
            val capabilities = manager.getNetworkCapabilities(network) ?: return@flatMap emptyList()
            if ((!capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                    !capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) ||
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return@flatMap emptyList()
            manager.getLinkProperties(network)?.linkAddresses.orEmpty().mapNotNull { link ->
                val address = link.address
                if (address !is Inet4Address || address.isLoopbackAddress || address.isAnyLocalAddress ||
                    address.isLinkLocalAddress || address.isMulticastAddress) null
                else (if (network == active) 4 else 0) + (if (address.isSiteLocalAddress) 2 else 0) to address.hostAddress
            }
        }.sortedByDescending { it.first }.firstOrNull()?.second
    }

    private fun qrBitmap(url: String): Bitmap {
        val size = 768
        val matrix = QRCodeWriter().encode(url, BarcodeFormat.QR_CODE, size, size, mapOf(
            EncodeHintType.CHARACTER_SET to "UTF-8",
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
            EncodeHintType.MARGIN to 4,
        ))
        val pixels = IntArray(size * size) { index -> if (matrix[index % size, index / size])
            android.graphics.Color.BLACK else android.graphics.Color.WHITE }
        return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
    }

    private fun secondsLeft(local: PairingServer): Int =
        ((local.expiresAtElapsedMs - SystemClock.elapsedRealtime()).coerceAtLeast(0) + 999L).div(1000L).toInt()

    private data class Setup(val server: PairingServer, val url: String, val bitmap: Bitmap)
    private class NoLanAddress : Exception()
}
