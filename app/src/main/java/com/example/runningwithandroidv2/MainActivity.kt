package com.example.runningwithandroidv2

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import android.preference.PreferenceManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.runningwithandroidv2.ui.theme.RunningWithAndroidv2Theme
import com.google.android.gms.location.*
import androidx.compose.ui.viewinterop.AndroidView
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.mylocation.GpsMyLocationProvider
import org.osmdroid.views.overlay.mylocation.MyLocationNewOverlay
import org.osmdroid.views.overlay.Polyline
import org.json.JSONArray
import org.json.JSONObject

// ---------- DATA MODEL ----------
data class RunData(
    val distance: Double,
    val duration: Long,
    val avgSpeed: Double,
    val route: List<GeoPoint>,
    var isFavorite: Boolean = false
)

// ---------- MAIN ACTIVITY ----------
class MainActivity : ComponentActivity() {
    private lateinit var fusedLocationClient: FusedLocationProviderClient
    private var locationCallback: LocationCallback? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this)

        setContent {
            RunningWithAndroidv2Theme {
                var currentScreen by remember { mutableStateOf("tracker") }
                var selectedRun by remember { mutableStateOf<RunData?>(null) }

                Surface(Modifier.fillMaxSize()) {
                    when (currentScreen) {
                        "tracker" -> LocationScreen(
                            fusedLocationClient = fusedLocationClient,
                            onCallbackReady = { locationCallback = it },
                            onHistoryClick = { currentScreen = "history" }
                        )

                        "history" -> HistoryScreen(
                            onBack = { currentScreen = "tracker" },
                            selectedRun = selectedRun,
                            onRunSelected = { run -> selectedRun = run }
                        )
                    }
                }
            }
        }
    }

    override fun onPause() {
        super.onPause()
        if (::fusedLocationClient.isInitialized && locationCallback != null) {
            try {
                fusedLocationClient.removeLocationUpdates(locationCallback!!)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }
}

// ---------- LOCATION SCREEN ----------
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocationScreen(
    fusedLocationClient: FusedLocationProviderClient,
    onCallbackReady: (LocationCallback) -> Unit,
    onHistoryClick: () -> Unit
) {
    var latitude by remember { mutableStateOf<Double?>(null) }
    var longitude by remember { mutableStateOf<Double?>(null) }
    var hasPermission by remember { mutableStateOf(false) }

    var isRunning by remember { mutableStateOf(false) }
    var totalDistance by remember { mutableStateOf(0.0) }
    var startTime by remember { mutableStateOf<Long?>(null) }
    var duration by remember { mutableStateOf(0L) }
    var showRecap by remember { mutableStateOf(false) }

    val routePoints = remember { mutableStateListOf<GeoPoint>() }
    val currentZoom = remember { mutableStateOf(16.0) }

    val context = LocalContext.current
    val mapViewState = remember { mutableStateOf<MapView?>(null) }
    val locationOverlayState = remember { mutableStateOf<MyLocationNewOverlay?>(null) }
    val isFollowingUserState = remember { mutableStateOf(true) }
    var isFollowingUser by isFollowingUserState

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> hasPermission = granted }

    LaunchedEffect(Unit) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
            == PackageManager.PERMISSION_GRANTED
        ) hasPermission = true
        else permissionLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
    }

    val locationCallback = remember {
        object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                result.locations.forEach { loc ->
                    latitude = loc.latitude
                    longitude = loc.longitude
                }
            }
        }
    }
    LaunchedEffect(locationCallback) { onCallbackReady(locationCallback) }

    LaunchedEffect(hasPermission) {
        if (hasPermission) {
            val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 2000L).build()
            try {
                fusedLocationClient.requestLocationUpdates(request, locationCallback, context.mainLooper)
            } catch (_: SecurityException) {}
        }
    }

    Box(Modifier.fillMaxSize()) {
        if (!hasPermission) {
            Text("Location permission not granted.", modifier = Modifier.align(Alignment.Center))
        } else {
            // Map View
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    Configuration.getInstance().load(ctx, PreferenceManager.getDefaultSharedPreferences(ctx))
                    MapView(ctx).apply {
                        setTileSource(TileSourceFactory.MAPNIK)
                        setMultiTouchControls(true)

                        val locationOverlay = MyLocationNewOverlay(GpsMyLocationProvider(ctx), this)
                        locationOverlay.enableMyLocation()
                        overlays.add(locationOverlay)
                        locationOverlayState.value = locationOverlay

                        val pathOverlay = Polyline(this)
                        overlays.add(pathOverlay)
                        tag = pathOverlay

                        controller.setZoom(currentZoom.value)
                        controller.setCenter(GeoPoint(50.0755, 14.4378))
                        setOnTouchListener { _, _ -> isFollowingUser = false; false }

                        mapViewState.value = this
                    }
                },
                update = { map ->
                    if (latitude != null && longitude != null) {
                        val point = GeoPoint(latitude!!, longitude!!)
                        if (isRunning) {
                            val path = map.tag as? Polyline
                            path?.addPoint(point)
                            if (routePoints.isEmpty()) routePoints.add(point)
                            else {
                                val dist = routePoints.last().distanceToAsDouble(point)
                                if (dist > 1) totalDistance += dist
                                routePoints.add(point)
                            }
                            startTime?.let { duration = (System.currentTimeMillis() - it) / 1000 }
                        }
                        if (isFollowingUser) map.controller.setCenter(point)
                        map.invalidate()
                    }
                }
            )

            // Info HUD
            Column(
                Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 32.dp)
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.8f))
                    .padding(16.dp)
            ) {
                Text("🏃 Running Tracker", style = MaterialTheme.typography.titleLarge)
                if (isRunning) {
                    Text("Distance: %.2f m".format(totalDistance))
                    Text("Duration: %d s".format(duration))
                } else {
                    Text("Paused", color = MaterialTheme.colorScheme.outline)
                }
            }

            // Recenter + Zoom Out FABs
            FloatingActionButton(
                onClick = {
                    mapViewState.value?.let { map ->
                        locationOverlayState.value?.myLocation?.let {
                            map.controller.animateTo(it)
                            isFollowingUser = true
                        }
                    }
                },
                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                modifier = Modifier.align(Alignment.BottomEnd).padding(bottom = 96.dp, end = 16.dp)
            ) { Text("🎯") }

            FloatingActionButton(
                onClick = { mapViewState.value?.controller?.zoomOut() },
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.align(Alignment.BottomEnd).padding(bottom = 32.dp, end = 16.dp)
            ) { Text("➖") }

            // Start/Stop & History Buttons
            Surface(
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                tonalElevation = 8.dp,
                color = MaterialTheme.colorScheme.surfaceContainerHigh
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        modifier = Modifier.weight(1f),
                        onClick = {
                            val map = mapViewState.value
                            val path = map?.tag as? Polyline
                            if (isRunning) {
                                isRunning = false
                                val endTime = System.currentTimeMillis()
                                startTime?.let { duration = (endTime - it) / 1000 }
                                saveRunToHistory(context, totalDistance, duration, routePoints)
                                path?.setPoints(emptyList())
                                routePoints.clear()
                                map?.invalidate()
                                showRecap = true
                            } else {
                                isRunning = true
                                totalDistance = 0.0
                                duration = 0
                                routePoints.clear()
                                startTime = System.currentTimeMillis()
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isRunning)
                                MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                        )
                    ) {
                        Text(if (isRunning) "⏹ Stop" else "▶ Start")
                    }

                    OutlinedButton(modifier = Modifier.weight(1f), onClick = onHistoryClick) {
                        Text("📜 History")
                    }
                }
            }

            if (showRecap) {
                AlertDialog(
                    onDismissRequest = { showRecap = false },
                    confirmButton = { Button(onClick = { showRecap = false }) { Text("Close") } },
                    title = { Text("🏁 Run Summary") },
                    text = {
                        val distanceKm = totalDistance / 1000.0
                        val avgSpeed = if (duration > 0) distanceKm / (duration / 3600.0) else 0.0
                        Column {
                            Text("Distance: %.2f m".format(totalDistance))
                            Text("Duration: %d s".format(duration))
                            Text("Average speed: %.2f km/h".format(avgSpeed))
                        }
                    }
                )
            }
        }
    }
}

