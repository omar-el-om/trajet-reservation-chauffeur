export const API_URL = (process.env.EXPO_PUBLIC_API_URL ?? "http://localhost:8080").replace(/\/$/, "");

export type Category = "ECO" | "COMFORT" | "VAN";
export type RideStatus =
  | "PAYMENT" | "SEARCHING" | "OFFERED" | "ACCEPTED" | "ARRIVED" | "IN_PROGRESS" | "COMPLETED" | "CANCELLED" | "NO_DRIVER";

export interface Point {
  lat: number;
  lng: number;
}

export interface Account {
  id: string;
  role: "RIDER" | "DRIVER" | "ADMIN";
  email: string;
  name: string;
}

export interface Session {
  token: string;
  account: Account;
}

export interface Quote {
  id: string;
  distanceMeters: number;
  durationSeconds: number;
  options: { category: Category; seats: number; priceCents: number; pickupSeconds: number | null }[];
}

export interface NearbyDriver {
  id: string;
  name: string;
  vehicle: string;
  rating: number | null;
  pickupSeconds: number;
}

export interface Ride {
  id: string;
  riderName: string;
  status: RideStatus;
  category: Category;
  pickup: Point;
  dropoff: Point;
  pickupLabel: string;
  dropoffLabel: string;
  distanceMeters: number;
  durationSeconds: number;
  priceCents: number;
  driver: { id: string; name: string; vehicle: string; plate: string; rating: number | null; position: Point | null } | null;
  offerExpiresAt: string | null;
  rating: number | null;
}

export interface DriverState {
  online: boolean;
  vehicle: string;
  plate: string;
  rating: number | null;
}

export class ApiError extends Error {
  constructor(readonly status: number, message: string) {
    super(message);
  }
}

export async function call<T>(method: string, path: string, token: string | null, body?: unknown): Promise<T> {
  const abort = new AbortController();
  const timer = setTimeout(() => abort.abort(), 20_000);
  let response: Response;
  try {
    response = await fetch(`${API_URL}/api${path}`, {
      method,
      signal: abort.signal,
      headers: {
        ...(token ? { authorization: `Bearer ${token}` } : {}),
        ...(body === undefined ? {} : { "content-type": "application/json" }),
      },
      body: body === undefined ? undefined : JSON.stringify(body),
    });
  } catch {
    throw new ApiError(0, "Serveur injoignable. Vérifie ta connexion.");
  } finally {
    clearTimeout(timer);
  }
  if (response.status === 204) return undefined as T;
  const data: unknown = await response.json().catch(() => null);
  if (!response.ok) {
    throw new ApiError(response.status, (data as { error?: string } | null)?.error ?? "Le serveur a rencontré une erreur.");
  }
  return data as T;
}
