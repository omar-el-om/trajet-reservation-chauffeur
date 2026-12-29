import { useState } from "react";
import { Pressable, StyleSheet, View } from "react-native";

import type { Point } from "../api";
import { useTheme } from "../ui";
import { COLORS, PARIS, type MapProps } from "./types";

const SPAN = 0.11; // degrés de latitude visibles
const RATIO = Math.cos((PARIS.lat * Math.PI) / 180);

/** Plan simplifié : react-native-maps n'existe pas sur le web. Sert aux essais dans un navigateur. */
export function Map({ pickup, dropoff, car, onPick }: MapProps) {
  const theme = useTheme();
  const [size, setSize] = useState({ width: 1, height: 1 });
  const scale = Math.min(size.height, size.width * 1.1) / SPAN;
  const place = (p: Point) => ({
    left: size.width / 2 + (p.lng - PARIS.lng) * RATIO * scale,
    top: size.height / 2 - (p.lat - PARIS.lat) * scale,
  });
  const dot = (p: Point, color: string, label: string) => (
    <View key={label} accessibilityLabel={label} style={[styles.dot, place(p), { backgroundColor: color }]} />
  );
  return (
    <Pressable
      accessibilityLabel="Plan simplifié de Paris"
      style={[StyleSheet.absoluteFill, { backgroundColor: theme.line }]}
      onLayout={(e) => setSize(e.nativeEvent.layout)}
      onPress={(e) => {
        const { offsetX, offsetY } = e.nativeEvent as unknown as { offsetX: number; offsetY: number };
        onPick?.({
          lat: PARIS.lat - (offsetY - size.height / 2) / scale,
          lng: PARIS.lng + (offsetX - size.width / 2) / scale / RATIO,
        });
      }}
    >
      {pickup && dropoff && <Line from={place(pickup)} to={place(dropoff)} color={theme.ink} />}
      {pickup && dot(pickup, COLORS.pickup, "Départ")}
      {dropoff && dot(dropoff, COLORS.dropoff, "Arrivée")}
      {car && dot(car, COLORS.car, "Chauffeur")}
    </Pressable>
  );
}

interface Pixel {
  left: number;
  top: number;
}

function Line({ from, to, color }: { from: Pixel; to: Pixel; color: string }) {
  const dx = to.left - from.left;
  const dy = to.top - from.top;
  const length = Math.hypot(dx, dy);
  return (
    <View style={{
      position: "absolute", pointerEvents: "none", height: 3, width: length, backgroundColor: color,
      left: (from.left + to.left - length) / 2, top: (from.top + to.top) / 2 - 1.5,
      transform: [{ rotate: `${Math.atan2(dy, dx)}rad` }],
    }} />
  );
}

const styles = StyleSheet.create({
  dot: {
    position: "absolute", pointerEvents: "none", width: 18, height: 18, borderRadius: 9, borderWidth: 3,
    borderColor: "#ffffff", marginLeft: -9, marginTop: -9,
  },
});
