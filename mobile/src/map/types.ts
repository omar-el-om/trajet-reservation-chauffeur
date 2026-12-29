import type { Point } from "../api";

export interface MapProps {
  pickup: Point | null;
  dropoff: Point | null;
  car: Point | null;
  onPick?: (point: Point) => void;
}

export const PARIS: Point = { lat: 48.8606, lng: 2.3376 };
export const COLORS = { pickup: "#15803d", dropoff: "#b42318", car: "#d97706" };
