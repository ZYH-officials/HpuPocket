package com.hpu.timetable.data.lib

/** 图书馆可选场馆（buildingId + 名称） */
data class LibBuilding(
    val id: String,
    val name: String,
)

/** free/filters：可预约日期和场馆列表 */
data class LibFilters(
    val dates: List<String>,
    val buildings: List<LibBuilding>,
)

data class LibFloor(
    val floorNum: Int,
    val floorName: String,
)

/** room/stats2：某个阅览室当天的座位概况 */
data class LibRoomStats(
    val roomId: String,
    val room: String,
    val floor: Int,
    val totalSeats: Int,
    val free: Int,
    val reserved: Int,
    val inUse: Int,
    val away: Int,
)

/** 一个座位（座位图或按时间段筛选的结果） */
data class LibSeat(
    val id: String,
    val number: String,
    val status: String,
    val enabled: Boolean,
    val floor: String,
    val available: Boolean,
    val window: Boolean = false,
    val power: Boolean = false,
    val computer: Boolean = false,
    /** SPA 的 seat.local=true 只允许馆内触屏机预约，App 必须阻止原生提交。 */
    val local: Boolean = false,
    /** 座位在房间平面图里的行列（来自 layout 的 row*1000+col 键）；筛选接口没有时为 -1 */
    val row: Int = -1,
    val col: Int = -1,
)

data class LibLayout(
    val name: String,
    val seats: List<LibSeat>,
    val rows: Int = 0,
    val cols: Int = 0,
)

data class LibUser(
    val id: String,
    val username: String,
    val name: String,
    val lastLogin: String,
    val checkedIn: Boolean,
    val violationCount: Int,
)

data class LibReservation(
    val id: String,
    val date: String,
    val begin: String,
    val end: String,
    val location: String,
    val seatNumber: String,
    val status: String,
    val receipt: String = "",
    val message: String = "",
    val awayBegin: String = "",
    val awayEnd: String = "",
)

data class LibHistory(
    val reservations: List<LibReservation>,
    val total: Int? = null,
)

data class LibViolation(
    val id: String,
    val date: String,
    val type: String,
    val reason: String,
)
