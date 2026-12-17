import { auth } from '../firebase';
import { RouteInstruction, RoutePreference, VehicleType } from '../types/convoy';
import { LatLngPoint } from '../utils/geo';

export const GMP_ATTRIBUTION_ID = 'gmp_mcp_codeassist_v1_aistudio';

export interface GoogleRouteResult {
  distanceMeters: number;
  durationMillis: number;
  path: LatLngPoint[];
  instructions: RouteInstruction[];
}

export interface GooglePlaceSuggestion {
  id: string;
  name: string;
  address: string;
  prediction: google.maps.places.PlacePrediction;
}

export interface GoogleResolvedPlace {
  name: string;
  address: string;
  lat: number;
  lng: number;
}

export function isGoogleQuotaError(error: unknown): boolean {
  if (!error) return false;
  const errObj = error as {
    status?: unknown;
    code?: unknown;
    message?: unknown;
  };
  if (errObj.status === 429 || errObj.code === 429) {
    return true;
  }
  const combined = `${String(errObj.status ?? '')} ${String(errObj.code ?? '')} ${String(
    errObj.message ?? error
  )}`.toUpperCase();
  return (
    combined.includes('RESOURCE_EXHAUSTED') ||
    combined.includes('OVER_QUERY_LIMIT') ||
    combined.includes('OVER_QUOTA') ||
    combined.includes('QUOTA_EXCEEDED') ||
    combined.includes('QUOTAEXCEEDED') ||
    combined.includes('429')
  );
}

export function notifyQuotaIfTriggered(error: unknown): boolean {
  if (isGoogleQuotaError(error)) {
    window.dispatchEvent(new CustomEvent('gmp-quota-exceeded'));
    return true;
  }
  return false;
}

export interface GoogleRouteOptions {
  useStopovers?: boolean;
  trafficAware?: boolean;
}

interface CacheEntry<T> {
  expiresAt: number;
  value: T;
}

const ROUTE_CACHE_TTL_MS = 15 * 60_000;
const ROUTE_CACHE_MAX = 40;
const AUTOCOMPLETE_CACHE_TTL_MS = 5 * 60_000;
const AUTOCOMPLETE_CACHE_MAX = 60;
const REVERSE_CACHE_TTL_MS = 30 * 60_000;
const REVERSE_CACHE_MAX = 150;

const routeCache = new Map<string, CacheEntry<GoogleRouteResult>>();
const inFlightRoutes = new Map<string, Promise<GoogleRouteResult | null>>();
const autocompleteCache = new Map<string, CacheEntry<GooglePlaceSuggestion[]>>();
const reverseGeocodeCache = new Map<
  string,
  CacheEntry<{ name: string; address: string }>
>();
const inFlightReverseGeocode = new Map<
  string,
  Promise<{ name: string; address: string }>
>();

function readBoundedCache<T>(
  cache: Map<string, CacheEntry<T>>,
  key: string
): T | null {
  const hit = cache.get(key);
  if (!hit) return null;
  if (Date.now() > hit.expiresAt) {
    cache.delete(key);
    return null;
  }
  // Refresh LRU order
  cache.delete(key);
  cache.set(key, hit);
  return hit.value;
}

function writeBoundedCache<T>(
  cache: Map<string, CacheEntry<T>>,
  key: string,
  value: T,
  ttlMs: number,
  maxEntries: number
): void {
  if (cache.has(key)) {
    cache.delete(key);
  }
  cache.set(key, { expiresAt: Date.now() + ttlMs, value });
  while (cache.size > maxEntries) {
    const oldestKey = cache.keys().next().value;
    if (oldestKey === undefined) break;
    cache.delete(oldestKey);
  }
}

