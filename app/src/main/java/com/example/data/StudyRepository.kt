package com.example.data

import kotlinx.coroutines.flow.Flow

class StudyRepository(private val studySessionDao: StudySessionDao) {
    val allSessions: Flow<List<StudySession>> = studySessionDao.getAllSessions()

    suspend fun insertSession(session: StudySession) {
        studySessionDao.insertSession(session)
    }
}
