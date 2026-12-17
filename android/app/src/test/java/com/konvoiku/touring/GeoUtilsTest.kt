package com.konvoiku.touring

import com.konvoiku.touring.model.ConnectionStatus
import com.konvoiku.touring.model.ConvoyMember
import com.konvoiku.touring.model.MapPosition
import com.konvoiku.touring.model.MemberConditionStatus
import com.konvoiku.touring.model.RoutePoint
import com.konvoiku.touring.model.UserRole
import com.konvoiku.touring.model.VehicleType
import com.konvoiku.touring.util.GeoUtils
import com.konvoiku.touring.util.LatLngGeo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class GeoUtilsTest {
    @Test
    fun haversineMetersComputesExpectedMakkahToMadinahDistance() {
        val haram = LatLngGeo(21.4225, 39.8262)
        val nabawi = LatLngGeo(24.4672, 39.6111)
        val distMeters = GeoUtils.haversineMeters(haram, nabawi)
        assertTrue("Expected ~340km, got $distMeters", distMeters in 335_000.0..345_000.0)
        assertEquals(0.0, GeoUtils.haversineMeters(haram, haram), 0.001)
    }

    @Test
    fun polylineEncodeAndDecodeRoundTripsCoordinates() {
        val points = listOf(
            LatLngGeo(21.4180, 39.8275),
            LatLngGeo(21.4205, 39.8268),
            LatLngGeo(21.4225, 39.8262)
        )
        val encoded = GeoUtils.encodePolyline(points)
        val decoded = GeoUtils.decodePolyline(encoded)

        assertTrue(encoded.isNotEmpty())
        assertEquals(points.size, decoded.size)
        for (i in points.indices) {
            assertTrue(abs(decoded[i].lat - points[i].lat) < 1e-4)
            assertTrue(abs(decoded[i].lng - points[i].lng) < 1e-4)
        }
        assertTrue(GeoUtils.decodePolyline("").isEmpty())
    }

    @Test
    fun evaluatePositionAlongRouteDetectsProgressAndOffRouteDeviation() {
        val waypoints = listOf(
            RoutePoint(0.1f, 0.5f, 21.4200, 39.8200),
            RoutePoint(0.9f, 0.5f, 21.4200, 39.8400)
        )
        val mid = GeoUtils.evaluatePositionAlongRoute(LatLngGeo(21.4200, 39.8300), waypoints)
        assertTrue(mid.routeProgress in 0.45f..0.55f)
        assertTrue(mid.offRouteMeters <= 2)

        val offRoute = GeoUtils.evaluatePositionAlongRoute(LatLngGeo(21.4220, 39.8300), waypoints)
        assertTrue(offRoute.offRouteMeters in 180..260)
    }

    @Test
    fun selectClosestCoLeaderIgnoresOfflineAndEmergencyMembers() {
        val leader = ConvoyMember(
            id = "leader-1",
            fullName = "Mutawwif",
            vehicleType = VehicleType.MOBIL,
            vehicleDetail = "Bus 1",
            licensePlate = "KSA-01",
            emergencyContact = "08120001",
            role = UserRole.TOUR_LEADER,
            joinedAtLabel = "08:00",
            mapPosition = MapPosition(0.2f, 0.2f, 0.2f, 21.4225, 39.8262, 10)
        )
        val offlineNear = leader.copy(
            id = "offline-1",
            role = UserRole.MEMBER,
            connectionStatus = ConnectionStatus.OFFLINE,
            mapPosition = MapPosition(0.21f, 0.21f, 0.21f, 21.4226, 39.8262, 0)
        )
        val sosNear = leader.copy(
            id = "sos-1",
            role = UserRole.MEMBER,
            conditionStatus = MemberConditionStatus.SOS,
            mapPosition = MapPosition(0.22f, 0.22f, 0.22f, 21.4227, 39.8262, 0)
        )
        val healthy = leader.copy(
            id = "member-ok",
            role = UserRole.MEMBER,
            connectionStatus = ConnectionStatus.CONNECTED,
            conditionStatus = MemberConditionStatus.AMAN,
            mapPosition = MapPosition(0.25f, 0.25f, 0.25f, 21.4235, 39.8262, 12)
        )

        val result = GeoUtils.selectClosestCoLeader(
            members = listOf(leader, offlineNear, sosNear, healthy),
            leaderUid = "leader-1"
        )
        assertEquals("member-ok", result.coLeaderUid)
        assertTrue((result.distanceByMemberId["member-ok"] ?: 0) > 0)
    }

    @Test
    fun downsampleTrackPointsPreservesEndpointsAndMaxCap() {
        val dense = (0 until 120).map { i -> LatLngGeo(21.4 + i * 0.0005, 39.8) }
        val compact = GeoUtils.downsampleTrackPoints(dense, minSpacingMeters = 15.0, maxPoints = 25)
        assertTrue(compact.size <= 25)
        assertEquals(dense.first(), compact.first())
        assertEquals(dense.last(), compact.last())
    }
}
