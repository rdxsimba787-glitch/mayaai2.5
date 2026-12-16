package com.mrluma.maya.data

import android.content.Context
import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "chats") data class Chat(@PrimaryKey(autoGenerate = true) val id: Long = 0, val title: String, val updated: Long = System.currentTimeMillis())
@Entity(tableName = "messages") data class Msg(@PrimaryKey(autoGenerate = true) val id: Long = 0, val chatId: Long, val role: String, val text: String, val time: Long = System.currentTimeMillis())
@Entity(tableName = "memories") data class Memory(@PrimaryKey(autoGenerate = true) val id: Long = 0, val text: String, val time: Long = System.currentTimeMillis())
@Entity(tableName = "people") data class Person(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String, val phone: String, val relation: String, val app: String)
@Entity(tableName = "reminders") data class Reminder(@PrimaryKey(autoGenerate = true) val id: Long = 0, val title: String, val time: Long, val repeat: String = "NONE", val enabled: Boolean = true)
@Entity(tableName = "expenses") data class Expense(@PrimaryKey(autoGenerate = true) val id: Long = 0, val title: String, val amount: Double, val category: String, val member: String, val date: Long)
@Entity(tableName = "incoming") data class Incoming(@PrimaryKey(autoGenerate = true) val id: Long = 0, val pkg: String, val appName: String, val sender: String, val text: String, val time: Long = System.currentTimeMillis())
@Entity(tableName = "projects") data class Project(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String, val kind: String, val path: String, val time: Long = System.currentTimeMillis())

@Dao
interface MayaDao {
    // chats
    @Query("SELECT * FROM chats ORDER BY updated DESC") fun chats(): Flow<List<Chat>>
    @Query("SELECT * FROM chats WHERE id=:id") suspend fun chat(id: Long): Chat?
    @Query("SELECT * FROM chats WHERE title=:t LIMIT 1") suspend fun chatByTitle(t: String): Chat?
    @Insert suspend fun insertChat(c: Chat): Long
    @Update suspend fun updateChat(c: Chat)
    @Query("DELETE FROM chats WHERE id=:id") suspend fun deleteChat(id: Long)
    @Query("DELETE FROM messages WHERE chatId=:id") suspend fun deleteMsgs(id: Long)
    @Query("SELECT * FROM messages WHERE chatId=:id ORDER BY id") fun msgs(id: Long): Flow<List<Msg>>
    @Query("SELECT * FROM messages WHERE chatId=:id ORDER BY id") suspend fun msgsOnce(id: Long): List<Msg>
    @Insert suspend fun addMsg(m: Msg): Long

    // memories
    @Query("SELECT * FROM memories ORDER BY id DESC") fun memories(): Flow<List<Memory>>
    @Query("SELECT * FROM memories ORDER BY id DESC") suspend fun memoriesOnce(): List<Memory>
    @Insert suspend fun addMemory(m: Memory): Long
    @Update suspend fun updateMemory(m: Memory)
    @Delete suspend fun deleteMemory(m: Memory)

    // people
    @Query("SELECT * FROM people ORDER BY name COLLATE NOCASE") fun people(): Flow<List<Person>>
    @Query("SELECT * FROM people ORDER BY name COLLATE NOCASE") suspend fun peopleOnce(): List<Person>
    @Insert suspend fun addPerson(p: Person): Long
    @Update suspend fun updatePerson(p: Person)
    @Delete suspend fun deletePerson(p: Person)

    // reminders
    @Query("SELECT * FROM reminders ORDER BY time") fun reminders(): Flow<List<Reminder>>
    @Query("SELECT * FROM reminders ORDER BY time") suspend fun remindersOnce(): List<Reminder>
    @Query("SELECT * FROM reminders WHERE id=:id") suspend fun reminder(id: Long): Reminder?
    @Insert suspend fun addReminder(r: Reminder): Long
    @Update suspend fun updateReminder(r: Reminder)
    @Delete suspend fun deleteReminder(r: Reminder)

    // expenses
    @Query("SELECT * FROM expenses ORDER BY date DESC, id DESC") fun expenses(): Flow<List<Expense>>
    @Insert suspend fun addExpense(e: Expense): Long
    @Update suspend fun updateExpense(e: Expense)
    @Delete suspend fun deleteExpense(e: Expense)

    // incoming messages
    @Query("SELECT * FROM incoming ORDER BY id DESC") fun incoming(): Flow<List<Incoming>>
    @Insert suspend fun addIncoming(i: Incoming): Long
    @Query("DELETE FROM incoming WHERE id NOT IN (SELECT id FROM incoming ORDER BY id DESC LIMIT 200)") suspend fun trimIncoming()
    @Query("DELETE FROM incoming") suspend fun clearIncoming()
    @Query("SELECT COUNT(*) FROM incoming") fun incomingCount(): Flow<Int>

    // projects
    @Query("SELECT * FROM projects ORDER BY time DESC") fun projects(): Flow<List<Project>>
    @Insert suspend fun addProject(p: Project): Long
    @Delete suspend fun deleteProject(p: Project)
}

@Database(
    entities = [Chat::class, Msg::class, Memory::class, Person::class, Reminder::class, Expense::class, Incoming::class, Project::class],
    version = 1, exportSchema = false
)
abstract class MayaDb : RoomDatabase() {
    abstract fun dao(): MayaDao
    companion object {
        fun build(ctx: Context): MayaDb = Room.databaseBuilder(ctx, MayaDb::class.java, "maya.db").fallbackToDestructiveMigration().build()
    }
}
