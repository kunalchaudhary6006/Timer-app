package com.example

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.AppDatabase
import com.example.data.GeminiRepository
import com.example.data.StudyRepository
import com.example.ui.theme.*
import kotlinx.coroutines.delay
import kotlin.math.abs

class MainActivity : ComponentActivity(), SensorEventListener {
    private lateinit var sensorManager: SensorManager
    private var accelerometer: Sensor? = null
    private var toneGenerator: ToneGenerator? = null
    
    // We keep a reference to a ViewModel callback
    private var faceDownCallback: ((Boolean) -> Unit)? = null
    private var isPlayingWarningZone = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val database = AppDatabase.getDatabase(this)
        val repository = StudyRepository(database.studySessionDao())
        val geminiRepo = GeminiRepository()
        val factory = StudyViewModelFactory(repository, geminiRepo)
        
        sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        toneGenerator = ToneGenerator(AudioManager.STREAM_ALARM, 100)

        setContent {
            MyApplicationTheme {
                StudyAppScreen(
                    factory = factory, 
                    enableDnd = this::handleDNDMode, 
                    disableDnd = this::disableDNDMode,
                    registerSensorCallback = { callback -> faceDownCallback = callback },
                    playWarningTone = { play -> handleWarningTone(play) }
                )
            }
        }
    }
    
    private fun handleWarningTone(play: Boolean) {
        if (play && !isPlayingWarningZone) {
            toneGenerator?.startTone(ToneGenerator.TONE_CDMA_EMERGENCY_RINGBACK, 1000)
            isPlayingWarningZone = true
        } else if (!play) {
            isPlayingWarningZone = false
        }
    }

    override fun onResume() {
        super.onResume()
        accelerometer?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
        }
    }

    override fun onPause() {
        super.onPause()
        sensorManager.unregisterListener(this)
        disableDNDMode()
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event?.sensor?.type == Sensor.TYPE_ACCELEROMETER) {
            val z = event.values[2]
            // Standard gravity is ~9.8 on Z when face up, ~ -9.8 when face down
            val isFaceDown = z < -8.0f
            faceDownCallback?.invoke(isFaceDown)
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    private fun handleDNDMode(): Boolean {
        val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (!notificationManager.isNotificationPolicyAccessGranted) {
            val intent = Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
            startActivity(intent)
            return false
        } else {
            try {
                notificationManager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_NONE)
            } catch (e: Exception) { }
            return true
        }
    }

    private fun disableDNDMode() {
        val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (notificationManager.isNotificationPolicyAccessGranted) {
             try {
                notificationManager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
            } catch (e: Exception) {}
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudyAppScreen(
    factory: StudyViewModelFactory, 
    enableDnd: () -> Boolean, 
    disableDnd: () -> Unit,
    registerSensorCallback: ((Boolean) -> Unit) -> Unit,
    playWarningTone: (Boolean) -> Unit
) {
    val viewModel: StudyViewModel = viewModel(factory = factory)
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) {
                viewModel.onAppForegrounded()
            } else if (event == Lifecycle.Event.ON_STOP) {
                viewModel.onAppBackgrounded()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        
        registerSensorCallback { isFaceDown ->
            viewModel.setFaceDownState(isFaceDown)
        }
        
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }
    
    // Manage DND mode reactively to session state changes
    LaunchedEffect(uiState.isSessionActive) {
        if (uiState.isSessionActive) {
            enableDnd()
        } else {
            disableDnd()
        }
    }
    
    LaunchedEffect(uiState.isSessionActive, uiState.isPhoneFaceDown) {
        if (uiState.isSessionActive && !uiState.isPhoneFaceDown) {
            playWarningTone(true)
        } else {
            playWarningTone(false)
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing
    ) { innerPadding ->
        Box(modifier = Modifier
            .fillMaxSize()
            .padding(innerPadding)) {
                
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                // COMPONENT A: THE SENSOR & INTENT GATEWAY
                IntentChamber(
                    declaredIntent = uiState.declaredIntent,
                    isSessionActive = uiState.isSessionActive,
                    isPhoneFaceDown = uiState.isPhoneFaceDown,
                    intentAuditFailed = uiState.intentAuditFailed,
                    adjustedGoalSuggestion = uiState.adjustedGoalSuggestion,
                    onIntentChange = { viewModel.updateIntent(it) }
                )

                // COMPONENT B: THE SOUNDSCAPE MATRIX
                ChronoMatrix(
                    timeRemainingSeconds = uiState.timeRemainingSeconds,
                    totalDurationSeconds = uiState.defaultDurationMinutes * 60L,
                    isSessionActive = uiState.isSessionActive,
                    onAdjustTime = { viewModel.adjustTime(it) }
                )

                // COMPONENT C: THE FOCUS ENGAGEMENT PANEL
                FocusEngagementPanel(
                    isSessionActive = uiState.isSessionActive,
                    intentBlank = uiState.declaredIntent.isBlank(),
                    isAuditing = uiState.isAuditingIntent,
                    onEngage = { 
                        if (enableDnd()) {
                            viewModel.startSession() 
                        }
                    },
                    onAbandon = { viewModel.abandonSession() }
                )
            }
            
            if (uiState.showInterruptionWarning) {
                WarningOverlay(
                    interruptionCount = uiState.interruptedAttemptsCount,
                    onDismiss = { viewModel.dismissWarning() }
                )
            }
        }
        
        if (uiState.showReflectionSheet) {
            ReflectionSheet(
                uiState = uiState,
                onNotesChange = { viewModel.updateReflection(it) },
                onSubmit = { viewModel.submitReflection() },
                onDismiss = { viewModel.dismissReflectionSheet() }
            )
        }
    }
}

@Composable
fun IntentChamber(
    declaredIntent: String,
    isSessionActive: Boolean,
    isPhoneFaceDown: Boolean,
    intentAuditFailed: Boolean,
    adjustedGoalSuggestion: String,
    onIntentChange: (String) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        if (isSessionActive) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "Current Quest:",
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                
                // Sensor Indicator
                val statusColor = if (isPhoneFaceDown) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary
                val statusText = if (isPhoneFaceDown) "Face Down: Shackle Engaged" else "Face Up: Timer Paused"
                
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(modifier = Modifier.size(8.dp).background(statusColor, RoundedCornerShape(50)))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(text = statusText, color = statusColor, style = MaterialTheme.typography.labelSmall)
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = declaredIntent,
                color = MaterialTheme.colorScheme.onBackground,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Light,
                lineHeight = 32.sp
            )
        } else {
            Text(
                text = "What are you studying right now?",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelLarge
            )
            Spacer(modifier = Modifier.height(12.dp))
            
            val borderColor by animateColorAsState(if (intentAuditFailed) MaterialTheme.colorScheme.error else Color.Transparent)
            
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(12.dp))
                    .border(2.dp, borderColor, RoundedCornerShape(12.dp))
                    .padding(16.dp)
            ) {
                if (declaredIntent.isEmpty()) {
                    Text(
                        text = "e.g., Drafting English Essay introduction...",
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                        style = MaterialTheme.typography.bodyLarge
                    )
                }
                BasicTextField(
                    value = declaredIntent,
                    onValueChange = onIntentChange,
                    textStyle = TextStyle(
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Medium
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            
            AnimatedVisibility(visible = intentAuditFailed) {
                Text(
                    text = "Goal rejected. Suggestion: $adjustedGoalSuggestion",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
        }
    }
}

@Composable
fun ChronoMatrix(
    timeRemainingSeconds: Long,
    totalDurationSeconds: Long,
    isSessionActive: Boolean,
    onAdjustTime: (Int) -> Unit
) {
    var audioEnabled by remember { mutableStateOf(false) }

    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        val progress = if (totalDurationSeconds > 0) {
            timeRemainingSeconds.toFloat() / totalDurationSeconds.toFloat()
        } else 0f
        
        val minutes = timeRemainingSeconds / 60
        val seconds = timeRemainingSeconds % 60
        val timeString = String.format("%02d:%02d", minutes, seconds)
        
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(260.dp)) {
            val trackColor = MaterialTheme.colorScheme.surfaceVariant
            val progressColor = MaterialTheme.colorScheme.primary
            
            Canvas(modifier = Modifier.fillMaxSize()) {
                val strokeWidth = 10.dp.toPx()
                drawArc(
                    color = trackColor,
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
                    size = Size(size.width, size.height)
                )
                drawArc(
                    color = progressColor,
                    startAngle = -90f,
                    sweepAngle = -360f * progress, // counter-clockwise drain
                    useCenter = false,
                    style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
                    size = Size(size.width, size.height)
                )
            }
            
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = timeString,
                    color = MaterialTheme.colorScheme.onBackground,
                    fontSize = 64.sp,
                    fontWeight = FontWeight.Light,
                    style = MaterialTheme.typography.displayLarge
                )
                
                AnimatedVisibility(visible = !isSessionActive) {
                    Row(
                        modifier = Modifier.padding(top = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(24.dp)
                    ) {
                        IconButton(
                            onClick = { onAdjustTime(-5) },
                            modifier = Modifier
                                .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(50))
                                .size(40.dp)
                        ) {
                            Text("-", color = MaterialTheme.colorScheme.onSurface, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                        }
                        IconButton(
                            onClick = { onAdjustTime(5) },
                            modifier = Modifier
                                .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(50))
                                .size(40.dp)
                        ) {
                            Text("+", color = MaterialTheme.colorScheme.onSurface, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
        
        Spacer(modifier = Modifier.height(32.dp))
        
        // Soundscape Matrix Toggle
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha=0.5f), RoundedCornerShape(16.dp)).padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Text("Adaptive Focus Audio", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
            Spacer(modifier = Modifier.width(16.dp))
            Switch(
                checked = audioEnabled, 
                onCheckedChange = { audioEnabled = it },
                colors = SwitchDefaults.colors(checkedThumbColor = MaterialTheme.colorScheme.primary, checkedTrackColor = MaterialTheme.colorScheme.primary.copy(alpha=0.3f))
            )
        }
    }
}

@Composable
fun FocusEngagementPanel(
    isSessionActive: Boolean,
    intentBlank: Boolean,
    isAuditing: Boolean,
    onEngage: () -> Unit,
    onAbandon: () -> Unit
) {
    var isPressing by remember { mutableStateOf(false) }
    var pressProgress by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(isPressing) {
        if (isPressing) {
            val steps = 30
            for (i in 1..steps) {
                delay(100) // 100ms * 30 = 3000ms (3 seconds)
                pressProgress = i.toFloat() / steps
            }
            if (pressProgress >= 1f) {
                onAbandon()
                isPressing = false
                pressProgress = 0f
            }
        } else {
            pressProgress = 0f
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(72.dp)
    ) {
        if (!isSessionActive) {
            Button(
                onClick = onEngage,
                enabled = !intentBlank && !isAuditing,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                    disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                ),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                Text(
                    text = if (isAuditing) "AUDITING INTENT..." else "ENGAGE FOCUS BLOCK",
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 2.sp,
                    fontSize = 16.sp
                )
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(16.dp))
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onPress = {
                                isPressing = true
                                tryAwaitRelease()
                                isPressing = false
                            }
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                if (pressProgress > 0) {
                    Box(modifier = Modifier
                        .fillMaxWidth(pressProgress)
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.error, RoundedCornerShape(16.dp))
                        .align(Alignment.CenterStart)
                    )
                }
                
                Text(
                    text = if (isPressing) "HOLD TO ABANDON..." else "ABANDON QUEST",
                    color = if (isPressing) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.error,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 2.sp,
                    fontSize = 16.sp,
                    modifier = Modifier.padding(horizontal = 24.dp)
                )
            }
        }
    }
}

