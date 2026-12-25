package com.dhakirati.app.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "personas")
data class PersonaEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val name: String,
    val emoji: String,
    val description: String,
    val instructions: String,
    val isPreset: Boolean = true
)
