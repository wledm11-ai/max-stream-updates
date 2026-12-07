package com.maxstream.tv.workers

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.maxstream.tv.data.CatalogRepository
import com.maxstream.tv.network.CatalogException
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** The parent owns periodic scheduling, network constraints, and HiltWorkerFactory registration. */
@HiltWorker
class RefreshWorker @AssistedInject constructor(
    @Assisted private val context: Context,
    @Assisted parameters: WorkerParameters,
    private val repository: CatalogRepository
) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        if (!networkAvailable()) return@withContext retryOrFail()
        try {
            val accounts = repository.subscriptions.first()
            var refreshed = 0
            var permanentFailures = 0
            var transientFailures = 0
            // A broken/expired account must not prevent other subscribed providers from being updated.
            for (account in accounts) {
                currentCoroutineContext().ensureActive()
                try {
                    repository.refresh(account.id)
                    refreshed++
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: CatalogException) {
                    if (error.retryable) transientFailures++ else permanentFailures++
                } catch (_: Exception) {
                    currentCoroutineContext().ensureActive()
                    transientFailures++
                }
            }
            if (transientFailures > 0) retryOrFail()
            else Result.success(workDataOf("refreshedAccounts" to refreshed, "failedAccounts" to permanentFailures))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: CatalogException) {
            currentCoroutineContext().ensureActive()
            if (error.retryable) retryOrFail() else Result.failure()
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
            retryOrFail()
        }
    }

    private fun retryOrFail(): Result = if (runAttemptCount < 4) Result.retry() else Result.failure()

    @Suppress("DEPRECATION")
    private fun networkAvailable(): Boolean = try {
        val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        if (connectivity == null) false
        else if (Build.VERSION.SDK_INT >= 23) {
            val network = connectivity.activeNetwork
            val capabilities = network?.let(connectivity::getNetworkCapabilities)
            capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true &&
                capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        } else connectivity.activeNetworkInfo?.isConnected == true
    } catch (_: SecurityException) {
        // WorkManager's CONNECTED constraint remains the authoritative fallback if this permission is absent.
        true
    }
}