@Composable
fun WarningOverlay(
    interruptionCount: Int,
    onDismiss: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.9f))
            .padding(32.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.background(MaterialTheme.colorScheme.error, RoundedCornerShape(24.dp)).padding(32.dp)
        ) {
            Text(
                text = "FOCUS BREACHED",
                color = MaterialTheme.colorScheme.onError,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Black,
                letterSpacing = 4.sp
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "You left the terminal during an active session.\nInterruptions tracked: $interruptionCount",
                color = MaterialTheme.colorScheme.onError,
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(32.dp))
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.onError,
                    contentColor = MaterialTheme.colorScheme.error
                )
            ) {
                Text(text = "RESUME FOCUS", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReflectionSheet(
    uiState: StudyUiState,
    onNotesChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = { /* Force them to submit or dismiss explicitly via button if we wanted, but standard dismiss is fine */ },
        containerColor = MaterialTheme.colorScheme.surface,
        dragHandle = { BottomSheetDefaults.DragHandle() },
        modifier = Modifier.fillMaxHeight(0.9f)
    ) {
        Column(modifier = Modifier.padding(24.dp).fillMaxSize()) {
            Text(text = "Session Complete", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold)
            Spacer(modifier = Modifier.height(8.dp))
            
            if (uiState.aiUnstuckTip.isEmpty()) {
                Text(text = "What did you accomplish? Did you get stuck?", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(modifier = Modifier.height(16.dp))
                
                BasicTextField(
                    value = uiState.reflectionNotes,
                    onValueChange = onNotesChange,
                    textStyle = TextStyle(color = MaterialTheme.colorScheme.onSurface, fontSize = 16.sp),
                    modifier = Modifier.fillMaxWidth().height(150.dp).background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(12.dp)).padding(16.dp)
                )
                
                Spacer(modifier = Modifier.height(24.dp))
                Button(
                    onClick = onSubmit,
                    enabled = uiState.reflectionNotes.isNotBlank() && !uiState.isParsingReflection,
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) {
                    Text(if (uiState.isParsingReflection) "ANALYZING..." else "SUBMIT REFLECTION", fontWeight = FontWeight.Bold)
                }
            } else {
                // Show AI feedback card
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("AI Copilot Feedback", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(uiState.aiUnstuckTip, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
                        
                        if (uiState.cognitiveObstacleIdentified.isNotEmpty() && uiState.cognitiveObstacleIdentified != "None") {
                            Spacer(modifier = Modifier.height(12.dp))
                            Text("Identified Obstacle: ${uiState.cognitiveObstacleIdentified}", color = MaterialTheme.colorScheme.tertiary, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                
                Spacer(modifier = Modifier.weight(1f))
                Button(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth().height(56.dp)
                ) {
                    Text("CLOSE TERMINAL", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
