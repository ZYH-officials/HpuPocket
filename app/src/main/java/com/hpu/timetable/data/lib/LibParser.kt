package com.hpu.timetable.data.lib

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/** 图书馆接口 JSON 解析：字段名按 SPA 实际读取的键来，同时兼容几种常见的包装层 */
object LibParser {

    /** 解析 startTimesForSeat / endTimesForSeat 的时段列表，保留服务端原生 id。 */
    fun parseTimeOptions(root: JSONObject, key: String): List<LibTimeOption> =
        LibTimeOptionsParser.parse(toPlainJson(root), key)

    /** GET /rest/v2/settings：只有布尔 false 才表示无需验证码。 */
    fun parseSettings(root: JSONObject): LibSettings {
        val data = root.optJSONObject("data") ?: error("图书馆设置缺少 data")
        return LibSettingsParser.parse(toPlainJson(data))
    }

    /** 写请求响应只取顶层的 code/status/message，是否成功由纯逻辑分类器判定。 */
    fun parseBookingResponseFields(body: String): LibBookingResponseFields? {
        if (!body.trimStart().startsWith("{")) return null
        val json = try {
            JSONObject(body)
        } catch (_: Exception) {
            return null
        }
        val code = when (val value = json.opt("code")) {
            null, JSONObject.NULL -> ""
            else -> value.toString().trim()
        }
        val status = when (val value = json.opt("status")) {
            null, JSONObject.NULL -> null
            is Boolean -> if (value) "success" else "failure"
            is String -> when (value.trim().lowercase(Locale.ROOT)) {
                "success", "true", "ok", "0" -> "success"
                "fail", "failure", "false" -> "failure"
                else -> value.trim()
            }
            else -> value.toString().trim()
        }
        val message = json.optString("message").ifBlank { json.optString("msg") }
        return LibBookingResponseFields(code = code, status = status, message = message)
    }

