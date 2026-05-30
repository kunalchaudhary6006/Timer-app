package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "study_sessions")
data class StudySession(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val declaredIntentTask: String,
    val sessionDurationMinutes: Int,
    val timeRemainingSeconds: Long,
    val isSessionActive: Boolean,
    val interruptedAttemptsCount: Int,
    val focusEfficiencyPercentage: Int,
    val reflectionNotes: String = "",
    val cognitiveObstacleIdentified: String = "",
    val aiUnstuckTip: String = "",
    val timestamp: Long = System.currentTimeMillis()
)
