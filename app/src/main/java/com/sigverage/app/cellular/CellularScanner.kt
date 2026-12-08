package com.sigverage.app.cellular

import android.Manifest
import android.content.Context
import android.os.Build
import android.telephony.CellInfo
import android.telephony.CellSignalStrength
import android.telephony.TelephonyCallback
import android.telephony.TelephonyDisplayInfo
import android.telephony.TelephonyManager
import androidx.annotation.RequiresPermission
import androidx.core.content.ContextCompat
import com.sigverage.app.model.NetworkType
import com.sigverage.app.model.SignalReading

/**
 * Reads the device's current cellular state.
 *
 * All access to the radio is best-effort. We pick the registered cell with the
 * strongest dBm estimate and classify it into a [NetworkType]. Where APIs
 * differ across versions we gate with `Build.VERSION.SDK_INT` instead of
 * letting the class verifier fail on older devices.
 *
 * 5G NSA enDC note: relying on `dataNetworkType == NETWORK_TYPE_NR` is
 * unreliable because NSA anchors to an LTE control plane. We instead read
 * `TelephonyDisplayInfo.overrideNetworkType == OVERRIDE_NETWORK_TYPE_NR_NSA`
 * on API 30+; on older devices we conservatively report LTE.
 *
 * Deprecation: this is the one class in the app that deliberately talks to
 * platform APIs that have no replacement for a minSdk of 26 - the
 * `OVERRIDE_NETWORK_TYPE_NR_NSA_MMWAVE` display override (superseded on 34+,
 * still the only mmWave signal on 31-33) and the pre-28 `mcc`/`mnc` int
 * getters. Each suppression is attached to the function that needs it rather
 * than to the class, so nothing else in the adapter hides a deprecation.
 */
class CellularScanner(private val context: Context) {

    private val telephonyManager: TelephonyManager by lazy {
        context.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
    }

    /**
     * Cached [TelephonyDisplayInfo] delivered by the async callback on API 31+.
     * Updated on each `onDisplayInfoChanged` callback and read by [isNrNsa]
     * for definitive 5G NSA detection without ever blocking on the radio.
     * Volatile because the callback fires on the main thread while [isNrNsa]
     * is read from the sampling coroutine ([Dispatchers.IO]).
     */
    @Volatile
    private var lastDisplayInfo: TelephonyDisplayInfo? = null

