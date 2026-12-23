package vn.hudbridge.core

import org.json.JSONObject

/** Đọc kết quả JSON của Overpass API thành [OsmRoads]. */
object OverpassParser {
    fun parse(json: String): OsmRoads {
        val elements = JSONObject(json).optJSONArray("elements") ?: return OsmRoads(emptyList(), emptyList())
        val ways = ArrayList<OsmRoads.Way>()
        val cams = ArrayList<OsmRoads.Camera>()
        for (i in 0 until elements.length()) {
            val e = elements.optJSONObject(i) ?: continue
            val tags = e.optJSONObject("tags")
            when (e.optString("type")) {
                "way" -> {
                    val limit = OsmRoads.parseMaxspeed(tags?.optString("maxspeed")) ?: continue
                    val geom = e.optJSONArray("geometry") ?: continue
                    val pts = (0 until geom.length()).mapNotNull { j ->
                        geom.optJSONObject(j)?.let { OsmRoads.Point(it.optDouble("lat"), it.optDouble("lon")) }
                    }
                    if (pts.size >= 2) ways += OsmRoads.Way(pts, limit, OsmRoads.parseOneway(tags?.optString("oneway")))
                }
                "node" -> {
                    if (tags?.optString("highway") != "speed_camera") continue
                    cams += OsmRoads.Camera(
                        OsmRoads.Point(e.optDouble("lat"), e.optDouble("lon")),
                        OsmRoads.parseMaxspeed(tags.optString("maxspeed")),
                    )
                }
            }
        }
        return OsmRoads(ways, cams)
    }
}
