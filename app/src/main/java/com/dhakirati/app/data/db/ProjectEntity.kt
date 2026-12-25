package com.dhakirati.app.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "projects")
data class ProjectEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val name: String,
    val instructions: String = "",
    // قائمة معرّفات الذاكرات المرتبطة مفصولة بفاصلة لتفادي تعقيد المحولات
    val memoryIds: String = ""
) {
    fun parsedMemoryIds(): Set<Long> =
        memoryIds.split(",")
            .mapNotNull { it.trim().toLongOrNull() }
            .toSet()

    companion object {
        fun encodeMemoryIds(ids: Collection<Long>): String =
            ids.distinct().sorted().joinToString(",")
    }
}
