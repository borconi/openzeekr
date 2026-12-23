package com.openzeekr.app.widget

import com.openzeekr.app.net.model.AdditionalStatusVo
import com.openzeekr.app.net.model.BasicVehicleStatusVo
import com.openzeekr.app.net.model.DrivingSafetyStatusVo
import com.openzeekr.app.net.model.ElectricStatusVo
import com.openzeekr.app.net.model.VehicleStatusBean
import org.junit.Assert.*
import org.junit.Test

class WidgetDataTest {
    @Test fun defaultsPreserveExistingLayouts() {
        assertEquals(listOf(Tile.LOCK, Tile.TRUNK), visibleTiles(null, false, false))
        assertEquals(Tile.entries - Tile.FLASH, visibleTiles(null, true, false))
        assertEquals(Tile.entries, visibleTiles(null, true, true))
    }

    @Test fun filterBeforeSizingAndRecoverInvalidSettings() {
        val choices = setOf("FLASH", "SENTRY", "UNKNOWN")
        assertEquals(listOf(Tile.FLASH, Tile.SENTRY), visibleTiles(choices, false, false))
        assertEquals(Tile.entries, visibleTiles(setOf("UNKNOWN"), true, true))
        assertEquals(Tile.entries - Tile.PORT, visibleTiles(Tile.entries.map { it.name }.toSet() - "PORT", true, false))
    }

    @Test fun successfulPollOverridesOptimisticLockAndKeepsSentry() {
        val status = VehicleStatusBean(
            basicVehicleStatus = BasicVehicleStatusVo(distanceToEmpty = "245"),
            additionalVehicleStatus = AdditionalStatusVo(
                drivingSafetyStatus = DrivingSafetyStatusVo(centralLockingStatus = "0"),
                electricVehicleStatus = ElectricStatusVo(
                    stateOfCharge = "", chargeLevel = "65.5", distanceToEmptyOnBatteryOnly = "0", chargerState = "2",
                ),
            ),
            updateTime = 123456L,
        )
        val result = Readings(locked = true, sentry = true).withStatus(status, 600000L)
        assertEquals(Readings("", 65, 245.0, true, false, true, 120000L), result)
    }

    @Test fun preferEvRangeAndSocAndAcceptReportedLock() {
        val status = VehicleStatusBean(
            basicVehicleStatus = BasicVehicleStatusVo(distanceToEmpty = "210"),
            additionalVehicleStatus = AdditionalStatusVo(
                drivingSafetyStatus = DrivingSafetyStatusVo(centralLockingStatus = "1"),
                electricVehicleStatus = ElectricStatusVo(
                    stateOfCharge = "80", chargeLevel = "50", distanceToEmptyOnBatteryOnly = "350.5",
                ),
            ),
        )
        assertEquals(Readings("car", 80, 350.5, false, true, false, 60000L),
            Readings("car", locked = false).withStatus(status, 61000L))
    }

    @Test fun invalidReadingsNeverSuggestUnlockOrInventRange() {
        val status = VehicleStatusBean(
            additionalVehicleStatus = AdditionalStatusVo(
                drivingSafetyStatus = DrivingSafetyStatusVo(centralLockingStatus = "9"),
                electricVehicleStatus = ElectricStatusVo(stateOfCharge = "101", distanceToEmptyOnBatteryOnly = "NaN"),
            ),
        )
        assertEquals(Readings(updated = 60000L), Readings(locked = true).withStatus(status, 61000L))
    }
}