// ---------- HISTORY SCREEN WITH TABS ----------
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    onBack: () -> Unit,
    selectedRun: RunData?,
    onRunSelected: (RunData?) -> Unit
) {
    val context = LocalContext.current
    var runs by remember { mutableStateOf(loadRunsFromHistory(context).toMutableList()) }
    var selectedTab by remember { mutableStateOf(0) }

    Box(Modifier.fillMaxSize()) {
        if (selectedRun == null) {
            Column(Modifier.fillMaxSize().padding(16.dp)) {
                Text("📜 Run History", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(8.dp))

                TabRow(selectedTabIndex = selectedTab) {
                    Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }) { Text("All Runs") }
                    Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }) { Text("Favorites") }
                }

                val filteredRuns =
                    if (selectedTab == 0) runs else runs.filter { it.isFavorite }

                LazyColumn {
                    items(filteredRuns) { run ->
                        var menuExpanded by remember { mutableStateOf(false) }
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                                .clickable { onRunSelected(run) }
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text("Distance: %.2f m".format(run.distance))
                                    Text("Duration: %d s".format(run.duration))
                                    Text("Avg Speed: %.2f km/h".format(run.avgSpeed))
                                }
                                Box {
                                    IconButton(onClick = { menuExpanded = true }) {
                                        Icon(Icons.Default.MoreVert, contentDescription = "Menu")
                                    }
                                    DropdownMenu(
                                        expanded = menuExpanded,
                                        onDismissRequest = { menuExpanded = false }
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text(if (run.isFavorite) "Remove from Favorites" else "Add to Favorites") },
                                            onClick = {
                                                run.isFavorite = !run.isFavorite
                                                saveAllRuns(context, runs)
                                                runs = loadRunsFromHistory(context).toMutableList()
                                                menuExpanded = false
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Delete Run") },
                                            onClick = {
                                                runs.remove(run)
                                                saveAllRuns(context, runs)
                                                menuExpanded = false
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))
                Button(onClick = onBack, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                    Text("⬅ Back")
                }
            }
        } else {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    Configuration.getInstance().load(ctx, PreferenceManager.getDefaultSharedPreferences(ctx))
                    MapView(ctx).apply {
                        setTileSource(TileSourceFactory.MAPNIK)
                        setMultiTouchControls(true)
                        val poly = Polyline(this)
                        poly.setPoints(selectedRun.route)
                        overlays.add(poly)
                        controller.setZoom(16.0)
                        if (selectedRun.route.isNotEmpty()) controller.setCenter(selectedRun.route.first())
                    }
                }
            )
            FloatingActionButton(
                onClick = { onRunSelected(null) },
                modifier = Modifier.align(Alignment.BottomStart).padding(16.dp)
            ) { Text("⬅") }
        }
    }
}

