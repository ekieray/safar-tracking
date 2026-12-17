import { describe, expect, it } from 'vitest';
import {
  computeClosestCoLeader,
  decodePolyline,
  downsampleTrackPoints,
  encodePolyline,
  evaluatePositionAlongRoute,
  haversineMeters,
} from '../geo';
import { RoutePoint } from '../../types/convoy';

describe('Geo & route telemetry math', () => {
  it('computes accurate haversine distance between Makkah and Madinah', () => {
    const haram = { lat: 21.4225, lng: 39.8262 };
    const nabawi = { lat: 24.4672, lng: 39.6111 };
    const distMeters = haversineMeters(haram, nabawi);

    expect(distMeters).toBeGreaterThan(335_000);
    expect(distMeters).toBeLessThan(345_000);
    expect(haversineMeters(haram, haram)).toBe(0);
  });

  it('round-trips coordinates through encodePolyline and decodePolyline', () => {
    const input = [
      { lat: 21.418, lng: 39.8275 },
      { lat: 21.4205, lng: 39.8268 },
      { lat: 21.4225, lng: 39.8262 },
    ];
    const encoded = encodePolyline(input);
    const decoded = decodePolyline(encoded);

    expect(encoded.length).toBeGreaterThan(0);
    expect(decoded).toHaveLength(input.length);
    decoded.forEach((pt, idx) => {
      expect(Math.abs(pt.lat - input[idx].lat)).toBeLessThan(1e-4);
      expect(Math.abs(pt.lng - input[idx].lng)).toBeLessThan(1e-4);
    });
    expect(decodePolyline('')).toEqual([]);
  });

  it('computes route progress and perpendicular off-route distance', () => {
    const waypoints: RoutePoint[] = [
      {
        xFraction: 0.1,
        yFraction: 0.5,
        latitude: 21.42,
        longitude: 39.82,
      },
      {
        xFraction: 0.9,
        yFraction: 0.5,
        latitude: 21.42,
        longitude: 39.84,
      },
    ];

    const onRouteMid = evaluatePositionAlongRoute(
      { lat: 21.42, lng: 39.83 },
      waypoints
    );
    expect(onRouteMid.routeProgress).toBeGreaterThan(0.45);
    expect(onRouteMid.routeProgress).toBeLessThan(0.55);
    expect(onRouteMid.offRouteMeters).toBeLessThanOrEqual(2);

    const offRoute = evaluatePositionAlongRoute(
      { lat: 21.422, lng: 39.83 },
      waypoints
    );
    expect(offRoute.offRouteMeters).toBeGreaterThan(180);
    expect(offRoute.offRouteMeters).toBeLessThan(260);
  });

  it('selects closest healthy online member as Co-Leader failover', () => {
    const now = 1_000_000;
    const result = computeClosestCoLeader(
      [
        {
          id: 'leader',
          role: 'TOUR_LEADER',
          connectionStatus: 'CONNECTED',
          conditionStatus: 'AMAN',
          lastUpdatedMs: now - 1000,
          convoyOrderRank: 1,
          mapPosition: { latitude: 21.4225, longitude: 39.8262, routeProgress: 0.2 },
        },
        {
          id: 'offline-near',
          role: 'MEMBER',
          connectionStatus: 'OFFLINE',
          conditionStatus: 'AMAN',
          lastUpdatedMs: now - 1000,
          convoyOrderRank: 2,
          mapPosition: { latitude: 21.4226, longitude: 39.8262, routeProgress: 0.21 },
        },
        {
          id: 'sos-near',
          role: 'MEMBER',
          connectionStatus: 'CONNECTED',
          conditionStatus: 'SOS',
          lastUpdatedMs: now - 1000,
          convoyOrderRank: 3,
          mapPosition: { latitude: 21.4227, longitude: 39.8262, routeProgress: 0.22 },
        },
        {
          id: 'healthy-candidate',
          role: 'MEMBER',
          connectionStatus: 'CONNECTED',
          conditionStatus: 'AMAN',
          lastUpdatedMs: now - 2000,
          convoyOrderRank: 4,
          mapPosition: { latitude: 21.4235, longitude: 39.8262, routeProgress: 0.25 },
        },
      ],
      'leader',
      now
    );

    expect(result.coLeaderUid).toBe('healthy-candidate');
    expect(result.distanceByMemberId.get('leader')).toBe(0);
  });

  it('downsamples dense GPS track points while preserving endpoints and cap', () => {
    const dense = Array.from({ length: 120 }, (_, i) => ({
      lat: 21.4 + i * 0.0005,
      lng: 39.8,
    }));
    const compact = downsampleTrackPoints(dense, 15, 25);

    expect(compact.length).toBeLessThanOrEqual(25);
    expect(compact[0]).toEqual(dense[0]);
    expect(compact[compact.length - 1]).toEqual(dense[dense.length - 1]);
  });
});
