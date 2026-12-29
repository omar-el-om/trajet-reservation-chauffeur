export type RideStatus =
  | "PAYMENT" | "SEARCHING" | "OFFERED" | "ACCEPTED" | "ARRIVED" | "IN_PROGRESS" | "COMPLETED" | "CANCELLED" | "NO_DRIVER";
export type Category = "ECO" | "COMFORT" | "VAN";

export interface Point {
  lat: number;
  lng: number;
}

export interface Driver {
  id: string;
  name: string;
  category: Category;
  vehicle: string;
  position: Point;
  rideStatus: RideStatus | null;
}

export interface Ride {
  id: string;
  riderName: string;
  status: RideStatus;
  category: Category;
  pickupLabel: string;
  dropoffLabel: string;
  priceCents: number;
  driver: { name: string } | null;
  createdAt: string;
}

export interface Overview {
  driversOnline: number;
  activeRides: number;
  completedToday: number;
  revenueTodayCents: number;
  drivers: Driver[];
  rides: Ride[];
}

export class Unauthorized extends Error {}

async function call<T>(path: string, token: string | null, body?: unknown): Promise<T> {
  let response: Response;
  try {
    response = await fetch(`/api${path}`, {
      method: body === undefined ? "GET" : "POST",
      headers: {
        ...(token && { authorization: `Bearer ${token}` }),
        ...(body !== undefined && { "content-type": "application/json" }),
      },
      body: body === undefined ? undefined : JSON.stringify(body),
    });
  } catch {
    throw new Error("Le serveur ne répond pas.");
  }
  if (response.ok) return (await response.json()) as T;
  const { error } = (await response.json().catch(() => ({}))) as { error?: string };
  if (token && response.status === 401) throw new Unauthorized();
  throw new Error(error ?? "Le serveur ne répond pas.");
}

export async function login(email: string, password: string): Promise<string> {
  const session = await call<{ token: string; account: { role: string } }>("/auth/login", null, { email, password });
  if (session.account.role !== "ADMIN") throw new Error("Ce compte n'est pas administrateur.");
  return session.token;
}

export const overview = (token: string) => call<Overview>("/admin/overview", token);
