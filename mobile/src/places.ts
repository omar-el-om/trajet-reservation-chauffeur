import type { Point } from "./api";

export interface Place extends Point {
  label: string;
}

/** Lieux proposés. Un lieu libre se choisit en touchant la carte. */
export const PLACES: Place[] = [
  { label: "Louvre", lat: 48.8606, lng: 2.3376 },
  { label: "Tour Eiffel", lat: 48.8584, lng: 2.2945 },
  { label: "Gare du Nord", lat: 48.8809, lng: 2.3553 },
  { label: "Bastille", lat: 48.8532, lng: 2.3692 },
  { label: "Montparnasse", lat: 48.8421, lng: 2.3219 },
  { label: "République", lat: 48.8675, lng: 2.3638 },
  { label: "Opéra", lat: 48.8719, lng: 2.3316 },
  { label: "Arc de Triomphe", lat: 48.8738, lng: 2.295 },
];
