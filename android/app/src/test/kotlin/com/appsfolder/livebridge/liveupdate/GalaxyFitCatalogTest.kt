package com.kakao.taxi.liveupdate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GalaxyFitCatalogTest {
    @Test fun detectsSevenReleasedLines() {
        assertEquals(GalaxyFitModel.FIT3, GalaxyFitCatalog.detect("Galaxy Fit3"))
        assertEquals(GalaxyFitModel.FIT2, GalaxyFitCatalog.detect("Galaxy Fit2"))
        assertEquals(GalaxyFitModel.FIT, GalaxyFitCatalog.detect("Galaxy Fit"))
        assertEquals(GalaxyFitModel.FIT_E, GalaxyFitCatalog.detect("Galaxy Fit e"))
        assertEquals(GalaxyFitModel.GEAR_FIT2_PRO, GalaxyFitCatalog.detect("Gear Fit2 Pro"))
        assertEquals(GalaxyFitModel.GEAR_FIT2, GalaxyFitCatalog.detect("Gear Fit2"))
        assertEquals(GalaxyFitModel.GEAR_FIT, GalaxyFitCatalog.detect("Gear Fit"))
    }
    @Test fun skuAndDeviceCodes() {
        assertEquals(GalaxyFitModel.FIT3, GalaxyFitCatalog.detect("SM-R390"))
        assertEquals(GalaxyFitModel.FIT3, GalaxyFitCatalog.fromDeviceCode(17192))
        assertEquals(GalaxyFitModel.FIT4, GalaxyFitCatalog.fromDeviceCode(17220))
        assertNull(GalaxyFitCatalog.fromDeviceCode(17201))
    }
    @Test fun genericFitnessIsNotFit() {
        assertNull(GalaxyFitCatalog.detect("Fitness Tracker"))
        assertTrue(GalaxyFitCatalog.isWidgetLabel("Galaxy Fit3 của Cường"))
    }
    @Test fun ratedDaysPerModel() {
        assertEquals(13, GalaxyFitModel.FIT3.ratedDays)
        assertEquals(15, GalaxyFitModel.FIT2.ratedDays)
        assertEquals(7, GalaxyFitModel.FIT.ratedDays)
        assertEquals(6, GalaxyFitModel.FIT_E.ratedDays)
        assertEquals(3, GalaxyFitModel.GEAR_FIT2_PRO.ratedDays)
    }
}
