package com.example.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.example.data.local.entity.GroupDayEntity
import com.example.data.local.entity.GroupEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface GroupDao {
    @Query("SELECT * FROM groups WHERE teacherId = :teacherId ORDER BY name ASC")
    fun observeGroupsByTeacher(teacherId: String): Flow<List<GroupEntity>>

    @Query("SELECT * FROM groups WHERE teacherId = :teacherId AND id = :groupId LIMIT 1")
    suspend fun getGroupById(teacherId: String, groupId: String): GroupEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertGroup(entity: GroupEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertGroups(entities: List<GroupEntity>)

    @Query("UPDATE groups SET active = :active WHERE teacherId = :teacherId AND id = :groupId")
    suspend fun setGroupActive(teacherId: String, groupId: String, active: Boolean)

    @Query("DELETE FROM groups WHERE teacherId = :teacherId AND id = :groupId")
    suspend fun deleteGroupById(teacherId: String, groupId: String)
}

@Dao
interface GroupDayDao {
    @Query("SELECT * FROM group_days WHERE teacherId = :teacherId")
    fun observeGroupDaysByTeacher(teacherId: String): Flow<List<GroupDayEntity>>

    @Query("SELECT * FROM group_days WHERE teacherId = :teacherId")
    suspend fun getGroupDaysByTeacher(teacherId: String): List<GroupDayEntity>

    @Query("SELECT * FROM group_days WHERE teacherId = :teacherId AND groupId = :groupId")
    suspend fun getGroupDaysForGroupSync(teacherId: String, groupId: String): List<GroupDayEntity>

    @Query("DELETE FROM group_days WHERE teacherId = :teacherId AND groupId = :groupId")
    suspend fun deleteGroupDaysForTeacher(teacherId: String, groupId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertGroupDays(days: List<GroupDayEntity>)

    @Transaction
    suspend fun replaceGroupDaysForTeacher(teacherId: String, groupId: String, days: List<GroupDayEntity>) {
        deleteGroupDaysForTeacher(teacherId, groupId)
        val scopedDays = days
            .filter { it.teacherId == teacherId && it.groupId == groupId }
            .distinctBy { Triple(it.teacherId, it.groupId, it.dayOfWeek) }
        if (scopedDays.isNotEmpty()) {
            insertGroupDays(scopedDays)
        }
    }
}
