package com.example

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.GeminiRepository
import com.example.data.StudyRepository
import com.example.data.StudySession
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class StudyUiState(
    val defaultDurationMinutes: Int = 30,
    val timeRemainingSeconds: Long = 30L * 60,
    val declaredIntent: String = "",
    val isSessionActive: Boolean = false,
    val interruptedAttemptsCount: Int = 0,
    val showInterruptionWarning: Boolean = false,
    val isAuditingIntent: Boolean = false,
    val intentAuditFailed: Boolean = false,
    val adjustedGoalSuggestion: String = "",
    val isPhoneFaceDown: Boolean = true, // default assume true until sensor reports
    val faceDownCount: Int = 0,
    
    // Reflection state
    val showReflectionSheet: Boolean = false,
    val reflectionNotes: String = "",
    val isParsingReflection: Boolean = false,
    val cognitiveObstacleIdentified: String = "",
    val aiUnstuckTip: String = ""
)

class StudyViewModel(private val repository: StudyRepository, private val geminiRepo: GeminiRepository) : ViewModel() {
    private val _uiState = MutableStateFlow(StudyUiState())
    val uiState: StateFlow<StudyUiState> = _uiState.asStateFlow()

    private var timerJob: Job? = null
    private var isAppInForeground: Boolean = true

    fun updateIntent(intent: String) {
        if (!_uiState.value.isSessionActive) {
            _uiState.update { it.copy(declaredIntent = intent, intentAuditFailed = false, adjustedGoalSuggestion = "") }
        }
    }

    fun adjustTime(minutes: Int) {
        if (!_uiState.value.isSessionActive) {
            _uiState.update { state ->
                val newDuration = (state.defaultDurationMinutes + minutes).coerceIn(5, 120)
                state.copy(
                    defaultDurationMinutes = newDuration,
                    timeRemainingSeconds = newDuration * 60L
                )
            }
        }
    }
    
    fun setFaceDownState(isFaceDown: Boolean) {
        _uiState.update { it.copy(isPhoneFaceDown = isFaceDown) }
    }

    fun startSession() {
        if (_uiState.value.declaredIntent.isBlank() || _uiState.value.isSessionActive) return
        
        _uiState.update { it.copy(isAuditingIntent = true) }
        viewModelScope.launch {
            val (passed, suggestion) = geminiRepo.auditIntent(_uiState.value.declaredIntent)
            _uiState.update { it.copy(isAuditingIntent = false) }
            if (passed) {
                _uiState.update { 
                    it.copy(
                        isSessionActive = true, 
                        interruptedAttemptsCount = 0,
                        showInterruptionWarning = false,
                        faceDownCount = 0,
                        intentAuditFailed = false,
                        adjustedGoalSuggestion = ""
                    ) 
                }
                startTimer()
            } else {
                _uiState.update { it.copy(intentAuditFailed = true, adjustedGoalSuggestion = suggestion) }
            }
        }
    }

    private fun startTimer() {
        timerJob?.cancel()
        timerJob = viewModelScope.launch {
            while (_uiState.value.timeRemainingSeconds > 0 && _uiState.value.isSessionActive) {
                delay(1000)
                if (_uiState.value.isPhoneFaceDown) {
                    _uiState.update { 
                        it.copy(
                            timeRemainingSeconds = it.timeRemainingSeconds - 1,
                            faceDownCount = it.faceDownCount + 1
                        )
                    }
                }
            }
            if (_uiState.value.timeRemainingSeconds <= 0 && _uiState.value.isSessionActive) {
                completeSession()
            }
        }
    }

    fun abandonSession() {
        timerJob?.cancel()
        saveSessionToDb(completed = false)
        resetSession()
    }

    private fun completeSession() {
        timerJob?.cancel()
        _uiState.update { it.copy(showReflectionSheet = true) }
    }

    fun updateReflection(notes: String) {
        _uiState.update { it.copy(reflectionNotes = notes) }
    }
    
    fun submitReflection() {
        _uiState.update { it.copy(isParsingReflection = true) }
        viewModelScope.launch {
            val state = _uiState.value
            val result = geminiRepo.parseReflection(
                intentStr = state.declaredIntent,
                reflection = state.reflectionNotes,
                faceDownCount = state.faceDownCount,
                totalTime = state.defaultDurationMinutes * 60L
            )
            
            _uiState.update { 
                it.copy(
                    isParsingReflection = false,
                    cognitiveObstacleIdentified = result.cognitiveObstacleIdentified,
                    aiUnstuckTip = result.aiUnstuckTip
                )
            }
            
            saveSessionToDb(completed = true)
        }
    }

    fun dismissReflectionSheet() {
        resetSession()
    }

    private fun resetSession() {
        _uiState.update {
            it.copy(
                isSessionActive = false,
                timeRemainingSeconds = it.defaultDurationMinutes * 60L,
                declaredIntent = "",
                interruptedAttemptsCount = 0,
                showInterruptionWarning = false,
                showReflectionSheet = false,
                reflectionNotes = "",
                cognitiveObstacleIdentified = "",
                aiUnstuckTip = "",
                faceDownCount = 0,
                intentAuditFailed = false,
                isAuditingIntent = false
            )
        }
    }

    private fun saveSessionToDb(completed: Boolean) {
        val state = _uiState.value
        val efficiency = if (state.interruptedAttemptsCount > 0) {
            maxOf(0, 100 - (state.interruptedAttemptsCount * 25)) 
        } else {
            100
        }
        
        val metric = StudySession(
            declaredIntentTask = state.declaredIntent,
            sessionDurationMinutes = state.defaultDurationMinutes,
            timeRemainingSeconds = state.timeRemainingSeconds,
            isSessionActive = completed,
            interruptedAttemptsCount = state.interruptedAttemptsCount,
            focusEfficiencyPercentage = efficiency,
            reflectionNotes = state.reflectionNotes,
            cognitiveObstacleIdentified = state.cognitiveObstacleIdentified,
            aiUnstuckTip = state.aiUnstuckTip
        )
        viewModelScope.launch {
            repository.insertSession(metric)
        }
    }
    
    fun onAppForegrounded() {
        isAppInForeground = true
        if (_uiState.value.isSessionActive && _uiState.value.interruptedAttemptsCount > 0) {
           _uiState.update { it.copy(showInterruptionWarning = true) }
        }
    }

    fun onAppBackgrounded() {
        isAppInForeground = false
        if (_uiState.value.isSessionActive) {
            _uiState.update { it.copy(interruptedAttemptsCount = it.interruptedAttemptsCount + 1) }
        }
    }
    
    fun dismissWarning() {
        _uiState.update { it.copy(showInterruptionWarning = false) }
    }
}

class StudyViewModelFactory(private val repository: StudyRepository, private val geminiRepo: GeminiRepository) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(StudyViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return StudyViewModel(repository, geminiRepo) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
