package com.dhakirati.app.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "memories")
data class MemoryEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val text: String,
    val tags: String = "",
    val enabled: Boolean = true,
    val createdAt: Long = System.currentTimeMillis()
)