    private fun toPlainJson(value: Any?): Any? = when (value) {
        null, JSONObject.NULL -> null
        is JSONObject -> LinkedHashMap<String, Any?>().apply {
            val keys = value.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                put(key, toPlainJson(value.opt(key)))
            }
        }
        is JSONArray -> ArrayList<Any?>().apply {
            for (i in 0 until value.length()) add(toPlainJson(value.opt(i)))
        }
        else -> value
    }

    fun parseFilters(data: JSONObject): LibFilters {
        val dates = ArrayList<String>()
        data.optJSONArray("dates")?.let { arr ->
            for (i in 0 until arr.length()) {
                val value = arr.optString(i).trim()
                if (value.isNotBlank()) dates += value
            }
        }
        val buildings = ArrayList<LibBuilding>()
        data.optJSONArray("buildings")?.let { arr ->
            for (i in 0 until arr.length()) {
                when (val item = arr.opt(i)) {
                    is JSONArray -> {
                        val id = item.optString(0).trim()
                        val name = item.optString(1).trim()
                        if (id.isNotBlank()) buildings += LibBuilding(id, name.ifBlank { id })
                    }
                    is JSONObject -> {
                        val id = str(item, "id").ifBlank { str(item, "value") }
                        val name = str(item, "name").ifBlank { str(item, "label") }
                        if (id.isNotBlank()) buildings += LibBuilding(id, name.ifBlank { id })
                    }
                }
            }
        }
        return LibFilters(dates, buildings)
    }

    fun parseFloors(arr: JSONArray?): List<LibFloor> {
        val out = ArrayList<LibFloor>()
        if (arr == null) return out
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val num = o.optInt("floorNum", o.optInt("floor", 0))
            val name = str(o, "floorName").ifBlank { str(o, "name") }
            out += LibFloor(num, name.ifBlank { num.toString() + " 层" })
        }
        return out
    }

    fun parseRoomStats(arr: JSONArray?): List<LibRoomStats> {
        val out = ArrayList<LibRoomStats>()
        if (arr == null) return out
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val roomId = str(o, "roomId").ifBlank { str(o, "id") }
            if (roomId.isBlank()) continue
            out += LibRoomStats(
                roomId = roomId,
                room = str(o, "room").ifBlank { str(o, "roomName") },
                floor = o.optInt("floor", 0),
                totalSeats = o.optInt("totalSeats", 0),
                free = o.optInt("free", 0),
                reserved = o.optInt("reserved", 0),
                inUse = o.optInt("inUse", 0),
                away = o.optInt("away", 0),
            )
        }
        return out
    }

    fun parseLayout(data: JSONObject): LibLayout {
        val name = str(data, "name").ifBlank { str(data, "roomName") }
        val seats = ArrayList<LibSeat>()
        var maxRow = 0
        var maxCol = 0
        data.optJSONObject("layout")?.let { layout ->
            val keys = layout.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val item = layout.optJSONObject(key) ?: continue
                if (str(item, "type") != "seat") continue
                val number = str(item, "name").trim()
                if (number.isBlank()) continue
                val status = str(item, "status").trim().uppercase(Locale.ROOT)
                val enabled = item.optBoolean("enabled", true) && status != "NOSELECT"
                val local = item.optBoolean("local", false)
                val floor = str(item, "floor")
                    .ifBlank { str(item, "floorName") }
                    .ifBlank { str(item, "floor_name") }
                // 平面图键是 row*1000+col（如 1005 表示第 1 行第 5 列）
                val keyInt = key.toIntOrNull()
                val row = item.optInt("row", keyInt?.div(1000) ?: -1)
                val col = item.optInt("col", keyInt?.rem(1000) ?: -1)
                if (row >= 0) maxRow = maxOf(maxRow, row + 1)
                if (col >= 0) maxCol = maxOf(maxCol, col + 1)
                seats += LibSeat(
                    id = str(item, "id").ifBlank { key },
                    number = number,
                    status = status,
                    enabled = enabled,
                    floor = floor.trim(),
                    available = enabled && !local && (status == "FREE" || status == "YESSELECT"),
                    window = item.optBoolean("window", false),
                    power = item.optBoolean("power", false),
                    computer = item.optBoolean("computer", false),
                    local = local,
                    row = row,
                    col = col,
                )
            }
        }
        seats.sortWith(
            compareBy<LibSeat> { it.number.toIntOrNull() ?: Int.MAX_VALUE }.thenBy { it.number }
        )
        return LibLayout(
            name = name,
            seats = seats,
            rows = maxOf(data.optInt("rows", 0), maxRow),
            cols = maxOf(data.optInt("cols", 0), maxCol),
        )
    }

    /** searchSeats 的 data.seats 是 {座位ID: {...}} 的对象，也兼容数组 */
    fun parseSearchSeats(data: JSONObject): List<LibSeat> {
        val out = ArrayList<LibSeat>()
        data.optJSONObject("seats")?.let { obj ->
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val item = obj.optJSONObject(key) ?: continue
                out += seatFrom(item, key)
            }
        }
        data.optJSONArray("seats")?.let { arr ->
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                out += seatFrom(item, "")
            }
        }
        out.sortWith(
            compareBy<LibSeat> { it.number.toIntOrNull() ?: Int.MAX_VALUE }.thenBy { it.number }
        )
        return out
    }

    private fun seatFrom(item: JSONObject, fallbackId: String): LibSeat {
        val id = str(item, "id").ifBlank { str(item, "seatId").ifBlank { fallbackId } }
        val number = str(item, "name").ifBlank { str(item, "seatName") }
        val status = str(item, "status").trim().uppercase(Locale.ROOT).ifBlank { "FREE" }
        val enabled = item.optBoolean("enabled", true) && status != "NOSELECT"
        val local = item.optBoolean("local", false)
        return LibSeat(
            id = id,
            number = number,
            status = status,
            enabled = enabled,
            floor = str(item, "floor"),
            available = enabled && !local && (status == "FREE" || status == "YESSELECT"),
            window = item.optBoolean("window", false),
            power = item.optBoolean("power", false),
            computer = item.optBoolean("computer", false),
            local = local,
        )
    }

    fun parseUser(data: JSONObject): LibUser {
        val username = str(data, "username").ifBlank { str(data, "account") }
        return LibUser(
            id = str(data, "id"),
            username = username,
            name = str(data, "name").ifBlank { str(data, "realName") }.ifBlank { username },
            lastLogin = str(data, "lastLogin"),
            checkedIn = data.optBoolean("checkdIn", data.optBoolean("checkedIn", false)),
            violationCount = data.optInt("violationCount", 0),
        )
    }

    /** user/reservations：data 可能是数组，也可能是带 reservationStatus 的对象 */
    fun parseCurrentReservations(root: JSONObject): List<LibReservation> {
        val data = root.opt("data") ?: return emptyList()
        if (data == JSONObject.NULL) return emptyList()
        return findReservationObjects(data).map { parseReservation(it) }
    }

    fun parseHistory(root: JSONObject): LibHistory {
        val data = root.opt("data") ?: JSONObject()
        val records = findReservationObjects(data).map { parseReservation(it) }
        val total = findTotal(root) ?: findTotal(data)
        return LibHistory(records, total)
    }

    fun parseViolations(root: JSONObject): List<LibViolation> {
        val data = root.opt("data") ?: return emptyList()
        if (data == JSONObject.NULL) return emptyList()
        val objs = ArrayList<JSONObject>()
        collectObjects(data, objs, depth = 0)
        return objs.map { o ->
            LibViolation(
                id = str(o, "id"),
                date = str(o, "onDate").ifBlank { str(o, "date") }.ifBlank { str(o, "day") },
                type = str(o, "violationType").ifBlank { str(o, "type") },
                reason = str(o, "reason").ifBlank { str(o, "message") },
            )
        }
    }

    private fun findReservationObjects(node: Any?, depth: Int = 0): List<JSONObject> {
        if (node == null || depth > 4) return emptyList()
        if (node is JSONArray) {
            val objs = (0 until node.length()).mapNotNull { node.optJSONObject(it) }
            if (objs.isNotEmpty()) return objs
            for (i in 0 until node.length()) {
                val value = node.opt(i)
                if (value is JSONObject || value is JSONArray) {
                    val found = findReservationObjects(value, depth + 1)
                    if (found.isNotEmpty()) return found
                }
            }
            return emptyList()
        }
        if (node is JSONObject) {
            if (looksLikeReservation(node)) return listOf(node)
            for (key in RESERVATION_WRAPPER_KEYS) {
                val value = node.opt(key)
                if (value is JSONArray || value is JSONObject) {
                    val found = findReservationObjects(value, depth + 1)
                    if (found.isNotEmpty()) return found
                }
            }
        }
        return emptyList()
    }

    private val RESERVATION_WRAPPER_KEYS = listOf(
        "reservations", "records", "rows", "list", "items", "content",
        "data", "result", "pageData", "dataList", "history", "reservationList",
        "reservation", "current", "currentReservation",
    )

    private fun looksLikeReservation(o: JSONObject): Boolean =
        RESERVATION_MARK_KEYS.any { o.has(it) && str(o, it).isNotBlank() }

    private val RESERVATION_MARK_KEYS = listOf(
        "loc", "location", "date", "onDate", "day", "reservationDate", "reserveDate",
        "begin", "beginTime", "start", "startTime", "end", "endTime",
        "seatNumber", "seatNo", "seatID", "seatId",
    )

    private fun parseReservation(o: JSONObject): LibReservation {
        val location = str(o, "loc").ifBlank { str(o, "location") }
        val seat = str(o, "seatNumber").ifBlank { str(o, "seatNo") }
            .ifBlank { str(o, "seat") }.ifBlank { str(o, "seatName") }
            .ifBlank { str(o, "number") }.ifBlank { str(o, "seatID") }
            .ifBlank { str(o, "seatId") }
            .ifBlank { extractSeatNumber(location) }
        return LibReservation(
            id = str(o, "id").ifBlank { str(o, "reservationId") }
                .ifBlank { str(o, "reserveId") }.ifBlank { str(o, "recordId") },
            date = str(o, "date").ifBlank { str(o, "onDate") }.ifBlank { str(o, "day") }
                .ifBlank { str(o, "reservationDate") }.ifBlank { str(o, "reserveDate") },
            begin = str(o, "begin").ifBlank { str(o, "beginTime") }.ifBlank { str(o, "start") }
                .ifBlank { str(o, "startTime") },
            end = str(o, "end").ifBlank { str(o, "endTime") }
                .ifBlank { str(o, "finishTime") }.ifBlank { str(o, "finish") },
            location = location,
            seatNumber = seat,
            status = str(o, "stat").ifBlank { str(o, "status") }.ifBlank { str(o, "state") }
                .ifBlank { str(o, "reservationStatus") }.ifBlank { str(o, "reserveStatus") }
                .ifBlank { str(o, "bookingStatus") },
            receipt = str(o, "receipt"),
            message = str(o, "message"),
            awayBegin = str(o, "awayBegin"),
            awayEnd = str(o, "awayEnd"),
        )
    }

    private fun extractSeatNumber(location: String): String =
        Regex("""(?:座位号|座位|seat)\s*([0-9A-Za-z-]+)""", RegexOption.IGNORE_CASE)
            .find(location)?.groupValues?.get(1).orEmpty()

    private fun findTotal(node: Any?): Int? {
        if (node !is JSONObject) return null
        for (key in listOf("count", "total", "totalCount", "recordsTotal", "rowCount")) {
            if (!node.has(key) || node.isNull(key)) continue
            val value = str(node, key).toIntOrNull()
            if (value != null) return value
        }
        return null
    }

    private fun collectObjects(node: Any?, out: MutableList<JSONObject>, depth: Int) {
        if (node == null || depth > 3) return
        if (node is JSONObject) {
            if (node.has("violationType") || node.has("reason")) {
                out += node
                return
            }
            for (key in listOf("records", "list", "rows", "items", "violations", "data", "content", "result")) {
                val value = node.opt(key)
                if (value is JSONArray || value is JSONObject) collectObjects(value, out, depth + 1)
            }
        } else if (node is JSONArray) {
            for (i in 0 until node.length()) {
                val item = node.opt(i)
                if (item is JSONObject) {
                    out += item
                } else if (item is JSONArray) {
                    collectObjects(item, out, depth + 1)
                }
            }
        }
    }

    private fun str(o: JSONObject, key: String): String {
        if (!o.has(key) || o.isNull(key)) return ""
        val value = o.opt(key) ?: return ""
        if (value is JSONObject) {
            for (k in listOf("name", "title", "text", "value", "code")) {
                val nested = str(value, k)
                if (nested.isNotBlank()) return nested
            }
            return ""
        }
        return value.toString().trim()
    }
}
