package app.awo.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONObject

/** One saved thing: its JSON, its place in a hand-sorted list, and when it was last written. */
data class Doc(val id: String, val json: JSONObject, val pos: Double, val at: Long)

/**
 * Everything the app keeps, in one SQLite table of small JSON documents, grouped by kind. Looks, recipes of
 * saved copies, photo analyses and batches all have the same shape, so new kinds never need a migration.
 */
class Store private constructor(context: Context) : SQLiteOpenHelper(context, "awo.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE docs(kind TEXT NOT NULL, id TEXT NOT NULL, json TEXT NOT NULL, pos REAL NOT NULL DEFAULT 0, at INTEGER NOT NULL, PRIMARY KEY(kind, id)) WITHOUT ROWID")
    }
    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) {}

    @Synchronized fun put(kind: String, id: String, json: JSONObject, pos: Double = 0.0, at: Long = System.currentTimeMillis()) {
        val v = ContentValues(5)
        v.put("kind", kind); v.put("id", id); v.put("json", json.toString()); v.put("pos", pos); v.put("at", at)
        writableDatabase.insertWithOnConflict("docs", null, v, SQLiteDatabase.CONFLICT_REPLACE)
    }

    @Synchronized fun get(kind: String, id: String): Doc? = query("kind=? AND id=?", arrayOf(kind, id)).firstOrNull()
    @Synchronized fun all(kind: String): List<Doc> = query("kind=?", arrayOf(kind))
    @Synchronized fun delete(kind: String, id: String) { writableDatabase.delete("docs", "kind=? AND id=?", arrayOf(kind, id)) }
    @Synchronized fun clear(kind: String) { writableDatabase.delete("docs", "kind=?", arrayOf(kind)) }

    private fun query(where: String, args: Array<String>): List<Doc> = readableDatabase.query("docs", arrayOf("id", "json", "pos", "at"), where, args, null, null, "pos, at").use { c ->
        buildList { while (c.moveToNext()) runCatching { add(Doc(c.getString(0), JSONObject(c.getString(1)), c.getDouble(2), c.getLong(3))) } }
    }

    companion object {
        const val LOOK = "look"; const val COPY = "copy"; const val ANALYSIS = "analysis"; const val BATCH = "batch"; const val PAIR = "pair"; const val AUTO = "auto"
        @Volatile private var one: Store? = null
        operator fun invoke(context: Context): Store = one ?: synchronized(this) { one ?: Store(context.applicationContext).also { one = it } }
    }
}
