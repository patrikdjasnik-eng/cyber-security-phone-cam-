package cz.rabbithollow.field

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONObject
import java.time.Instant

data class SavedScan(val raw: String,val format: String,val firstSeen: String)

class DataStore(context: Context): SQLiteOpenHelper(context,"field.db",null,1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE cache (namespace TEXT NOT NULL, item_key TEXT NOT NULL, body TEXT NOT NULL, fetched_at TEXT NOT NULL, PRIMARY KEY(namespace,item_key))")
        db.execSQL("CREATE TABLE scans (id INTEGER PRIMARY KEY AUTOINCREMENT, raw TEXT NOT NULL, format TEXT NOT NULL, first_seen TEXT NOT NULL, UNIQUE(raw,format))")
    }
    override fun onUpgrade(db: SQLiteDatabase,oldVersion: Int,newVersion: Int) = Unit
    fun get(namespace: String,key: String): JSONObject? = readableDatabase.query("cache",arrayOf("body","fetched_at"),"namespace=? AND item_key=?",arrayOf(namespace,key),null,null,null).use {
        if(!it.moveToFirst())null else JSONObject(it.getString(0)).put("cached_at",it.getString(1))
    }
    fun put(namespace: String,key: String,value: JSONObject) {
        writableDatabase.insertWithOnConflict("cache",null,ContentValues().apply {
            put("namespace",namespace);put("item_key",key);put("body",value.toString());put("fetched_at",Instant.now().toString())
        },SQLiteDatabase.CONFLICT_REPLACE)
    }
    fun saveScan(scan: SavedScan): Boolean = writableDatabase.insertWithOnConflict("scans",null,ContentValues().apply {
        put("raw",scan.raw);put("format",scan.format);put("first_seen",scan.firstSeen)
    },SQLiteDatabase.CONFLICT_IGNORE)!=-1L
    fun saveScans(scans: List<SavedScan>) {
        val db=writableDatabase;db.beginTransaction()
        try {scans.forEach {saveScan(it)};db.setTransactionSuccessful()} finally {db.endTransaction()}
    }
    fun scans(): List<SavedScan> = readableDatabase.query("scans",arrayOf("raw","format","first_seen"),null,null,null,null,"id ASC","5000").use {
        buildList { while(it.moveToNext())add(SavedScan(it.getString(0),it.getString(1),it.getString(2))) }
    }
    fun clearScans() { writableDatabase.delete("scans",null,null) }
    fun clearVehicleCache() { writableDatabase.delete("cache","namespace=?",arrayOf("vehicle")) }
}
