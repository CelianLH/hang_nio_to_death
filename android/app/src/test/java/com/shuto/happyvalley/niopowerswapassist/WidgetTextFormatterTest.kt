package com.shuto.happyvalley.niopowerswapassist

import com.shuto.happyvalley.niopowerswapassist.core.widgets.WidgetTextFormatter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class WidgetTextFormatterTest {

    @Test
    fun shortStationNameStripsCommonSuffixesSafely() {
        assertEquals("哈尔滨宜家", WidgetTextFormatter.shortStationName("哈尔滨宜家 蔚来换电站"))
        assertEquals("北京六里桥", WidgetTextFormatter.shortStationName("北京六里桥蔚来换电站"))
        assertEquals("天津红星美凯龙", WidgetTextFormatter.shortStationName("天津红星美凯龙 乐道换电站"))
        assertEquals("戊通码头", WidgetTextFormatter.shortStationName("戊通码头 换电站"))
        assertEquals("蔚来换电站", WidgetTextFormatter.shortStationName("蔚来换电站"))
        assertEquals("", WidgetTextFormatter.shortStationName("   "))
    }

    @Test
    fun formatTempSummaryHandlesNegativeAndMissingValues() {
        assertEquals("内 -7° · 外 -12°", WidgetTextFormatter.formatTempSummary(-6.9, -12.1))
        assertEquals("车内 22°C", WidgetTextFormatter.formatTempSummary(21.6, null))
        assertEquals("车外 -5°C", WidgetTextFormatter.formatTempSummary(null, -5.2))
        assertNull(WidgetTextFormatter.formatTempSummary(null, null))
        assertNull(WidgetTextFormatter.formatTempSummary(Double.NaN, Double.POSITIVE_INFINITY))
    }

    @Test
    fun formatShortLockMapsKnownStates() {
        assertEquals("已锁", WidgetTextFormatter.formatShortLock(1))
        assertEquals("未锁", WidgetTextFormatter.formatShortLock(0))
        assertNull(WidgetTextFormatter.formatShortLock(null))
        assertNull(WidgetTextFormatter.formatShortLock(2))
    }

    @Test
    fun formatQueueAndWaitSummariesWorkAcrossStates() {
        assertEquals("排队 --", WidgetTextFormatter.formatQueueShort(null))
        assertEquals("无需排队", WidgetTextFormatter.formatQueueShort(0))
        assertEquals("前车 2 辆", WidgetTextFormatter.formatQueueShort(2))

        assertEquals("约 12 分", WidgetTextFormatter.formatWaitShort(12, isScannable = true))
        assertEquals("维护中", WidgetTextFormatter.formatWaitShort(0, isScannable = false))
        assertEquals("可换电", WidgetTextFormatter.formatWaitShort(null, isScannable = true))
    }

    @Test
    fun formatSyncHmFormatsPositiveEpochMillis() {
        assertNull(WidgetTextFormatter.formatSyncHm(null))
        assertNull(WidgetTextFormatter.formatSyncHm(0L))
        val sampleMs = 1_765_432_100_000L
        val expected = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(sampleMs))
        assertEquals(expected, WidgetTextFormatter.formatSyncHm(sampleMs))
    }
}
