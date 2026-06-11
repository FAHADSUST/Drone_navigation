package com.studio71.drone_nav.data.mission

import android.content.Context
import com.studio71.drone_nav.domain.model.Mission
import com.studio71.drone_nav.domain.model.Waypoint
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Local JSON persistence for missions. One file (`missions.json`) in the app's private files dir holds
 * a map of name → mission. Uses `org.json` so the pure `:domain` module stays free of any
 * serialization plugin. Domain models are mapped by hand here (the app layer owns persistence).
 */
class MissionStore(context: Context) {

    private val file: File = File(context.filesDir, FILE_NAME)

    /** Save (or overwrite) a mission under its [Mission.name]. */
    fun save(mission: Mission) {
        val root = readRoot()
        root.put(mission.name, mission.toJson())
        file.writeText(root.toString())
    }

    /** Load a mission by name, or null if absent. */
    fun load(name: String): Mission? {
        val root = readRoot()
        val obj = root.optJSONObject(name) ?: return null
        return obj.toMission(name)
    }

    /** All saved mission names. */
    fun names(): List<String> {
        val root = readRoot()
        return root.keys().asSequence().toList().sorted()
    }

    fun delete(name: String) {
        val root = readRoot()
        root.remove(name)
        file.writeText(root.toString())
    }

    private fun readRoot(): JSONObject =
        if (file.exists()) runCatching { JSONObject(file.readText()) }.getOrDefault(JSONObject())
        else JSONObject()

    private fun Mission.toJson(): JSONObject = JSONObject().apply {
        val arr = JSONArray()
        waypoints.forEach { wp ->
            arr.put(
                JSONObject()
                    .put("lat", wp.latitude)
                    .put("lon", wp.longitude)
                    .put("alt", wp.altitude),
            )
        }
        put("waypoints", arr)
    }

    private fun JSONObject.toMission(name: String): Mission {
        val arr = optJSONArray("waypoints") ?: JSONArray()
        val waypoints = (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            Waypoint(o.getDouble("lat"), o.getDouble("lon"), o.getDouble("alt"))
        }
        return Mission(name = name, waypoints = waypoints)
    }

    private companion object {
        const val FILE_NAME = "missions.json"
    }
}

