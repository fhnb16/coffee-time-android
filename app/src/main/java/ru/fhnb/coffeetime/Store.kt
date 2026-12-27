package ru.fhnb.coffeetime

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject

private val Context.settings by preferencesDataStore("coffee")
private val key = stringPreferencesKey("options")

internal fun Options.encode(): String = JSONObject().apply {
    put("minutes", minutes)
    put("pinned", pinned)
    put("theme", theme.name)
    put("dynamic", dynamic)
    put("skipUntil", skipUntil)
    put("notificationAsked", notificationAsked)
    put("rules", JSONArray().also { list ->
        rules.forEach { rule ->
            list.put(JSONObject().apply {
                put("id", rule.id)
                put("title", rule.title)
                put("days", JSONArray(rule.days.toList()))
                put("start", rule.start)
                put("end", rule.end)
                put("enabled", rule.enabled)
            })
        }
    })
}.toString()

internal fun decode(value: String): Options = with(JSONObject(value)) {
    val list = getJSONArray("rules")
    Options(
        getInt("minutes"), getBoolean("pinned"), Theme.valueOf(getString("theme")),
        getBoolean("dynamic"), List(list.length()) { index ->
            with(list.getJSONObject(index)) {
                val days = getJSONArray("days")
                Rule(getString("id"), getString("title"),
                    List(days.length()) { days.getInt(it) }.toSet(),
                    getInt("start"), getInt("end"), getBoolean("enabled"))
            }
        }, optLong("skipUntil"), optBoolean("notificationAsked"),
    )
}

internal suspend fun Context.readOptions() = settings.data.first()[key]?.let(::decode) ?: Options()
internal suspend fun Context.saveOptions(value: Options) {
    settings.edit { it[key] = value.encode() }
}