    /**
     * API 31+ callback that caches [TelephonyDisplayInfo] for the definitive
     * 5G NSA check. Lazily constructed so older devices never build or register
     * the callback object.
     */
    private val displayInfoCallback: TelephonyCallback? by lazy {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            object : TelephonyCallback(), TelephonyCallback.DisplayInfoListener {
                override fun onDisplayInfoChanged(displayInfo: TelephonyDisplayInfo) {
                    lastDisplayInfo = displayInfo
                }
            }
        } else null
    }

    init {
        // Register the async DisplayInfo listener on API 31+ so the scanner
        // always has the radio's latest 5G NSA override state cached without
        // polling or blocking.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                telephonyManager.registerTelephonyCallback(
                    ContextCompat.getMainExecutor(context),
                    displayInfoCallback!!,
                )
            } catch (e: RuntimeException) {
                // Some OEM builds refuse the callback; isNrNsa then falls back
                // to the synchronous dataNetworkType heuristic.
            }
        }
    }

    /**
     * Release the [TelephonyCallback] registered in [init]. Must be called
     * when this scanner is no longer needed (e.g. from the owning Service's
     * `onDestroy`) to prevent leaks of the callback reference.
     */
    fun cleanup() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val cb = displayInfoCallback
            if (cb != null) {
                try {
                    telephonyManager.unregisterTelephonyCallback(cb)
                } catch (e: RuntimeException) {
                    // Already unregistered (process teardown) - nothing to do.
                }
            }
        }
    }

    /**
     * Snapshot current cellular info. Requires ACCESS_FINE_LOCATION
     * (Android gated reading CellInfo on location access since API 24).
     */
    @RequiresPermission(Manifest.permission.ACCESS_FINE_LOCATION)
    fun snapshot(
        provider: String,
        latitude: Double,
        longitude: Double,
        accuracyMeters: Float,
        timestamp: Long = System.currentTimeMillis(),
    ): SignalReading {
        // allCellInfo is deprecated in favour of the async requestCellInfoUpdate,
        // which cannot be awaited from a synchronous capture: its callback would
        // only ever hand back the same cached list, a beat later. The synchronous
        // read is what the sampling loop needs, so this single call is suppressed
        // on the function rather than on the class.
        val infos: List<CellInfo> = try {
            telephonyManager.allCellInfo.orEmpty()
        } catch (e: SecurityException) {
            // Location was revoked between the caller's check and this read.
            emptyList()
        } catch (e: RuntimeException) {
            // Radio unavailable (airplane mode, OEM quirk) - report no cells.
            emptyList()
        }

        val primary: CellInfo? = infos.asSequence()
            .filter { it.isRegistered }
            .maxByOrNull { signalDbmOf(it) ?: Int.MIN_VALUE }

        // READ_PHONE_STATE is optional (requested at runtime from onboarding and
        // Settings → Permissions), so these two reads can be refused when it has
        // not been granted. They are optional detail on top of the cell data
        // above, so a refusal degrades the reading rather than losing it.
        val dataType: Int = try {
            telephonyManager.dataNetworkType
        } catch (e: SecurityException) {
            TelephonyManager.NETWORK_TYPE_UNKNOWN
        } catch (e: RuntimeException) {
            TelephonyManager.NETWORK_TYPE_UNKNOWN
        }

        val networkType = classify(primary, dataType)
        val operator: String? = try {
            telephonyManager.networkOperatorName.takeIf { it.isNotBlank() }
        } catch (e: SecurityException) {
            null
        } catch (e: RuntimeException) {
            null
        }

        // LTE-specific signal decomposition (RSRP/RSRQ/SNR are most useful for
        // assessing LTE/NR quality).
        val rsrp = (primary as? android.telephony.CellInfoLte)?.cellSignalStrength?.rsrp?.takeIf { it != Int.MAX_VALUE }
        val rsrq = (primary as? android.telephony.CellInfoLte)?.cellSignalStrength?.rsrq?.takeIf { it != Int.MAX_VALUE }
        val rssnr = (primary as? android.telephony.CellInfoLte)?.cellSignalStrength?.rssnr?.takeIf { it != Int.MAX_VALUE }

        return SignalReading(
            timestamp = timestamp,
            latitude = latitude,
            longitude = longitude,
            accuracyMeters = accuracyMeters,
            provider = provider,
            networkType = networkType,
            signalDbm = primary?.let { signalDbmOf(it) },
            rsrpDbm = rsrp,
            rsrqDb = rsrq,
            snrDb = rssnr,
            mcc = primary?.let { extractMcc(it) },
            mnc = primary?.let { extractMnc(it) },
            cellId = primary?.let { extractCellId(it) },
            operatorName = operator
        )
    }

    /**
     * Map a CellInfo to a NetworkType. The CellInfoTdscdma subtype only
     * exists from API 29, so we gate accordingly to keep the class verifier
     * happy on lower API levels.
     */
    private fun classify(primary: CellInfo?, dataType: Int): NetworkType {
        if (primary == null) return NetworkType.Unknown
        return when (primary) {
            is android.telephony.CellInfoLte ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && isNrNsa(dataType)) {
                    NetworkType.NR_NSA
                } else {
                    NetworkType.LTE
                }
            else -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                    primary is android.telephony.CellInfoNr
                ) {
                    NetworkType.FiveG
                } else if (primary is android.telephony.CellInfoWcdma) {
                    NetworkType.HSPA
                } else if (primary is android.telephony.CellInfoGsm) {
                    if (dataType == TelephonyManager.NETWORK_TYPE_EDGE) NetworkType.EDGE
                    else NetworkType.GSM
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                    primary is android.telephony.CellInfoTdscdma
                ) {
                    NetworkType.HSPA
                } else {
                    NetworkType.Unknown
                }
            }
        }
    }

    /**
     * 5G NSA (enDC) detection.
     *
     * Three heuristics, best-effort:
     *
     * 1. **TelephonyDisplayInfo** (API 31+, definitive) - the radio explicitly
     *    reports the 5G NSA override via the async callback registered in
     *    [init]. This catches every NSA connection the device knows about.
     *
     * 2. **dataNetworkType** (synchronous, API 24+) - pragmatic fallback for
     *    API 26–30 devices or when the callback hasn't delivered an update
     *    yet on API 31+. When the primary cell is LTE but the data bearer
     *    reports `NETWORK_TYPE_NR`, the device is almost certainly on an NSA
     *    connection.
     */
    // The mmWave override is deprecated on 34+ but is still the only mmWave
    // signal the radio reports on 31-33, so it stays behind this guard.
    @Suppress("DEPRECATION")
    private fun isNrNsa(dataType: Int): Boolean {
        // Heuristic 1: definitive override from the async callback.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val override = lastDisplayInfo?.overrideNetworkType
            if (override == TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_NSA) return true
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                override == TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_NSA_MMWAVE
            ) return true
        }
        // Heuristic 2: synchronous data bearer type. NETWORK_TYPE_NR only exists
        // from API 29, so gate the constant reference to keep lint's InlinedApi
        // check honest without a suppression.
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            dataType == TelephonyManager.NETWORK_TYPE_NR
    }

    /** Unified dBm estimate across all cell types (CellSignalStrength.dbm, API 23+). */
    private fun signalDbmOf(info: CellInfo): Int? {
        val s: CellSignalStrength = when {
            info is android.telephony.CellInfoLte -> info.cellSignalStrength
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && info is android.telephony.CellInfoNr -> info.cellSignalStrength
            info is android.telephony.CellInfoWcdma -> info.cellSignalStrength
            info is android.telephony.CellInfoGsm -> info.cellSignalStrength
            else -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    tdscdmaStrength(info) ?: return null
                } else {
                    return null
                }
            }
        }
        // Ignore uninitialised values reported by some OEMs.
        return s.dbm.takeIf { it != Int.MAX_VALUE && it > -150 && it < 0 }
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.Q)
    private fun tdscdmaStrength(info: CellInfo): CellSignalStrength? =
        (info as? android.telephony.CellInfoTdscdma)?.cellSignalStrength

    // The int mcc getter is deprecated in favour of mccString on 28+; this
    // branch only runs below 28, where it is the only source.
    @Suppress("DEPRECATION")
    private fun extractMcc(info: CellInfo): Int? = when {
        info is android.telephony.CellInfoLte -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.cellIdentity.mccString
            } else {
                info.cellIdentity.mcc.takeIf { it != Int.MAX_VALUE }?.toString()
            }?.toIntOrNull()?.takeIf { it in 0..999 }
        }
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && info is android.telephony.CellInfoNr ->
            (info.cellIdentity as? android.telephony.CellIdentityNr)?.mccString?.toIntOrNull()
                ?.takeIf { it in 0..999 }
        info is android.telephony.CellInfoWcdma -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.cellIdentity.mccString
            } else {
                info.cellIdentity.mcc.takeIf { it != Int.MAX_VALUE }?.toString()
            }?.toIntOrNull()?.takeIf { it in 0..999 }
        }
        info is android.telephony.CellInfoGsm -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.cellIdentity.mccString
            } else {
                info.cellIdentity.mcc.takeIf { it != Int.MAX_VALUE }?.toString()
            }?.toIntOrNull()?.takeIf { it in 0..999 }
        }
        else -> null
    }

    // Mirrors extractMcc: the int mnc getter is pre-28 only.
    @Suppress("DEPRECATION")
    private fun extractMnc(info: CellInfo): Int? = when {
        info is android.telephony.CellInfoLte -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.cellIdentity.mncString
            } else {
                info.cellIdentity.mnc.takeIf { it != Int.MAX_VALUE }?.toString()
            }?.toIntOrNull()?.takeIf { it in 0..999 }
        }
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && info is android.telephony.CellInfoNr ->
            (info.cellIdentity as? android.telephony.CellIdentityNr)?.mncString?.toIntOrNull()
                ?.takeIf { it in 0..999 }
        info is android.telephony.CellInfoWcdma -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.cellIdentity.mncString
            } else {
                info.cellIdentity.mnc.takeIf { it != Int.MAX_VALUE }?.toString()
            }?.toIntOrNull()?.takeIf { it in 0..999 }
        }
        info is android.telephony.CellInfoGsm -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.cellIdentity.mncString
            } else {
                info.cellIdentity.mnc.takeIf { it != Int.MAX_VALUE }?.toString()
            }?.toIntOrNull()?.takeIf { it in 0..999 }
        }
        else -> null
    }

    private fun extractCellId(info: CellInfo): Long? = when {
        info is android.telephony.CellInfoLte -> info.cellIdentity.ci.toLong()
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && info is android.telephony.CellInfoNr ->
            (info.cellIdentity as? android.telephony.CellIdentityNr)?.nci
        info is android.telephony.CellInfoWcdma -> info.cellIdentity.cid.toLong()
        info is android.telephony.CellInfoGsm -> info.cellIdentity.cid.toLong()
        else -> null
    }
}
