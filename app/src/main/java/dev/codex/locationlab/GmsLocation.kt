package dev.codex.locationlab

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource

/**
 * Bridges to Google Play Services' fused location client.
 *
 * Google Maps and most apps that ask for location read this client, not [android.location.LocationManager].
 * It is a separate implementation from the platform `fused` provider and ignores platform test
 * providers entirely, so mocking gps/network/fused leaves those apps on their own estimate. The
 * fused client has its own device-wide mock mode, gated by the same "select mock location app"
 * setting, and that is the only supported way to move them.
 */
class GmsMockLocation(private val context: Context) {
    private val client: FusedLocationProviderClient? =
        runCatching { LocationServices.getFusedLocationProviderClient(context) }.getOrNull()

    @Volatile
    var state: String = STATE_IDLE
        private set

    @Volatile
    var lastError: String? = null
        private set

    val playServicesAvailable: Boolean
        get() = runCatching {
            GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context) == ConnectionResult.SUCCESS
        }.getOrDefault(false)

    /**
     * Asks Play Services to serve only locations this app supplies. The call is asynchronous and
     * fails when GeoShift is not the selected mock-location app, so the outcome lands in [state].
     */
    @SuppressLint("MissingPermission")
    fun engage() {
        val fused = client
        if (fused == null || !playServicesAvailable) {
            state = STATE_UNAVAILABLE
            lastError = "Google Play Services is not available on this device."
            return
        }
        if (!hasFineLocation()) {
            state = STATE_REFUSED
            lastError = "Precise location permission is required for Play Services mock mode."
            return
        }
        if (state == STATE_ENGAGED || state == STATE_ENGAGING) return
        state = STATE_ENGAGING
        runCatching {
            fused.setMockMode(true)
                .addOnSuccessListener {
                    state = STATE_ENGAGED
                    lastError = null
                }
                .addOnFailureListener { failure ->
                    state = STATE_REFUSED
                    lastError = failure.message ?: failure.javaClass.simpleName
                }
        }.onFailure { failure ->
            state = STATE_REFUSED
            lastError = failure.message ?: failure.javaClass.simpleName
        }
    }

    @SuppressLint("MissingPermission")
    fun push(location: Location) {
        val fused = client ?: return
        if (state == STATE_UNAVAILABLE) return
        if (state != STATE_ENGAGED) {
            // Mock mode is asynchronous; keep asking until Play Services accepts or refuses it.
            if (state != STATE_ENGAGING) engage()
            return
        }
        runCatching {
            fused.setMockLocation(Location(location)).addOnFailureListener { failure ->
                state = STATE_REFUSED
                lastError = failure.message ?: failure.javaClass.simpleName
            }
        }.onFailure { failure ->
            state = STATE_REFUSED
            lastError = failure.message ?: failure.javaClass.simpleName
        }
    }

    /**
     * Leaving mock mode on would pin every app on this device to the last mock fix, so this runs on
     * every stop, and defensively at launch in case a previous run was killed.
     */
    @SuppressLint("MissingPermission")
    fun release() {
        val fused = client
        if (fused != null && playServicesAvailable && hasFineLocation()) {
            runCatching { fused.setMockMode(false) }
        }
        state = STATE_IDLE
        lastError = null
    }

    /** The fix Play Services would hand Google Maps right now. Used to verify the spoof end to end. */
    @SuppressLint("MissingPermission")
    fun readBack(onResult: (Location?) -> Unit) {
        val fused = client
        if (fused == null || !hasFineLocation()) {
            onResult(null)
            return
        }
        runCatching {
            fused.lastLocation
                .addOnSuccessListener { onResult(it) }
                .addOnFailureListener { onResult(null) }
        }.onFailure { onResult(null) }
    }

    private fun hasFineLocation() =
        context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    companion object {
        const val STATE_IDLE = "idle"
        const val STATE_ENGAGING = "engaging"
        const val STATE_ENGAGED = "engaged"
        const val STATE_REFUSED = "refused"
        const val STATE_UNAVAILABLE = "unavailable"

        fun describe(state: String, error: String?): String = when (state) {
            STATE_ENGAGED -> "engaged — Play Services apps such as Google Maps are being served the mock fix"
            STATE_ENGAGING -> "starting…"
            STATE_REFUSED -> "refused${error?.let { " — $it" } ?: ""}"
            STATE_UNAVAILABLE -> "unavailable — this device has no Google Play Services, so only platform providers are mocked"
            else -> "not started"
        }
    }
}

/**
 * A real fix from Play Services, which uses Wi-Fi and cell as well as GPS. The platform providers
 * alone routinely return nothing indoors, and `network` no longer exists on some devices.
 */
@SuppressLint("MissingPermission")
fun requestFusedRealLocation(
    context: Context,
    onResult: (Location?) -> Unit
): CancellationTokenSource? {
    if (context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED &&
        context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED
    ) {
        onResult(null)
        return null
    }
    val client = runCatching { LocationServices.getFusedLocationProviderClient(context) }.getOrNull()
        ?: run { onResult(null); return null }
    val cancellation = CancellationTokenSource()
    runCatching {
        client.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, cancellation.token)
            .addOnSuccessListener { onResult(it) }
            .addOnFailureListener { onResult(null) }
    }.onFailure { onResult(null) }
    return cancellation
}
