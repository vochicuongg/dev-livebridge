package com.kakao.taxi.liveupdate

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HeadphonesCapsuleEnablePolicyTest {

    private val soundpeats = ConnectedDeviceInfo(
        address = "AA:BB:CC:DD:EE:21",
        name = "SOUNDPEATS Air3 Deluxe HS",
        kind = ConnectedDeviceKind.HEADPHONES,
        batteryLevel = 70
    )
    private val soundcore = ConnectedDeviceInfo(
        address = "AA:BB:CC:DD:EE:22",
        name = "soundcore R50i",
        kind = ConnectedDeviceKind.HEADPHONES,
        batteryLevel = 82
    )
    private val buds3 = ConnectedDeviceInfo(
        address = "AA:BB:CC:DD:EE:23",
        name = "Buds3 của Chí Cường",
        kind = ConnectedDeviceKind.BUDS,
        budsModel = GalaxyBudsModel.BUDS3
    )
    private val watch = ConnectedDeviceInfo(
        address = "AA:BB:CC:DD:EE:24",
        name = "Galaxy Watch FE",
        kind = ConnectedDeviceKind.WATCH
    )

    @Test fun existingBudsEnableReadiesOtherHeadphones() {
        // Headphones setup is general: installed and enabled
        // before this round, the stored Buds key alone
        // readies SOUNDPEATS, with no fresh toggle.
        assertTrue(
            HeadphonesCapsuleEnablePolicy.isEnabled(
                soundpeats,
                enabledKeys = setOf("buds:AA:BB:CC:DD:EE:23:BUDS3"),
                disabledKeys = emptySet()
            )
        )
        // A renamed Galaxy pair enabled as UNKNOWN counts too.
        assertTrue(
            HeadphonesCapsuleEnablePolicy.isEnabled(
                soundpeats,
                enabledKeys = setOf("buds:unknown:văn thái"),
                disabledKeys = emptySet()
            )
        )
    }

    @Test fun newUserEnablesFirstPairManually() {
        // Fresh setup: nothing stored, nothing inherited.
        assertFalse(
            HeadphonesCapsuleEnablePolicy.isEnabled(
                soundpeats,
                enabledKeys = emptySet(),
                disabledKeys = emptySet()
            )
        )
        // First manual setup on Tai nghe khác readies the
        // next pair without another toggle, other or Buds.
        assertTrue(
            HeadphonesCapsuleEnablePolicy.isEnabled(
                soundcore,
                enabledKeys = setOf(soundpeats.capsuleKey),
                disabledKeys = emptySet()
            )
        )
        assertTrue(
            HeadphonesCapsuleEnablePolicy.isEnabled(
                buds3,
                enabledKeys = setOf(soundpeats.capsuleKey),
                disabledKeys = emptySet()
            )
        )
        // A new user has not set Buds up either.
        assertFalse(
            HeadphonesCapsuleEnablePolicy.isEnabled(
                buds3,
                enabledKeys = emptySet(),
                disabledKeys = emptySet()
            )
        )
    }

    @Test fun explicitOffWinsOverInheritedSetup() {
        assertFalse(
            HeadphonesCapsuleEnablePolicy.isEnabled(
                soundpeats,
                enabledKeys = setOf("buds:AA:BB:CC:DD:EE:23:BUDS3"),
                disabledKeys = setOf(soundpeats.capsuleKey)
            )
        )
        // The old misread Galaxy Buds UNKNOWN form of the
        // same pair is an opt-out too.
        assertFalse(
            HeadphonesCapsuleEnablePolicy.isEnabled(
                soundpeats,
                enabledKeys = setOf("buds:AA:BB:CC:DD:EE:23:BUDS3"),
                disabledKeys = setOf(
                    "buds:unknown:soundpeats air3 deluxe hs"
                )
            )
        )
        // Opting one pair out does not block another pair.
        assertTrue(
            HeadphonesCapsuleEnablePolicy.isEnabled(
                soundcore,
                enabledKeys = setOf("buds:AA:BB:CC:DD:EE:23:BUDS3"),
                disabledKeys = setOf(soundpeats.capsuleKey)
            )
        )
        // The same opt-out applies to a Galaxy Buds pair:
        // a general setup from Tai nghe khác must not
        // resurrect a Buds pair switched off by hand.
        assertFalse(
            HeadphonesCapsuleEnablePolicy.isEnabled(
                buds3,
                enabledKeys = setOf(soundpeats.capsuleKey),
                disabledKeys = setOf(buds3.capsuleKey)
            )
        )
        // ...and opting Buds out does not block the other
        // pair that provided the general setup.
        assertTrue(
            HeadphonesCapsuleEnablePolicy.isEnabled(
                soundpeats,
                enabledKeys = setOf(soundpeats.capsuleKey),
                disabledKeys = setOf(buds3.capsuleKey)
            )
        )
        // Re-enabling Buds under its canonical key is not
        // trapped by a stale UNKNOWN-variant opt-out.
        assertTrue(
            HeadphonesCapsuleEnablePolicy.isEnabled(
                buds3,
                enabledKeys = setOf(buds3.capsuleKey),
                disabledKeys = setOf("buds:unknown:buds3 của chí cường")
            )
        )
    }

    @Test fun explicitOtherEnableSurvivesWithoutBuds() {
        assertTrue(
            HeadphonesCapsuleEnablePolicy.isEnabled(
                soundpeats,
                enabledKeys = setOf(soundpeats.capsuleKey),
                disabledKeys = emptySet()
            )
        )
        // Enabled while misread as Galaxy Buds UNKNOWN: the
        // choice still carries into Tai nghe khác.
        assertTrue(
            HeadphonesCapsuleEnablePolicy.isEnabled(
                soundpeats,
                enabledKeys = setOf(
                    "buds:unknown:soundpeats air3 deluxe hs"
                ),
                disabledKeys = emptySet()
            )
        )
    }

    @Test fun generalSetupIsHeadphonesOnly() {
        // No distinction between Buds and Tai nghe khác:
        // either stored setup readies the other side.
        assertTrue(
            HeadphonesCapsuleEnablePolicy.isEnabled(
                buds3,
                enabledKeys = setOf(soundpeats.capsuleKey),
                disabledKeys = emptySet()
            )
        )
        assertTrue(
            HeadphonesCapsuleEnablePolicy.isEnabled(
                soundpeats,
                enabledKeys = setOf(buds3.capsuleKey),
                disabledKeys = emptySet()
            )
        )
        // A Watch toggle is not a headphones setup, and a
        // Buds setup does not enable the Watch either.
        assertFalse(
            HeadphonesCapsuleEnablePolicy.isEnabled(
                soundpeats,
                enabledKeys = setOf(watch.capsuleKey),
                disabledKeys = emptySet()
            )
        )
        assertFalse(
            HeadphonesCapsuleEnablePolicy.isEnabled(
                watch,
                enabledKeys = setOf("buds:AA:BB:CC:DD:EE:23:BUDS3"),
                disabledKeys = emptySet()
            )
        )
    }

    @Test fun simulatorEnableIsNotManualSetup() {
        assertFalse(
            HeadphonesCapsuleEnablePolicy.isEnabled(
                soundpeats,
                enabledKeys = setOf(
                    "buds:${GalaxyBudsSimulator.ADDRESS}:BUDS3"
                ),
                disabledKeys = emptySet()
            )
        )
        assertFalse(
            HeadphonesCapsuleEnablePolicy.isEnabled(
                buds3,
                enabledKeys = setOf(
                    "buds:${GalaxyBudsSimulator.ADDRESS}:BUDS3"
                ),
                disabledKeys = emptySet()
            )
        )
    }

    @Test fun keyOnlyFormMatchesGeneralSetup() {
        // Either stored key readies the other side by key.
        assertTrue(
            HeadphonesCapsuleEnablePolicy.isEnabled(
                buds3.capsuleKey,
                enabledKeys = setOf(soundpeats.capsuleKey),
                disabledKeys = emptySet()
            )
        )
        assertTrue(
            HeadphonesCapsuleEnablePolicy.isEnabled(
                soundpeats.capsuleKey,
                enabledKeys = setOf(buds3.capsuleKey),
                disabledKeys = emptySet()
            )
        )
        // Exact opt-out wins on both sides.
        assertFalse(
            HeadphonesCapsuleEnablePolicy.isEnabled(
                buds3.capsuleKey,
                enabledKeys = setOf(soundpeats.capsuleKey),
                disabledKeys = setOf(buds3.capsuleKey)
            )
        )
        assertFalse(
            HeadphonesCapsuleEnablePolicy.isEnabled(
                soundpeats.capsuleKey,
                enabledKeys = setOf(buds3.capsuleKey),
                disabledKeys = setOf(soundpeats.capsuleKey)
            )
        )
        // Watch keys never inherit the headphones setup.
        assertFalse(
            HeadphonesCapsuleEnablePolicy.isEnabled(
                watch.capsuleKey,
                enabledKeys = setOf(buds3.capsuleKey),
                disabledKeys = emptySet()
            )
        )
    }
}
