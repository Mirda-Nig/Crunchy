package com.example.crunchy

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class Group(val id: String, val name: String, val codes: List<String>)

/** Skupiny a kódy, uložené jako JSON v SharedPreferences. */
class Store(context: Context) {
    private val prefs = context.getSharedPreferences("crunchy", Context.MODE_PRIVATE)

    var groups by mutableStateOf(load())
        private set

    private fun load(): List<Group> = runCatching {
        val arr = JSONArray(prefs.getString("groups", "[]"))
        List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            val c = o.getJSONArray("codes")
            Group(o.getString("id"), o.getString("name"), List(c.length()) { c.getString(it) })
        }
    }.getOrDefault(emptyList())

    private fun commit(new: List<Group>) {
        groups = new
        val arr = JSONArray()
        new.forEach { g ->
            arr.put(
                JSONObject().put("id", g.id).put("name", g.name)
                    .put("codes", JSONArray(g.codes))
            )
        }
        prefs.edit().putString("groups", arr.toString()).apply()
    }

    private fun change(id: String, f: (Group) -> Group) =
        commit(groups.map { if (it.id == id) f(it) else it })

    fun addGroup(name: String): String {
        val g = Group(UUID.randomUUID().toString(), name.trim().ifEmpty { "Skupina" }, emptyList())
        commit(groups + g)
        return g.id
    }

    fun renameGroup(id: String, name: String) =
        change(id) { it.copy(name = name.trim().ifEmpty { it.name }) }

    fun deleteGroup(id: String) = commit(groups.filterNot { it.id == id })

    /** Vrací false, když už kód ve skupině je. */
    fun addCode(id: String, code: String, allowDuplicates: Boolean): Boolean {
        val g = groups.firstOrNull { it.id == id } ?: return false
        if (!allowDuplicates && code in g.codes) return false
        change(id) { it.copy(codes = it.codes + code) }
        return true
    }

    fun removeCode(id: String, index: Int) =
        change(id) { it.copy(codes = it.codes.filterIndexed { i, _ -> i != index }) }

    fun clearCodes(id: String) = change(id) { it.copy(codes = emptyList()) }
}
