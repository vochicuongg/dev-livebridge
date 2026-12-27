package com.kakao.taxi.liveupdate

import android.bluetooth.BluetoothClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HeadphonesClassificationTest {

    @Test fun otherBrandEarbudsClassifyAsHeadphones() {
        // Round 636: display-only Now Bar for non-Galaxy
        // headphones/earbuds, recognised by name even when
        // the Bluetooth class is generic.
        assertEquals(
            ConnectedDeviceKind.HEADPHONES,
            ConnectedDeviceScanner.classify("AirPods Pro", null)
        )
        assertEquals(
            ConnectedDeviceKind.HEADPHONES,
            ConnectedDeviceScanner.classify("soundcore K20i", null)
        )
        assertEquals(
            ConnectedDeviceKind.HEADPHONES,
            ConnectedDeviceScanner.classify("Redmi Buds 5", null)
        )
        assertEquals(
            ConnectedDeviceKind.HEADPHONES,
            ConnectedDeviceScanner.classify("WH-1000XM5", null)
        )
        assertTrue(
            ConnectedDeviceScanner.isHeadphonesName("JBL Tune Buds")
        )
    }

    @Test fun everyOtherHeadphoneLineClassifiesAsHeadphones() {
        // Round 637: all brands/form factors, not a short
        // whitelist. Earbuds, over-ear, gaming and office
        // headsets all land in Tai nghe khác.
        val names = listOf(
            "soundcore R50i của Thùy Linh",
            "AirPods Max",
            "Sony WH-1000XM5",
            "Bose QuietComfort Ultra",
            "JBL Tune 770NC",
            "Beats Studio Pro",
            "Sennheiser Momentum 4",
            "Jabra Elite 10",
            "Marshall Major V",
            "Xiaomi Buds3",
            "Huawei FreeBuds Pro",
            "OPPO Enco Air",
            "Nothing Ear",
            "Pixel Buds Pro",
            "Baseus Bowie M2",
            "Edifier W820NB",
            "QCY T13",
            "Anker Life Q30",
            "Logitech Zone Wireless Headset",
            "Razer BlackShark V2",
            "EarFun Air Pro",
            "TOZO T6",
            "Creative Zen Air",
            "Audio-Technica ATH-M50xBT2",
            "SOUNDPEATS Air3 Deluxe HS"
        )
        for (name in names) {
            assertEquals(
                name,
                ConnectedDeviceKind.HEADPHONES,
                ConnectedDeviceScanner.classify(name, null)
            )
        }
    }

    @Test fun genericSppDoesNotMakeOtherBrandsGalaxyBuds() {
        // Round 637 feedback: soundcore R50i showed as
        // Galaxy Buds, Trái/Phải/Hộp --, setup pill. The
        // generic Serial Port UUID is not Samsung proof.
        val genericSpp = listOf(
            GalaxyBudsModel.SPP_STANDARD_UUID
        )
        assertFalse(
            GalaxyBudsModel.hasProvenSamsungServiceUuid(
                genericSpp
            )
        )
        assertNull(
            ConnectedDeviceScanner.acceptedBudsIdentity(
                rawName = "soundcore R50i",
                alias = "soundcore R50i của Thùy Linh",
                serviceUuids = genericSpp
            )
        )
        assertNull(
            ConnectedDeviceScanner.acceptedBudsIdentity(
                rawName = "Xiaomi Buds3",
                alias = null,
                serviceUuids = genericSpp
            )
        )
        assertNull(
            ConnectedDeviceScanner.acceptedBudsIdentity(
                rawName = "Sony WH-1000XM5",
                alias = null,
                serviceUuids = genericSpp
            )
        )
        // Brand evidence may live only in the alias.
        assertNull(
            ConnectedDeviceScanner.acceptedBudsIdentity(
                rawName = "R50i",
                alias = "soundcore R50i của Thùy Linh",
                serviceUuids = genericSpp
            )
        )
    }

    @Test fun factoryNameFromAnyBrandIsOtherHeadphones() {
        // Round 641 feedback: SOUNDPEATS Air3 Deluxe HS
        // (70% stack battery) stayed Galaxy Buds UNKNOWN:
        // island kept Màu/Tùy chỉnh Galaxy Buds and the
        // pill stayed on Đang thiết lập Now Bar. A factory
        // product name is other-brand evidence even when
        // the brand is not in the known-brand list.
        val genericSpp = listOf(
            GalaxyBudsModel.SPP_STANDARD_UUID
        )
        for (name in listOf(
            "SOUNDPEATS Air3 Deluxe HS",
            "Acme Air3 Deluxe HS",
            "NOVA X9 Pro",
            "Foobar Elite 10",
            "Zeta Wireless",
            "Acme Air Deluxe"
        )) {
            assertNull(
                name,
                ConnectedDeviceScanner.acceptedBudsIdentity(
                    rawName = name,
                    alias = name,
                    serviceUuids = genericSpp
                )
            )
            assertEquals(
                name,
                ConnectedDeviceKind.HEADPHONES,
                ConnectedDeviceScanner.classify(name, null)
            )
        }
        // Factory structure must not swallow a phone or
        // peripheral that merely carries a model code.
        assertEquals(
            ConnectedDeviceKind.PHONE,
            ConnectedDeviceScanner.classify(
                name = "Acme S24 Ultra",
                deviceClass =
                    BluetoothClass.Device.PHONE_SMART,
                majorDeviceClass =
                    BluetoothClass.Device.Major.PHONE,
                audioProfileConnected = true
            )
        )
        assertEquals(
            ConnectedDeviceKind.GENERIC,
            ConnectedDeviceScanner.classify(
                name = "Acme K8 Keyboard",
                deviceClass =
                    BluetoothClass.Device.PERIPHERAL_KEYBOARD,
                majorDeviceClass =
                    BluetoothClass.Device.Major.PERIPHERAL,
                audioProfileConnected = false
            )
        )
        // Fully renamed other pair: its proprietary app
        // UUID beside generic SPP is other-brand proof.
        assertNull(
            ConnectedDeviceScanner.acceptedBudsIdentity(
                rawName = "Tai nghe của tôi",
                alias = "Tai nghe của tôi",
                serviceUuids = genericSpp + listOf(
                    "0000110b-0000-1000-8000-00805f9b34fb",
                    "12345678-1234-5678-1234-56789abcdef0"
                )
            )
        )
        // Standard UUIDs alone keep renamed Galaxy Buds.
        assertEquals(
            GalaxyBudsModel.UNKNOWN,
            ConnectedDeviceScanner.acceptedBudsIdentity(
                rawName = "văn thái",
                alias = "văn thái",
                serviceUuids = genericSpp + listOf(
                    "0000110b-0000-1000-8000-00805f9b34fb",
                    "0000111e-0000-1000-8000-00805f9b34fb",
                    "0000fe2c-0000-1000-8000-00805f9b34fb"
                )
            )?.model
        )
    }

    @Test fun renamedGalaxyBudsKeepUnknownProbePath() {
        val genericSpp = listOf(
            GalaxyBudsModel.SPP_STANDARD_UUID
        )
        // Fully renamed Buds+/Live/Pro: no other-brand
        // evidence, so UNKNOWN battery probe survives.
        assertEquals(
            GalaxyBudsModel.UNKNOWN,
            ConnectedDeviceScanner.acceptedBudsIdentity(
                rawName = "văn thái",
                alias = "văn thái",
                serviceUuids = genericSpp
            )?.model
        )
        // A generic alias alone must not throw it away.
        assertEquals(
            GalaxyBudsModel.UNKNOWN,
            ConnectedDeviceScanner.acceptedBudsIdentity(
                rawName = "văn thái",
                alias = "Tai nghe của tôi",
                serviceUuids = genericSpp
            )?.model
        )
        // Proven Samsung channels win over any alias.
        assertTrue(
            GalaxyBudsModel.hasProvenSamsungServiceUuid(
                listOf(GalaxyBudsModel.SPP_NEW_UUID)
            )
        )
        assertTrue(
            GalaxyBudsModel.hasProvenSamsungServiceUuid(
                listOf(GalaxyBudsModel.SPP_LEGACY_UUID)
            )
        )
        assertEquals(
            GalaxyBudsModel.UNKNOWN,
            ConnectedDeviceScanner.acceptedBudsIdentity(
                rawName = "soundcore R50i",
                alias = null,
                serviceUuids = listOf(
                    GalaxyBudsModel.SPP_NEW_UUID
                )
            )?.model
        )
        assertEquals(
            GalaxyBudsModel.BUDS3,
            ConnectedDeviceScanner.acceptedBudsIdentity(
                rawName = "Galaxy Buds3",
                alias = "soundcore của tôi",
                serviceUuids = genericSpp
            )?.model
        )
    }

    @Test fun audioProfileCoversGenericNameAndClass() {
        // Brand-independent route: Headset/A2DP connected,
        // generic name/class, no speaker/watch signal.
        assertEquals(
            ConnectedDeviceKind.HEADPHONES,
            ConnectedDeviceScanner.classify(
                name = "Thùy Linh",
                deviceClass =
                    BluetoothClass.Device.AUDIO_VIDEO_UNCATEGORIZED,
                majorDeviceClass =
                    BluetoothClass.Device.Major.AUDIO_VIDEO,
                audioProfileConnected = true
            )
        )
        assertEquals(
            ConnectedDeviceKind.HEADPHONES,
            ConnectedDeviceScanner.classify(
                name = "AB12",
                deviceClass = null,
                majorDeviceClass = null,
                audioProfileConnected = true
            )
        )
        // Speaker/car/watch/peripheral signals still win.
        assertEquals(
            ConnectedDeviceKind.SPEAKER,
            ConnectedDeviceScanner.classify(
                name = "AB12",
                deviceClass =
                    BluetoothClass.Device.AUDIO_VIDEO_LOUDSPEAKER,
                majorDeviceClass =
                    BluetoothClass.Device.Major.AUDIO_VIDEO,
                audioProfileConnected = true
            )
        )
        assertEquals(
            ConnectedDeviceKind.WATCH,
            ConnectedDeviceScanner.classify(
                name = "FE của Cường",
                deviceClass =
                    BluetoothClass.Device.WEARABLE_WRIST_WATCH,
                majorDeviceClass =
                    BluetoothClass.Device.Major.WEARABLE,
                audioProfileConnected = true
            )
        )
        assertEquals(
            ConnectedDeviceKind.GENERIC,
            ConnectedDeviceScanner.classify(
                name = "Logitech MX Master",
                deviceClass =
                    BluetoothClass.Device.PERIPHERAL_POINTING,
                majorDeviceClass =
                    BluetoothClass.Device.Major.PERIPHERAL,
                audioProfileConnected = false
            )
        )
    }

    @Test fun watchAndSpeakerNamesAreNotHeadphones() {
        assertFalse(
            ConnectedDeviceScanner.isHeadphonesName("Galaxy Watch FE")
        )
        assertEquals(
            ConnectedDeviceKind.WATCH,
            ConnectedDeviceScanner.classify("Galaxy Watch FE", null)
        )
        assertFalse(
            ConnectedDeviceScanner.isHeadphonesName("Living Room Speaker")
        )
        assertFalse(
            ConnectedDeviceScanner.isHeadphonesName(
                "soundcore Motion Speaker"
            )
        )
        for (name in listOf(
            "JBL Flip 6",
            "soundcore Motion+",
            "Sony SRS-XE300",
            "Marshall Emberton II"
        )) {
            assertEquals(
                name,
                ConnectedDeviceKind.SPEAKER,
                ConnectedDeviceScanner.classify(name, null)
            )
        }
        assertEquals(
            ConnectedDeviceKind.WATCH,
            ConnectedDeviceScanner.classify("Huawei Watch GT", null)
        )
        assertEquals(
            ConnectedDeviceKind.BAND,
            ConnectedDeviceScanner.classify(
                "Xiaomi Smart Band 9", null
            )
        )
    }

    @Test fun headphonesToggleKeySurvivesTwinAddressChange() {
        val classic = ConnectedDeviceInfo(
            address = "AA:BB:CC:DD:EE:01",
            name = "soundcore R50i của Thùy Linh",
            kind = ConnectedDeviceKind.HEADPHONES
        )
        val leTwin = classic.copy(address = "AA:BB:CC:DD:EE:02")
        assertEquals(classic.capsuleKey, leTwin.capsuleKey)
        assertTrue(
            "addr:AA:BB:CC:DD:EE:01" in classic.capsuleKeyVariants
        )
        // Enabled while misread as Galaxy Buds UNKNOWN:
        // the choice carries into Tai nghe khác.
        assertTrue(
            "buds:unknown:soundcore r50i của thùy linh" in
                classic.capsuleKeyVariants
        )
    }

    @Test fun currentAudioHeadphonesWinOverPreviouslyPairedBuds() {
        val buds = ConnectedDeviceInfo(
            address = "AA:BB:CC:DD:EE:10",
            name = "Buds3 của Chí Cường",
            kind = ConnectedDeviceKind.BUDS,
            budsModel = GalaxyBudsModel.BUDS3,
            audioProfileConnected = false
        )
        val other = ConnectedDeviceInfo(
            address = "AA:BB:CC:DD:EE:11",
            name = "soundcore R50i",
            kind = ConnectedDeviceKind.HEADPHONES,
            audioProfileConnected = true
        )
        assertEquals(
            listOf(other),
            CurrentHeadphonesPolicy.filter(listOf(buds, other))
        )
        // Vice versa: Buds owning audio hides a GATT-only
        // other pair; both owning audio keeps both.
        assertEquals(
            listOf(buds.copy(audioProfileConnected = true)),
            CurrentHeadphonesPolicy.filter(
                listOf(
                    buds.copy(audioProfileConnected = true),
                    other.copy(audioProfileConnected = false)
                )
            )
        )
        assertEquals(
            2,
            CurrentHeadphonesPolicy.filter(
                listOf(
                    buds.copy(audioProfileConnected = true),
                    other
                )
            ).size
        )
    }
}