export async function computeGoogleRoute(
  routesLib: google.maps.RoutesLibrary | null,
  waypoints: Array<{ latitude: number; longitude: number }>,
  vehicleType: VehicleType = 'MOTOR',
  routePreference: RoutePreference = 'fastest',
  optionsOrStopovers: boolean | GoogleRouteOptions = false
): Promise<GoogleRouteResult | null> {
  if (!routesLib || waypoints.length < 2) return null;

  const opts: GoogleRouteOptions =
    typeof optionsOrStopovers === 'boolean'
      ? { useStopovers: optionsOrStopovers, trafficAware: false }
      : optionsOrStopovers;
  const useStopovers = Boolean(opts.useStopovers);
  const useTrafficAware =
    Boolean(opts.trafficAware) && routePreference === 'fastest';

  // Keep intermediate waypoints concise (max 12 points when multi-stop destinations, otherwise 8)
  const cap = useStopovers ? 12 : 8;
  const maxIntermediates = cap - 2;
  const sampled =
    waypoints.length <= cap
      ? waypoints
      : [
          waypoints[0],
          ...waypoints
            .slice(1, -1)
            .filter(
              (_, idx) =>
                idx % Math.ceil((waypoints.length - 2) / maxIntermediates) === 0
            )
            .slice(0, maxIntermediates),
          waypoints[waypoints.length - 1],
        ];

  const cacheKey = `${routePreference}|${vehicleType}|${useStopovers ? '1' : '0'}|${useTrafficAware ? '1' : '0'}|${sampled
    .map((p) => `${p.latitude.toFixed(4)},${p.longitude.toFixed(4)}`)
    .join(';')}`;

  const cached = readBoundedCache(routeCache, cacheKey);
  if (cached) {
    return cached;
  }

  const existingPromise = inFlightRoutes.get(cacheKey);
  if (existingPromise) {
    return existingPromise;
  }

  const origin = { lat: sampled[0].latitude, lng: sampled[0].longitude };
  const destination = {
    lat: sampled[sampled.length - 1].latitude,
    lng: sampled[sampled.length - 1].longitude,
  };
  const intermediates = sampled.slice(1, -1).map((pt) => ({
    location: { lat: pt.latitude, lng: pt.longitude },
    via: !useStopovers,
  }));

  const buildRequest = (
    useTwoWheeler: boolean,
    includeShorterRef: boolean
  ): google.maps.routes.ComputeRoutesRequest => {
    const req: google.maps.routes.ComputeRoutesRequest = {
      origin,
      destination,
      travelMode: useTwoWheeler ? 'TWO_WHEELER' : 'DRIVING',
      // Default to TRAFFIC_UNAWARE (Routes Essentials tier, 2x higher free cap than TRAFFIC_AWARE Pro)
      routingPreference: useTrafficAware ? 'TRAFFIC_AWARE' : 'TRAFFIC_UNAWARE',
      fields: ['path', 'distanceMeters', 'durationMillis', 'legs'],
      language: 'id',
      region: 'SA',
      internalUsageAttributionIds: [GMP_ATTRIBUTION_ID],
    };

    if (intermediates.length > 0) {
      req.intermediates = intermediates;
    }
    if (routePreference === 'no_toll') {
      req.routeModifiers = { avoidTolls: true };
    }
    if (includeShorterRef && routePreference === 'shortest' && intermediates.length === 0) {
      req.requestedReferenceRoutes = ['SHORTER_DISTANCE'];
    }
    return req;
  };

  const requestPromise = (async (): Promise<GoogleRouteResult | null> => {
    let routesResponse: {
      routes?: google.maps.routes.Route[];
    } | null = null;
    try {
      routesResponse = await routesLib.Route.computeRoutes(
        buildRequest(vehicleType === 'MOTOR', true)
      );
    } catch (err) {
      if (notifyQuotaIfTriggered(err)) return null;
      try {
        routesResponse = await routesLib.Route.computeRoutes(
          buildRequest(false, false)
        );
      } catch (fallbackErr) {
        notifyQuotaIfTriggered(fallbackErr);
        return null;
      }
    }

    const route = routesResponse?.routes?.[0];
    if (!route) return null;

    const path: LatLngPoint[] = (route.path ?? [])
      .filter((pt) => Number.isFinite(pt.lat) && Number.isFinite(pt.lng))
      .map((pt) => ({ lat: pt.lat, lng: pt.lng }));

    if (path.length === 0) return null;

    const instructions: RouteInstruction[] = [];
    let offsetMeters = 0;
    for (const leg of route.legs ?? []) {
      for (const step of leg.steps ?? []) {
        const msg = (step.instructions || '').trim();
        const loc = step.startLocation;
        if (msg && loc && Number.isFinite(loc.lat) && Number.isFinite(loc.lng)) {
          instructions.push({
            latitude: loc.lat,
            longitude: loc.lng,
            routeOffsetInMeters: offsetMeters,
            maneuver: String(step.maneuver || 'STRAIGHT'),
            message: msg.replace(/<[^>]*>/g, ' ').replace(/\s+/g, ' ').trim(),
          });
        }
        offsetMeters += Math.max(0, Math.round(Number(step.distanceMeters ?? 0)));
        if (instructions.length >= 60) break;
      }
      if (instructions.length >= 60) break;
    }

    const result: GoogleRouteResult = {
      distanceMeters: Math.max(0, Number(route.distanceMeters ?? 0)),
      durationMillis: Math.max(0, Number(route.durationMillis ?? 0)),
      path,
      instructions,
    };
    writeBoundedCache(
      routeCache,
      cacheKey,
      result,
      ROUTE_CACHE_TTL_MS,
      ROUTE_CACHE_MAX
    );
    return result;
  })();

  inFlightRoutes.set(cacheKey, requestPromise);
  try {
    return await requestPromise;
  } finally {
    inFlightRoutes.delete(cacheKey);
  }
}

