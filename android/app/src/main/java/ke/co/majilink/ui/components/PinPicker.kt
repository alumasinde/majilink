package ke.co.majilink.ui.components

import android.Manifest
import android.annotation.SuppressLint
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority

/**
 * Map for dropping a pin: tap the map, or pull the GPS position. Reports the
 * chosen point through [onPick]; [label] names the marker.
 */
@SuppressLint("MissingPermission")
@Composable
fun PinPicker(
    lat: Double?,
    lng: Double?,
    label: String,
    onPick: (Double, Double) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var error by remember { mutableStateOf<String?>(null) }
    var locating by remember { mutableStateOf(false) }
    var target by remember { mutableStateOf(if (lat != null && lng != null) MapPoint(lat, lng) else null) }
    var zoom by remember { mutableDoubleStateOf(if (lat != null) 16.0 else 13.0) }

    fun apply(fixLat: Double, fixLng: Double) {
        locating = false
        error = null
        target = MapPoint(fixLat, fixLng)
        zoom = 17.0
        onPick(fixLat, fixLng)
    }

    fun capture() {
        locating = true
        val client = LocationServices.getFusedLocationProviderClient(context)
        client.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, null)
            .addOnSuccessListener { fix ->
                if (fix != null) {
                    apply(fix.latitude, fix.longitude)
                } else {
                    // getCurrentLocation often returns null indoors or on a cold start.
                    client.lastLocation
                        .addOnSuccessListener { last ->
                            if (last != null) apply(last.latitude, last.longitude)
                            else {
                                locating = false
                                error = "No GPS fix yet. Tap the map to drop the pin instead."
                            }
                        }
                        .addOnFailureListener {
                            locating = false
                            error = "No GPS fix yet. Tap the map to drop the pin instead."
                        }
                }
            }
            .addOnFailureListener {
                locating = false
                error = "Could not read the GPS position. Tap the map instead."
            }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) capture() else error = "Allow location access, or tap the map to drop the pin."
    }

    Column(modifier.fillMaxWidth()) {
        Text(
            "Tap the map where the water should go, or use your current position.",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(8.dp))
        MajiMap(
            modifier = Modifier
                .fillMaxWidth()
                .height(260.dp),
            cameraTarget = target,
            cameraZoom = zoom,
            markers = if (lat != null && lng != null) listOf(MapMarker(MapPoint(lat, lng), label)) else emptyList(),
            onMapClick = { point ->
                error = null
                onPick(point.lat, point.lng)
            }
        )
        Spacer(Modifier.height(8.dp))
        if (lat != null && lng != null) {
            Text(
                "Pin set at ${"%.5f".format(lat)}, ${"%.5f".format(lng)}",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.primary
            )
        }
        error?.let { Text(it, fontSize = 12.sp, color = MaterialTheme.colorScheme.error) }
        Spacer(Modifier.height(8.dp))
        OutlineAction(
            if (locating) "Finding you…" else "Use my current location",
            icon = Icons.Rounded.MyLocation,
            loading = locating,
            onClick = { permission.launch(Manifest.permission.ACCESS_FINE_LOCATION) },
            modifier = Modifier.fillMaxWidth()
        )
    }
}
