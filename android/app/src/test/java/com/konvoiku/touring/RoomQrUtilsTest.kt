package com.konvoiku.touring

import com.konvoiku.touring.util.ParsedRoomQrPayload
import com.konvoiku.touring.util.RoomQrUtils
import org.junit.Assert.assertEquals
import org.junit.Test

class RoomQrUtilsTest {

    @Test
    fun buildRoomQrPayloadOmitsPasswordWhenDisabled() {
        val url = RoomQrUtils.buildRoomQrPayload(
            roomId = " umr-8492 ",
            webBaseUrl = "https://safartracking.id/",
            roomPassword = "rahasia",
            includePassword = false
        )
        assertEquals("https://safartracking.id/?room=UMR-8492", url)
    }

    @Test
    fun buildAndParseRoomQrPayloadWithPasswordRoundTrips() {
        val url = RoomQrUtils.buildRoomQrPayload(
            roomId = "UMR-9A2K",
            webBaseUrl = "https://app.safar.id",
            roomPassword = "Umrah 2026!",
            includePassword = true
        )
        assertEquals("https://app.safar.id/?room=UMR-9A2K&pwd=Umrah%202026%21", url)

        val parsed = RoomQrUtils.parseRoomQrInput(url)
        assertEquals(ParsedRoomQrPayload("UMR-9A2K", "Umrah 2026!"), parsed)
    }

    @Test
    fun parseRoomQrInputHandlesDeepLinkAndPlainCode() {
        assertEquals(
            ParsedRoomQrPayload("UMR-7731", "9988"),
            RoomQrUtils.parseRoomQrInput("safartracking://join/UMR-7731?pwd=9988")
        )
        assertEquals(
            ParsedRoomQrPayload("UMR-1010", ""),
            RoomQrUtils.parseRoomQrInput("umr-1010")
        )
    }
}