export async function searchGoogleAutocompleteSuggestions(
  placesLib: google.maps.PlacesLibrary | null,
  query: string,
  sessionToken?: google.maps.places.AutocompleteSessionToken
): Promise<GooglePlaceSuggestion[]> {
  const trimmed = query.trim();
  if (!placesLib || trimmed.length < 3) return [];

  const cacheKey = trimmed.toLowerCase();
  const cached = readBoundedCache(autocompleteCache, cacheKey);
  if (cached) {
    return cached;
  }

  try {
    const request: google.maps.places.AutocompleteRequest = {
      input: trimmed,
      language: 'id',
      region: 'SA',
      includedRegionCodes: ['sa', 'id'],
      internalUsageAttributionIds: [GMP_ATTRIBUTION_ID],
    };
    if (sessionToken) {
      request.sessionToken = sessionToken;
    }

    const { suggestions } =
      await placesLib.AutocompleteSuggestion.fetchAutocompleteSuggestions(request);

    const mapped = (suggestions ?? [])
      .map((s) => s.placePrediction)
      .filter((pred): pred is google.maps.places.PlacePrediction => Boolean(pred))
      .slice(0, 6)
      .map((pred, idx) => ({
        id: pred.placeId || `pred-${idx}`,
        name: pred.mainText?.text || pred.text.text || 'Lokasi Dipilih',
        address: pred.secondaryText?.text || pred.text.text || '',
        prediction: pred,
      }));
    if (mapped.length > 0) {
      writeBoundedCache(
        autocompleteCache,
        cacheKey,
        mapped,
        AUTOCOMPLETE_CACHE_TTL_MS,
        AUTOCOMPLETE_CACHE_MAX
      );
    }
    return mapped;
  } catch (err) {
    notifyQuotaIfTriggered(err);
    return [];
  }
}

export async function selectGooglePlacePrediction(
  suggestion: GooglePlaceSuggestion
): Promise<GoogleResolvedPlace | null> {
  try {
    const place = suggestion.prediction.toPlace();
    await place.fetchFields({
      fields: ['displayName', 'formattedAddress', 'location'],
    });
    const loc = place.location;
    if (!loc) return null;
    const lat = loc.lat();
    const lng = loc.lng();
    return {
      name: place.displayName || suggestion.name,
      address:
        place.formattedAddress ||
        suggestion.address ||
        `${lat.toFixed(4)}, ${lng.toFixed(4)}`,
      lat,
      lng,
    };
  } catch (err) {
    notifyQuotaIfTriggered(err);
    return null;
  }
}

export async function reverseGeocodeGoogle(
  lat: number,
  lng: number
): Promise<{ name: string; address: string }> {
  const fallbackName = `Titik Peta (${lat.toFixed(3)}, ${lng.toFixed(3)})`;
  const fallbackAddress = `Koordinat GPS ${lat.toFixed(5)}, ${lng.toFixed(5)}`;
  const cacheKey = `${lat.toFixed(4)},${lng.toFixed(4)}`;

  const cached = readBoundedCache(reverseGeocodeCache, cacheKey);
  if (cached) {
    return cached;
  }

  const existing = inFlightReverseGeocode.get(cacheKey);
  if (existing) {
    return existing;
  }

  const requestPromise = (async () => {
    try {
      const headers: Record<string, string> = {};
      if (auth.currentUser) {
        try {
          const idToken = await auth.currentUser.getIdToken();
          if (idToken) {
            headers.Authorization = `Bearer ${idToken}`;
          }
        } catch {
          // Proceed without token if unavailable
        }
      }
      const res = await fetch(
        `/api/maps/reverse?lat=${encodeURIComponent(lat)}&lng=${encodeURIComponent(lng)}`,
        { headers }
      );
      if (res.status === 429) {
        window.dispatchEvent(new CustomEvent('gmp-quota-exceeded'));
        return { name: fallbackName, address: fallbackAddress };
      }
      if (!res.ok) {
        return { name: fallbackName, address: fallbackAddress };
      }
      const data = (await res.json()) as {
        quotaExceeded?: boolean;
        name?: string;
        address?: string;
      };
      if (data.quotaExceeded) {
        window.dispatchEvent(new CustomEvent('gmp-quota-exceeded'));
        return { name: fallbackName, address: fallbackAddress };
      }
      const resolved = {
        name: data.name || fallbackName,
        address: data.address || fallbackAddress,
      };
      if (data.name && data.address) {
        writeBoundedCache(
          reverseGeocodeCache,
          cacheKey,
          resolved,
          REVERSE_CACHE_TTL_MS,
          REVERSE_CACHE_MAX
        );
      }
      return resolved;
    } catch {
      return { name: fallbackName, address: fallbackAddress };
    }
  })();

  inFlightReverseGeocode.set(cacheKey, requestPromise);
  try {
    return await requestPromise;
  } finally {
    inFlightReverseGeocode.delete(cacheKey);
  }
}
