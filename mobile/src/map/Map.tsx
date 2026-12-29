import { useEffect, useRef } from "react";
import { StyleSheet } from "react-native";
import MapView, { Marker, Polyline } from "react-native-maps";

import type { Point } from "../api";
import { COLORS, PARIS, type MapProps } from "./types";

const at = (p: Point) => ({ latitude: p.lat, longitude: p.lng });

/** Carte du téléphone (Apple Plans ou Google Maps). La version web est dans Map.web.tsx. */
export function Map({ pickup, dropoff, car, onPick }: MapProps) {
  const map = useRef<MapView>(null);

  useEffect(() => {
    const points = [pickup, dropoff].filter((p) => p !== null).map(at);
    if (points.length === 2) {
      map.current?.fitToCoordinates(points, { edgePadding: { top: 60, right: 60, bottom: 60, left: 60 }, animated: true });
    }
  }, [pickup, dropoff]);

  return (
    <MapView
      ref={map}
      style={StyleSheet.absoluteFill}
      initialRegion={{ ...at(PARIS), latitudeDelta: 0.09, longitudeDelta: 0.09 }}
      onPress={(e) => {
        const { latitude, longitude } = e.nativeEvent.coordinate;
        onPick?.({ lat: latitude, lng: longitude });
      }}
    >
      {pickup && <Marker coordinate={at(pickup)} pinColor={COLORS.pickup} title="Départ" />}
      {dropoff && <Marker coordinate={at(dropoff)} pinColor={COLORS.dropoff} title="Arrivée" />}
      {car && <Marker coordinate={at(car)} pinColor={COLORS.car} title="Chauffeur" />}
      {pickup && dropoff && <Polyline coordinates={[at(pickup), at(dropoff)]} strokeWidth={3} strokeColor="#1c2b4a" />}
    </MapView>
  );
}
