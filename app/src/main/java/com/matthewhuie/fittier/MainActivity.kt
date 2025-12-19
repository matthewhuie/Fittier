package com.matthewhuie.fittier

import android.app.Application
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import androidx.activity.compose.rememberLauncherForActivityResult

/**
 * DATA MODELS
 */
data class ActivityItem(
    val id: String,
    val type: String,
    val typeConstant: Int,
    val startTime: Instant,
    val duration: Duration?,
    val sourcePackage: String
)

/**
 * VIEWMODEL: Business Logic & Data Fetching
 */
class HealthViewModel(application: Application) : AndroidViewModel(application) {
    private val context = application.applicationContext
    private val healthConnectClient by lazy { HealthConnectClient.getOrCreate(context) }

    var activities by mutableStateOf<List<ActivityItem>>(emptyList())
    var isRefreshing by mutableStateOf(false)
    var permissionsGranted by mutableStateOf(false)

    val requiredPermissions = setOf(
        HealthPermission.getReadPermission(ExerciseSessionRecord::class)
    )

    fun checkPermissions() {
        viewModelScope.launch {
            val granted = healthConnectClient.permissionController.getGrantedPermissions()
            permissionsGranted = granted.containsAll(requiredPermissions)
        }
    }

    fun fetchActivities() {
        if (!permissionsGranted) return

        viewModelScope.launch {
            isRefreshing = true
            try {
                val response = healthConnectClient.readRecords(
                    ReadRecordsRequest(
                        recordType = ExerciseSessionRecord::class,
                        timeRangeFilter = TimeRangeFilter.between(
                            Instant.now().minus(30, ChronoUnit.DAYS),
                            Instant.now()
                        )
                    )
                )

                activities = response.records.map { record ->
                    ActivityItem(
                        id = record.metadata.id,
                        type = mapExerciseType(record.exerciseType),
                        typeConstant = record.exerciseType,
                        startTime = record.startTime,
                        duration = record.endTime?.let { Duration.between(record.startTime, it) },
                        sourcePackage = record.metadata.dataOrigin.packageName
                    )
                }.sortedByDescending { it.startTime }

            } catch (e: Exception) {
                // Log errors
            } finally {
                isRefreshing = false
            }
        }
    }

    private fun mapExerciseType(type: Int): String {
        return when (type) {
            ExerciseSessionRecord.EXERCISE_TYPE_RUNNING -> "Running"
            ExerciseSessionRecord.EXERCISE_TYPE_WALKING -> "Walking"
            ExerciseSessionRecord.EXERCISE_TYPE_BIKING -> "Cycling"
            ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_POOL -> "Pool Swim"
            ExerciseSessionRecord.EXERCISE_TYPE_YOGA -> "Yoga"
            ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING -> "Weightlifting"
            else -> "Workout"
        }
    }
}

/**
 * UI COMPONENTS
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HealthTrackerApp(viewModel: HealthViewModel = viewModel()) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    val requestPermissionLauncher = rememberLauncherForActivityResult(
        PermissionController.createRequestPermissionResultContract()
    ) { granted ->
        viewModel.permissionsGranted = granted.containsAll(viewModel.requiredPermissions)
        if (viewModel.permissionsGranted) viewModel.fetchActivities()
    }

    LaunchedEffect(Unit) {
        viewModel.checkPermissions()
        if (viewModel.permissionsGranted) viewModel.fetchActivities()
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = { Text("Fittier", fontWeight = FontWeight.SemiBold) },
                actions = {
                    IconButton(onClick = { viewModel.fetchActivities() }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh")
                    }
                },
                scrollBehavior = scrollBehavior
            )
        }
    ) { padding ->
        Surface(
            modifier = Modifier.padding(padding).fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            if (!viewModel.permissionsGranted) {
                PermissionRequestState(onGrant = {
                    requestPermissionLauncher.launch(viewModel.requiredPermissions)
                })
            } else if (viewModel.activities.isEmpty() && !viewModel.isRefreshing) {
                EmptyState()
            } else {
                ActivityList(viewModel.activities)
            }
        }
    }
}

@Composable
fun ActivityList(activities: List<ActivityItem>) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp, top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        items(activities) { activity ->
            ActivityCard(activity)
        }
    }
}

@Composable
fun ActivityCard(activity: ActivityItem) {
    val dateFormatter = DateTimeFormatter.ofPattern("EEEE, MMM d")
        .withZone(ZoneId.systemDefault())
    val timeFormatter = DateTimeFormatter.ofPattern("h:mm a")
        .withZone(ZoneId.systemDefault())

    OutlinedCard(
        modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth(),
        colors = CardDefaults.outlinedCardColors(
            containerColor = MaterialTheme.colorScheme.surface
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column {
                    Text(
                        text = activity.type,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = dateFormatter.format(activity.startTime),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = timeFormatter.format(activity.startTime),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                    )
                }

                activity.duration?.let {
                    Text(
                        text = "${it.toMinutes()} min",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            ListItem(
                modifier = Modifier.padding(top = 8.dp),
                headlineContent = {
                    Text(
                        text = "Source",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                },
                supportingContent = {
                    Text(
                        text = activity.sourcePackage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent)
            )
        }
    }
}

@Composable
fun PermissionRequestState(onGrant: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = "Welcome to Fittier",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "We need access to your Health Connect data to visualize your recent activities and fitness trends.",
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(32.dp))
        Button(
            onClick = onGrant,
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(16.dp)
        ) {
            Text("Set up Health Connect")
        }
    }
}

@Composable
fun EmptyState() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                "No activities yet",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                "Records from the last 30 days will appear here.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.outline
            )
        }
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                HealthTrackerApp()
            }
        }
    }
}