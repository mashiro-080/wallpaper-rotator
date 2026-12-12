package com.pad8.wallpaper

/** id 用于已保存的启动页，不能随展示顺序变化。所有模块入口共用 ordered。 */
internal enum class AppModule(
    val id: Int, val title: String, val subtitle: String, val drawableRes: Int, val lightTint: Long
) {
    WALLPAPER(0, "壁纸", "轮播与分组", R.drawable.mascot_wallpaper, 0xFFF1ECFD),
    MEMO(1, "记事", "待办与备忘", R.drawable.mascot_memo, 0xFFEBF0FD),
    BILL(2, "记账", "支出与统计", R.drawable.mascot_bill, 0xFFFBEEF5),
    SETTINGS(3, "设置", "主题与偏好", R.drawable.mascot_settings, 0xFFF0EFF8),
    CALENDAR(4, "日历", "行程与日期", R.drawable.mascot_calendar, 0xFFEDE2FC);

    companion object {
        val ordered = entries.filterNot { it == SETTINGS } + SETTINGS
        private val byId = entries.associateBy { it.id }.also { check(it.size == entries.size) }
        fun fromId(id: Int) = byId[id] ?: WALLPAPER
    }
}