// ---------- STORAGE HELPERS ----------
fun saveRunToHistory(context: Context, distance: Double, duration: Long, route: List<GeoPoint>) {
    val prefs = PreferenceManager.getDefaultSharedPreferences(context)
    val historyJson = prefs.getString("run_history", "[]") ?: "[]"
    val historyArray = JSONArray(historyJson)

    val distanceKm = distance / 1000.0
    val avgSpeed = if (duration > 0) distanceKm / (duration / 3600.0) else 0.0

    val runObj = JSONObject().apply {
        put("distance", distance)
        put("duration", duration)
        put("avgSpeed", avgSpeed)
        put("isFavorite", false)
        val routeArr = JSONArray()
        for (p in route) {
            val point = JSONArray().apply {
                put(p.latitude); put(p.longitude)
            }
            routeArr.put(point)
        }
        put("route", routeArr)
    }

    historyArray.put(runObj)
    prefs.edit().putString("run_history", historyArray.toString()).apply()
}

fun saveAllRuns(context: Context, runs: List<RunData>) {
    val prefs = PreferenceManager.getDefaultSharedPreferences(context)
    val arr = JSONArray()
    for (r in runs) {
        val routeArr = JSONArray()
        for (p in r.route) {
            val point = JSONArray().apply { put(p.latitude); put(p.longitude) }
            routeArr.put(point)
        }
        arr.put(
            JSONObject().apply {
                put("distance", r.distance)
                put("duration", r.duration)
                put("avgSpeed", r.avgSpeed)
                put("isFavorite", r.isFavorite)
                put("route", routeArr)
            }
        )
    }
    prefs.edit().putString("run_history", arr.toString()).apply()
}

fun loadRunsFromHistory(context: Context): List<RunData> {
    val prefs = PreferenceManager.getDefaultSharedPreferences(context)
    val json = prefs.getString("run_history", "[]") ?: "[]"
    val arr = JSONArray(json)
    val list = mutableListOf<RunData>()
    for (i in 0 until arr.length()) {
        val obj = arr.getJSONObject(i)
        val routeArr = obj.getJSONArray("route")
        val routeList = mutableListOf<GeoPoint>()
        for (j in 0 until routeArr.length()) {
            val p = routeArr.getJSONArray(j)
            routeList.add(GeoPoint(p.getDouble(0), p.getDouble(1)))
        }
        list.add(
            RunData(
                distance = obj.getDouble("distance"),
                duration = obj.getLong("duration"),
                avgSpeed = obj.getDouble("avgSpeed"),
                isFavorite = obj.optBoolean("isFavorite", false),
                route = routeList
            )
        )
    }
    return list
}
